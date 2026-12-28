package com.calibre.android.core.convert

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Pure Kotlin PalmDOC / MOBI / AZW / AZW3 parser.
 * Parses PDB record tables, PalmDOC headers, MOBI & EXTH metadata headers, cover image record,
 * and decompresses PalmDOC LZ77 text records into HTML.
 */
object MobiParser {

    data class MobiBook(
        val title: String,
        val author: String,
        val publisher: String?,
        val description: String,
        val isbn: String?,
        val language: String,
        val htmlContent: String,
        val coverBytes: ByteArray?
    )

    fun parse(file: File): MobiBook = parse(file.readBytes(), file.nameWithoutExtension)

    fun parse(data: ByteArray, fallbackTitle: String = "Untitled"): MobiBook {
        require(data.size >= 84) { "Invalid MOBI/AZW file (too small)" }
        val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)

        // PDB Header: 32-byte name, offset 76: numRecords (uint16)
        val pdbName = String(data, 0, 32, Charsets.ISO_8859_1).trim('\u0000', ' ')
        val numRecords = buf.getShort(76).toInt() and 0xFFFF
        require(numRecords >= 1 && data.size >= 78 + numRecords * 8) { "Corrupt PDB record table" }

        val recordOffsets = IntArray(numRecords)
        for (i in 0 until numRecords) {
            recordOffsets[i] = buf.getInt(78 + i * 8)
        }

        fun getRecord(index: Int): ByteArray {
            if (index !in 0 until numRecords) return ByteArray(0)
            val start = recordOffsets[index].coerceIn(0, data.size)
            val end = if (index + 1 < numRecords) recordOffsets[index + 1].coerceIn(start, data.size) else data.size
            return data.copyOfRange(start, end)
        }

        val rec0 = getRecord(0)
        require(rec0.size >= 16) { "Invalid MOBI Record 0" }
        val r0 = ByteBuffer.wrap(rec0).order(ByteOrder.BIG_ENDIAN)

        val compression = r0.getShort(0).toInt() and 0xFFFF // 1=none, 2=PalmDOC LZ77, 17480=HUFF/CDIC
        val textLength = r0.getInt(4)
        val textRecordCount = r0.getShort(8).toInt() and 0xFFFF

        var title = pdbName.ifBlank { fallbackTitle }
        var author = "Unknown"
        var publisher: String? = null
        var description = ""
        var isbn: String? = null
        var language = "eng"
        var encoding = Charsets.UTF_8
        var firstImageIndex = -1
        var coverOffset = -1
        var extraFlags = 0

