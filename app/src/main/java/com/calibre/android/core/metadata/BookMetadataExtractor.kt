package com.calibre.android.core.metadata

import com.calibre.android.core.convert.MobiParser
import com.calibre.android.data.model.Book
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Extracts embedded metadata and cover art from EPUB, MOBI, AZW, AZW3, FB2, CBZ, HTML, MD, TXT, PDF.
 */
object BookMetadataExtractor {

    data class ExtractedMetadata(
        val book: Book,
        val coverBytes: ByteArray? = null,
        val format: String
    )

    fun extract(file: File, originalFileName: String = file.name): ExtractedMetadata {
        val ext = originalFileName.substringAfterLast('.', file.extension).uppercase(Locale.ROOT).ifBlank { "TXT" }
        val fallbackTitle = originalFileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
            .ifEmpty { "Untitled" }

        return try {
            when (ext) {
                "EPUB" -> extractEpub(file, fallbackTitle)
                "MOBI", "AZW", "AZW3", "PRC" -> extractMobi(file, fallbackTitle, ext)
                "FB2" -> extractFb2(file, fallbackTitle)
                "CBZ" -> extractCbz(file, fallbackTitle)
                "HTML", "HTM", "XHTML" -> extractHtml(file, fallbackTitle, ext)
                "MD", "MARKDOWN" -> extractMarkdown(file, fallbackTitle)
                "PDF" -> extractPdf(file, fallbackTitle)
                else -> extractPlainText(file, fallbackTitle, ext)
            }
        } catch (_: Exception) {
            ExtractedMetadata(
                book = Book(title = fallbackTitle, authors = listOf("Unknown")),
                coverBytes = null,
                format = ext
            )
        }
    }

