package com.calibre.android.core.convert

import com.calibre.android.core.metadata.OpfMetadataParser
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates standards-compliant EPUB 3/2 archives with uncompressed `mimetype` first entry,
 * `META-INF/container.xml`, `OEBPS/content.opf`, `OEBPS/toc.ncx`, `OEBPS/nav.xhtml`,
 * stylesheet, optional cover, and chapters.
 */
object EpubBuilder {

    data class Chapter(
        val title: String,
        val htmlBody: String,
        val id: String = ""
    )

    data class EpubOptions(
        val title: String,
        val authors: List<String> = listOf("Unknown"),
        val language: String = "en",
        val publisher: String? = "Calibre Android",
        val description: String = "",
        val tags: List<String> = emptyList(),
        val identifier: String = UUID.randomUUID().toString(),
        val coverBytes: ByteArray? = null,
        val coverMime: String = "image/jpeg",
        val fontSizePx: Int = 16,
        val lineHeight: Float = 1.6f,
        val justifyText: Boolean = true,
        val marginPercent: Int = 4,
        val extraImages: Map<String, Pair<ByteArray, String>> = emptyMap()
    )

    fun build(options: EpubOptions, chapters: List<Chapter>, outputFile: File): File {
        outputFile.parentFile?.mkdirs()
        val safeChapters = chapters.ifEmpty {
            listOf(Chapter("Content", "<p>No content available.</p>", "ch1"))
        }.mapIndexed { idx, ch ->
            ch.copy(id = ch.id.ifBlank { "chapter_${idx + 1}" })
        }

        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            // 1. Mimetype MUST be first entry and UNCOMPRESSED (STORED)
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimeBytes) }
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                this.crc = crc.value
            }
            zip.putNextEntry(mimeEntry)
            zip.write(mimeBytes)
            zip.closeEntry()

            // 2. META-INF/container.xml
            writeTextEntry(
                zip, "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
            )

            // 3. CSS stylesheet
            val textAlign = if (options.justifyText) "justify" else "left"
            val css = """
                body {
                    font-family: Georgia, serif;
                    font-size: ${options.fontSizePx}px;
                    line-height: ${options.lineHeight};
                    margin: ${options.marginPercent}%;
                    text-align: $textAlign;
                }
                h1, h2, h3 { font-family: sans-serif; line-height: 1.25; margin-top: 1.2em; }
                img { max-width: 100%; height: auto; display: block; margin: 0.8em auto; }
                blockquote { border-left: 3px solid #999; margin: 1em 0; padding-left: 1em; color: #555; }
                pre, code { font-family: monospace; font-size: 0.9em; background: #f4f1ea; padding: 2px 4px; }
                pre { padding: 0.8em; overflow-x: auto; white-space: pre-wrap; }
                .cover-page { text-align: center; margin: 0; padding: 0; }
                nav ol { list-style: none; padding-left: 1em; }
                nav li { margin: 0.4em 0; }
            """.trimIndent()
            writeTextEntry(zip, "OEBPS/styles.css", css)

            // 4. Optional cover
            val coverExt = if (options.coverMime.contains("png")) "png" else "jpg"
            val hasCover = options.coverBytes != null && options.coverBytes.isNotEmpty()
            if (hasCover) {
                writeBinaryEntry(zip, "OEBPS/images/cover.$coverExt", options.coverBytes!!)
                writeTextEntry(
                    zip, "OEBPS/cover.xhtml",
                    """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${OpfMetadataParser.esc(options.language)}">
<head><title>Cover</title><link rel="stylesheet" type="text/css" href="styles.css"/></head>
<body class="cover-page">
  <img src="images/cover.$coverExt" alt="${OpfMetadataParser.esc(options.title)}"/>
</body>
</html>"""
                )
            }

            // 5. Extra images (e.g. from CBZ or news)
            options.extraImages.forEach { (name, pair) ->
                writeBinaryEntry(zip, "OEBPS/images/$name", pair.first)
            }

            // 6. Chapter XHTML files
            safeChapters.forEach { ch ->
                val xhtml = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${OpfMetadataParser.esc(options.language)}">
<head>
  <title>${OpfMetadataParser.esc(ch.title)}</title>
  <link rel="stylesheet" type="text/css" href="styles.css"/>
</head>
<body>
  ${ch.htmlBody}
</body>
</html>"""
                writeTextEntry(zip, "OEBPS/${ch.id}.xhtml", xhtml)
            }

            // 7. EPUB 3 nav.xhtml
            val navItems = safeChapters.joinToString("\n      ") {
                """<li><a href="${it.id}.xhtml">${OpfMetadataParser.esc(it.title)}</a></li>"""
            }
            writeTextEntry(
                zip, "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="${OpfMetadataParser.esc(options.language)}">
<head><title>Table of Contents</title><link rel="stylesheet" type="text/css" href="styles.css"/></head>
<body>
  <nav epub:type="toc" id="toc">
    <h1>Contents</h1>
    <ol>
      $navItems
    </ol>
  </nav>
</body>
</html>"""
            )

            // 8. EPUB 2 toc.ncx
            val ncxPoints = safeChapters.mapIndexed { idx, ch ->
                """    <navPoint id="np_${idx + 1}" playOrder="${idx + 1}">
      <navLabel><text>${OpfMetadataParser.esc(ch.title)}</text></navLabel>
      <content src="${ch.id}.xhtml"/>
    </navPoint>"""
            }.joinToString("\n")
            writeTextEntry(
                zip, "OEBPS/toc.ncx",
                """<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head>
    <meta name="dtb:uid" content="urn:uuid:${OpfMetadataParser.esc(options.identifier)}"/>
    <meta name="dtb:depth" content="1"/>
  </head>
  <docTitle><text>${OpfMetadataParser.esc(options.title)}</text></docTitle>
  <navMap>
$ncxPoints
  </navMap>
</ncx>"""
            )

            // 9. OEBPS/content.opf
            val manifestItems = buildString {
                appendLine("""    <item id="css" href="styles.css" media-type="text/css"/>""")
                appendLine("""    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
                appendLine("""    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
                if (hasCover) {
                    appendLine("""    <item id="cover-image" href="images/cover.$coverExt" media-type="${options.coverMime}" properties="cover-image"/>""")
                    appendLine("""    <item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>""")
                }
                options.extraImages.entries.forEachIndexed { idx, (name, pair) ->
                    appendLine("""    <item id="img_$idx" href="images/$name" media-type="${pair.second}"/>""")
                }
                safeChapters.forEach { ch ->
                    appendLine("""    <item id="${ch.id}" href="${ch.id}.xhtml" media-type="application/xhtml+xml"/>""")
                }
            }
            val spineItems = buildString {
                if (hasCover) appendLine("""    <itemref idref="cover"/>""")
                safeChapters.forEach { ch ->
                    appendLine("""    <itemref idref="${ch.id}"/>""")
                }
            }
            val creators = options.authors.ifEmpty { listOf("Unknown") }.joinToString("\n") {
                """    <dc:creator>${OpfMetadataParser.esc(it)}</dc:creator>"""
            }
            val subjects = options.tags.joinToString("\n") {
                """    <dc:subject>${OpfMetadataParser.esc(it)}</dc:subject>"""
            }
            val coverMeta = if (hasCover) """    <meta name="cover" content="cover-image"/>""" else ""
            val descMeta = if (options.description.isNotBlank()) {
                """    <dc:description>${OpfMetadataParser.esc(options.description)}</dc:description>"""
            } else ""
            val pubMeta = if (!options.publisher.isNullOrBlank()) {
                """    <dc:publisher>${OpfMetadataParser.esc(options.publisher)}</dc:publisher>"""
            } else ""

            val opf = """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="uid">urn:uuid:${OpfMetadataParser.esc(options.identifier)}</dc:identifier>
    <dc:title>${OpfMetadataParser.esc(options.title)}</dc:title>
$creators
    <dc:language>${OpfMetadataParser.esc(options.language)}</dc:language>
$pubMeta
$descMeta
$subjects
$coverMeta
    <meta property="dcterms:modified">${java.time.Instant.now().toString().substring(0, 19)}Z</meta>
  </metadata>
  <manifest>
$manifestItems
  </manifest>
  <spine toc="ncx">
$spineItems
  </spine>
  <guide>
    ${if (hasCover) """<reference type="cover" title="Cover" href="cover.xhtml"/>""" else ""}
    <reference type="toc" title="Table of Contents" href="nav.xhtml"/>
  </guide>
</package>"""
            writeTextEntry(zip, "OEBPS/content.opf", opf)
        }

        return outputFile
    }

    private fun writeTextEntry(zip: ZipOutputStream, name: String, content: String) {
        val bytes = content.toByteArray(Charsets.UTF_8)
        writeBinaryEntry(zip, name, bytes)
    }

    private fun writeBinaryEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }
}