        val hasMobi = rec0.size >= 24 && String(rec0, 16, 4, Charsets.US_ASCII) == "MOBI"
        if (hasMobi) {
            val mobiHeaderLen = r0.getInt(20)
            val textEnc = r0.getInt(28)
            encoding = if (textEnc == 65001) Charsets.UTF_8 else Charset.forName("windows-1252")

            if (rec0.size >= 92) {
                val fullNameOffset = r0.getInt(84)
                val fullNameLen = r0.getInt(88)
                if (fullNameOffset > 0 && fullNameLen > 0 && fullNameOffset + fullNameLen <= rec0.size) {
                    val full = String(rec0, fullNameOffset, fullNameLen, encoding).trim()
                    if (full.isNotEmpty()) title = full
                }
            }

            if (rec0.size >= 96) {
                val localeCode = r0.getInt(92)
                language = mobiLocaleToIso(localeCode)
            }

            if (rec0.size >= 112) {
                firstImageIndex = r0.getInt(108)
            }

            val exthFlags = if (rec0.size >= 132) r0.getInt(128) else 0
            if (mobiHeaderLen >= 228 && rec0.size >= 244) {
                extraFlags = r0.getShort(242).toInt() and 0xFFFF
            }

            // Parse EXTH header right after MOBI header (16 + mobiHeaderLen)
            val exthStart = 16 + mobiHeaderLen
            if ((exthFlags and 0x40) != 0 && exthStart + 12 <= rec0.size &&
                String(rec0, exthStart, 4, Charsets.US_ASCII) == "EXTH"
            ) {
                val exthCount = r0.getInt(exthStart + 8)
                var pos = exthStart + 12
                val authorsList = mutableListOf<String>()
                for (i in 0 until exthCount) {
                    if (pos + 8 > rec0.size) break
                    val recType = r0.getInt(pos)
                    val recLen = r0.getInt(pos + 4)
                    if (recLen < 8 || pos + recLen > rec0.size) break
                    val payload = rec0.copyOfRange(pos + 8, pos + recLen)
                    when (recType) {
                        100 -> authorsList.add(String(payload, encoding).trim())
                        101 -> publisher = String(payload, encoding).trim().ifEmpty { null }
                        103 -> description = String(payload, encoding).trim()
                        104 -> isbn = String(payload, encoding).trim().ifEmpty { null }
                        201 -> if (payload.size >= 4) coverOffset = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN).int
                        503 -> {
                            val updatedTitle = String(payload, encoding).trim()
                            if (updatedTitle.isNotEmpty()) title = updatedTitle
                        }
                        524 -> {
                            val langStr = String(payload, encoding).trim()
                            if (langStr.isNotEmpty()) language = langStr.take(3).lowercase()
                        }
                    }
                    pos += recLen
                }
                if (authorsList.isNotEmpty()) author = authorsList.joinToString(", ")
            }
        }

        // Extract cover image if present
        var coverBytes: ByteArray? = null
        if (firstImageIndex >= 0 && coverOffset >= 0) {
            val coverRec = getRecord(firstImageIndex + coverOffset)
            if (isImageBytes(coverRec)) coverBytes = coverRec
        }
        if (coverBytes == null && firstImageIndex >= 0) {
            val maybeImg = getRecord(firstImageIndex)
            if (isImageBytes(maybeImg)) coverBytes = maybeImg
        }

        // Decompress text records
        val textOut = ByteArrayOutputStream(textLength.coerceIn(1024, 16 * 1024 * 1024))
        val endRec = (1 + textRecordCount).coerceAtMost(numRecords)
        for (i in 1 until endRec) {
            var raw = getRecord(i)
            if (extraFlags != 0) raw = stripTrailingData(raw, extraFlags)
            val decompressed = when (compression) {
                1 -> raw
                2 -> decompressPalmDoc(raw)
                else -> raw // HUFF/CDIC fallback note handled below
            }
            textOut.write(decompressed)
        }

        val html = if (compression == 17480) {
            "<html><body><h1>${title}</h1><p><em>Note: This MOBI/AZW file uses HUFF/CDIC compression. Metadata and cover were extracted successfully.</em></p><p>${description}</p></body></html>"
        } else {
            val decoded = String(textOut.toByteArray(), encoding)
            // Strip trailing PalmDOC padding/nulls
            decoded.trimEnd('\u0000')
        }

        return MobiBook(
            title = title.ifBlank { fallbackTitle },
            author = author.ifBlank { "Unknown" },
            publisher = publisher,
            description = description,
            isbn = isbn,
            language = language,
            htmlContent = html,
            coverBytes = coverBytes
        )
    }

    /**
     * Standard PalmDOC LZ77 decompression algorithm.
     */
    fun decompressPalmDoc(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(input.size * 2)
        var i = 0
        while (i < input.size) {
            val c = input[i++].toInt() and 0xFF
            when {
                c == 0x00 || c in 0x09..0x7F -> out.write(c)
                c in 0x01..0x08 -> {
                    for (j in 0 until c) {
                        if (i < input.size) out.write(input[i++].toInt() and 0xFF)
                    }
                }
                c in 0x80..0xBF -> {
                    if (i >= input.size) break
                    val next = input[i++].toInt() and 0xFF
                    val combined = (c shl 8) or next
                    val distance = (combined shr 3) and 0x07FF
                    val length = (combined and 0x07) + 3
                    val current = out.toByteArray()
                    if (distance > 0 && distance <= current.size) {
                        var start = current.size - distance
                        for (j in 0 until length) {
                            val b = if (start + j < current.size) current[start + j] else {
                                out.toByteArray()[out.size() - distance]
                            }
                            out.write(b.toInt() and 0xFF)
                        }
                    }
                }
                c in 0xC0..0xFF -> {
                    out.write(' '.code)
                    out.write(c xor 0x80)
                }
            }
        }
        return out.toByteArray()
    }

    private fun stripTrailingData(record: ByteArray, extraFlags: Int): ByteArray {
        var end = record.size
        var flags = extraFlags shr 1
        while (flags != 0 && end > 0) {
            if ((flags and 1) != 0) {
                var num = 0
                var pos = end - 1
                var shift = 0
                while (pos >= 0 && shift <= 28) {
                    val b = record[pos].toInt() and 0xFF
                    num = num or ((b and 0x7F) shl shift)
                    shift += 7
                    pos--
                    if ((b and 0x80) != 0) break
                }
                end = (end - num).coerceAtLeast(0)
            }
            flags = flags shr 1
        }
        if ((extraFlags and 1) != 0 && end > 0) {
            val multibyte = (record[end - 1].toInt() and 0x03) + 1
            end = (end - multibyte).coerceAtLeast(0)
        }
        return record.copyOfRange(0, end)
    }

    private fun isImageBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val isJpeg = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
        val isPng = (bytes[0].toInt() and 0xFF) == 0x89 && bytes[1] == 'P'.code.toByte()
        val isGif = bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte()
        return isJpeg || isPng || isGif
    }

    private fun mobiLocaleToIso(locale: Int): String = when (locale and 0xFF) {
        0x09 -> "eng"
        0x0C -> "fra"
        0x07 -> "deu"
        0x0A -> "spa"
        0x10 -> "ita"
        0x16 -> "por"
        0x19 -> "rus"
        0x11 -> "jpn"
        0x04 -> "zho"
        0x12 -> "kor"
        0x01 -> "ara"
        0x13 -> "nld"
        0x15 -> "pol"
        0x39 -> "hin"
        else -> "eng"
    }
}