    private fun extractEpub(file: File, fallbackTitle: String): ExtractedMetadata {
        ZipFile(file).use { zip ->
            val containerEntry = zip.getEntry("META-INF/container.xml")
            val opfPath = if (containerEntry != null) {
                val xml = zip.getInputStream(containerEntry).bufferedReader().readText()
                val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                doc.selectFirst("rootfile")?.attr("full-path")?.ifBlank { null }
            } else null

            val actualOpfPath = opfPath ?: zip.entries().asSequence()
                .firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }?.name

            if (actualOpfPath != null) {
                val opfEntry = zip.getEntry(actualOpfPath)
                if (opfEntry != null) {
                    val opfXml = zip.getInputStream(opfEntry).bufferedReader().readText()
                    val parsed = OpfMetadataParser.parse(opfXml)
                    val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
                    val opfDir = actualOpfPath.substringBeforeLast('/', "")
                    val coverHref = findEpubCoverHref(opfDoc)
                    val coverBytes = coverHref?.let { href ->
                        val resolved = resolveZipPath(opfDir, href)
                        zip.getEntry(resolved)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
                            ?: zip.entries().asSequence()
                                .firstOrNull { it.name.endsWith(href.substringAfterLast('/'), ignoreCase = true) }
                                ?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
                    }
                    return ExtractedMetadata(
                        book = parsed.copy(
                            title = parsed.title.ifBlank { fallbackTitle },
                            hasCover = coverBytes != null
                        ),
                        coverBytes = coverBytes,
                        format = "EPUB"
                    )
                }
            }
        }
        return ExtractedMetadata(Book(title = fallbackTitle), null, "EPUB")
    }

    private fun findEpubCoverHref(opfDoc: org.jsoup.nodes.Document): String? {
        // EPUB 3 properties="cover-image"
        opfDoc.selectFirst("item[properties*=cover-image]")?.attr("href")?.takeIf { it.isNotBlank() }?.let { return it }
        // EPUB 2 <meta name="cover" content="id"/>
        val coverId = opfDoc.selectFirst("meta[name=cover]")?.attr("content")
        if (!coverId.isNullOrBlank()) {
            opfDoc.selectFirst("item[id=$coverId]")?.attr("href")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        // Fallback: any manifest image named cover
        return opfDoc.select("item[media-type^=image/]")
            .firstOrNull { it.attr("href").contains("cover", ignoreCase = true) || it.attr("id").contains("cover", ignoreCase = true) }
            ?.attr("href")
    }

    private fun extractMobi(file: File, fallbackTitle: String, ext: String): ExtractedMetadata {
        val mobi = MobiParser.parse(file)
        val ids = mutableMapOf<String, String>()
        mobi.isbn?.let { ids["isbn"] = it }
        return ExtractedMetadata(
            book = Book(
                title = mobi.title.ifBlank { fallbackTitle },
                authors = mobi.author.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Unknown") },
                publisher = mobi.publisher,
                comments = mobi.description,
                language = mobi.language,
                identifiers = ids,
                hasCover = mobi.coverBytes != null
            ),
            coverBytes = mobi.coverBytes,
            format = ext
        )
    }

    private fun extractFb2(file: File, fallbackTitle: String): ExtractedMetadata {
        val xml = file.readText(Charsets.UTF_8)
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val titleInfo = doc.selectFirst("title-info")
        val title = titleInfo?.selectFirst("book-title")?.text()?.trim().orEmpty().ifEmpty { fallbackTitle }
        val authors = titleInfo?.select("author")?.map { a ->
            listOfNotNull(
                a.selectFirst("first-name")?.text()?.trim(),
                a.selectFirst("middle-name")?.text()?.trim(),
                a.selectFirst("last-name")?.text()?.trim()
            ).filter { it.isNotEmpty() }.joinToString(" ")
        }?.filter { it.isNotEmpty() }?.ifEmpty { listOf("Unknown") } ?: listOf("Unknown")
        val tags = titleInfo?.select("genre")?.map { it.text().trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val lang = titleInfo?.selectFirst("lang")?.text()?.trim().orEmpty().ifEmpty { "eng" }
        val annotation = titleInfo?.selectFirst("annotation")?.text()?.trim().orEmpty()
        val publisher = doc.selectFirst("publish-info publisher")?.text()?.trim()?.ifEmpty { null }
        val isbn = doc.selectFirst("publish-info isbn")?.text()?.trim()?.ifEmpty { null }
        val seriesEl = titleInfo?.selectFirst("sequence")
        val series = seriesEl?.attr("name")?.ifBlank { null }
        val seriesIndex = seriesEl?.attr("number")?.toDoubleOrNull() ?: 1.0

        var coverBytes: ByteArray? = null
        val coverHref = titleInfo?.selectFirst("coverpage image")?.let {
            it.attr("l:href").ifBlank { it.attr("xlink:href") }.removePrefix("#")
        }
        if (!coverHref.isNullOrBlank()) {
            val bin = doc.selectFirst("binary[id=$coverHref]")
            val b64 = bin?.text()?.replace(Regex("\\s+"), "")
            if (!b64.isNullOrBlank()) {
                coverBytes = try {
                    java.util.Base64.getDecoder().decode(b64)
                } catch (_: Exception) {
                    null
                }
            }
        }

        val ids = if (isbn != null) mapOf("isbn" to isbn) else emptyMap()
        return ExtractedMetadata(
            book = Book(
                title = title,
                authors = authors,
                series = series,
                seriesIndex = seriesIndex,
                tags = tags,
                publisher = publisher,
                language = lang,
                comments = annotation,
                identifiers = ids,
                hasCover = coverBytes != null
            ),
            coverBytes = coverBytes,
            format = "FB2"
        )
    }

    private fun extractCbz(file: File, fallbackTitle: String): ExtractedMetadata {
        ZipFile(file).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            val comicInfoEntry = entries.firstOrNull { it.name.equals("ComicInfo.xml", ignoreCase = true) }
            var title = fallbackTitle
            var author = "Unknown"
            var series: String? = null
            var seriesIndex = 1.0
            var summary = ""
            var publisher: String? = null
            var tags = emptyList<String>()

            if (comicInfoEntry != null) {
                val doc = Jsoup.parse(zip.getInputStream(comicInfoEntry).bufferedReader().readText(), "", Parser.xmlParser())
                doc.selectFirst("Title")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { title = it }
                doc.selectFirst("Writer")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { author = it }
                doc.selectFirst("Series")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { series = it }
                doc.selectFirst("Number")?.text()?.trim()?.toDoubleOrNull()?.let { seriesIndex = it }
                doc.selectFirst("Summary")?.text()?.trim()?.let { summary = it }
                doc.selectFirst("Publisher")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { publisher = it }
                doc.selectFirst("Genre")?.text()?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.let { tags = it }
            }

            val firstImage = entries
                .filter { it.name.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "webp", "gif") }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .firstOrNull()
            val coverBytes = firstImage?.let { zip.getInputStream(it).use { s -> s.readBytes() } }

            return ExtractedMetadata(
                book = Book(
                    title = title,
                    authors = listOf(author),
                    series = series,
                    seriesIndex = seriesIndex,
                    tags = (tags + "Comic").distinct(),
                    publisher = publisher,
                    comments = summary,
                    hasCover = coverBytes != null
                ),
                coverBytes = coverBytes,
                format = "CBZ"
            )
        }
    }

    private fun extractHtml(file: File, fallbackTitle: String, ext: String): ExtractedMetadata {
        val doc = Jsoup.parse(file.readText(Charsets.UTF_8))
        val title = doc.title().trim().ifEmpty { fallbackTitle }
        val author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim().orEmpty().ifEmpty { "Unknown" }
        val desc = doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()
        return ExtractedMetadata(
            Book(title = title, authors = listOf(author), comments = desc),
            null,
            ext
        )
    }

    private fun extractMarkdown(file: File, fallbackTitle: String): ExtractedMetadata {
        val lines = file.readLines(Charsets.UTF_8)
        val heading = lines.firstOrNull { it.startsWith("# ") }?.removePrefix("# ")?.trim()
        return ExtractedMetadata(
            Book(title = heading?.ifEmpty { null } ?: fallbackTitle, authors = listOf("Unknown")),
            null,
            "MD"
        )
    }

    private fun extractPdf(file: File, fallbackTitle: String): ExtractedMetadata {
        // Lightweight PDF info dictionary scan for /Title and /Author without native deps
        val headBytes = file.inputStream().use { s ->
            val buf = ByteArray(minOf(file.length(), 128 * 1024L).toInt())
            val read = s.read(buf)
            if (read > 0) buf.copyOfRange(0, read) else ByteArray(0)
        }
        val text = String(headBytes, Charsets.ISO_8859_1)
        val title = Regex("""/Title\s*\(([^)]{1,180})\)""").find(text)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: fallbackTitle
        val author = Regex("""/Author\s*\(([^)]{1,120})\)""").find(text)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "Unknown"
        return ExtractedMetadata(
            Book(title = title, authors = listOf(author)),
            null,
            "PDF"
        )
    }

    private fun extractPlainText(file: File, fallbackTitle: String, ext: String): ExtractedMetadata {
        return ExtractedMetadata(
            Book(title = fallbackTitle, authors = listOf("Unknown")),
            null,
            ext
        )
    }

    fun resolveZipPath(baseDir: String, href: String): String {
        val cleanHref = href.substringBefore('#').trimStart('/')
        if (baseDir.isEmpty()) return cleanHref
        val combined = "$baseDir/$cleanHref".split("/")
        val stack = ArrayDeque<String>()
        for (seg in combined) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(seg)
            }
        }
        return stack.joinToString("/")
    }
}
