package com.calibre.android.core.metadata

import com.calibre.android.data.model.Book
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.UUID

/**
 * Parses and generates Calibre-compatible `metadata.opf` XML sidecar files.
 */
object OpfMetadataParser {

    fun parse(xml: String): Book {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val title = doc.selectFirst("dc\\:title, title")?.text()?.trim().orEmpty().ifEmpty { "Unknown" }

        val authors = doc.select("dc\\:creator, creator")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("Unknown") }

        val tags = doc.select("dc\\:subject, subject")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val publisher = doc.selectFirst("dc\\:publisher, publisher")?.text()?.trim()?.ifEmpty { null }
        val pubDate = doc.selectFirst("dc\\:date, date")?.text()?.trim().orEmpty()
        val language = doc.selectFirst("dc\\:language, language")?.text()?.trim().orEmpty().ifEmpty { "eng" }
        val comments = doc.selectFirst("dc\\:description, description")?.text()?.trim().orEmpty()

        val identifiers = linkedMapOf<String, String>()
        var uuid = ""
        doc.select("dc\\:identifier, identifier").forEach { el ->
            val scheme = el.attr("opf:scheme").ifBlank { el.attr("scheme") }.lowercase()
            val value = el.text().trim()
            if (value.isNotEmpty()) {
                when {
                    scheme == "uuid" || value.startsWith("urn:uuid:") -> {
                        uuid = value.removePrefix("urn:uuid:")
                    }
                    scheme.isNotEmpty() -> identifiers[scheme] = value
                    value.matches(Regex("^(97[89])?[0-9Xx\\-]{10,17}$")) -> identifiers["isbn"] = value
                }
            }
        }

        var series: String? = null
        var seriesIndex = 1.0
        var rating = 0
        var authorSort = ""
        var titleSort = ""

        doc.select("meta").forEach { meta ->
            val name = meta.attr("name")
            val content = meta.attr("content").trim()
            when (name) {
                "calibre:series" -> if (content.isNotEmpty()) series = content
                "calibre:series_index" -> seriesIndex = content.toDoubleOrNull() ?: 1.0
                "calibre:rating" -> rating = content.toDoubleOrNull()?.toInt()?.coerceIn(0, 10) ?: 0
                "calibre:title_sort" -> titleSort = content
                "calibre:author_link_map" -> Unit
            }
            if (meta.attr("property") == "belongs-to-collection" && series == null && meta.text().isNotBlank()) {
                series = meta.text().trim()
            }
            if (meta.attr("property") == "group-position") {
                seriesIndex = meta.text().trim().toDoubleOrNull() ?: seriesIndex
            }
        }

        val firstCreator = doc.selectFirst("dc\\:creator, creator")
        if (firstCreator != null) {
            authorSort = firstCreator.attr("opf:file-as").ifBlank { firstCreator.attr("file-as") }
        }

        return Book(
            title = title,
            sort = titleSort,
            authors = authors,
            authorSort = authorSort,
            series = series,
            seriesIndex = seriesIndex,
            tags = tags,
            publisher = publisher,
            pubDate = pubDate,
            language = language,
            rating = rating,
            comments = comments,
            identifiers = identifiers,
            uuid = uuid
        )
    }

    fun write(book: Book, outputFile: File) {
        outputFile.parentFile?.mkdirs()
        outputFile.writeText(generateOpf(book), Charsets.UTF_8)
    }

    fun generateOpf(book: Book): String {
        val uuid = book.uuid.ifBlank { UUID.randomUUID().toString() }
        val sb = StringBuilder()
        sb.appendLine("""<?xml version='1.0' encoding='utf-8'?>""")
        sb.appendLine("""<package xmlns="http://www.idpf.org/2007/opf" unique-identifier="uuid_id" version="2.0">""")
        sb.appendLine("""    <metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">""")
        sb.appendLine("""        <dc:identifier opf:scheme="calibre" id="calibre_id">${book.id}</dc:identifier>""")
        sb.appendLine("""        <dc:identifier opf:scheme="uuid" id="uuid_id">${esc(uuid)}</dc:identifier>""")
        sb.appendLine("""        <dc:title>${esc(book.title)}</dc:title>""")
        book.authors.ifEmpty { listOf("Unknown") }.forEach { author ->
            sb.appendLine("""        <dc:creator opf:file-as="${esc(book.authorSort.ifBlank { author })}" opf:role="aut">${esc(author)}</dc:creator>""")
        }
        sb.appendLine("""        <dc:contributor opf:file-as="calibre" opf:role="bkp">Calibre Android (1.0.0)</dc:contributor>""")
        if (book.pubDate.isNotBlank()) {
            sb.appendLine("""        <dc:date>${esc(book.pubDate)}</dc:date>""")
        }
        if (book.comments.isNotBlank()) {
            sb.appendLine("""        <dc:description>${esc(book.comments)}</dc:description>""")
        }
        book.publisher?.takeIf { it.isNotBlank() }?.let {
            sb.appendLine("""        <dc:publisher>${esc(it)}</dc:publisher>""")
        }
        book.identifiers.forEach { (scheme, value) ->
            sb.appendLine("""        <dc:identifier opf:scheme="${esc(scheme.uppercase())}">${esc(value)}</dc:identifier>""")
        }
        sb.appendLine("""        <dc:language>${esc(book.language.ifBlank { "eng" })}</dc:language>""")
        book.tags.forEach { tag ->
            sb.appendLine("""        <dc:subject>${esc(tag)}</dc:subject>""")
        }
        book.series?.takeIf { it.isNotBlank() }?.let {
            sb.appendLine("""        <meta name="calibre:series" content="${esc(it)}"/>""")
            sb.appendLine("""        <meta name="calibre:series_index" content="${book.seriesIndex}"/>""")
        }
        if (book.rating > 0) {
            sb.appendLine("""        <meta name="calibre:rating" content="${book.rating}"/>""")
        }
        if (book.sort.isNotBlank()) {
            sb.appendLine("""        <meta name="calibre:title_sort" content="${esc(book.sort)}"/>""")
        }
        if (book.timestamp.isNotBlank()) {
            sb.appendLine("""        <meta name="calibre:timestamp" content="${esc(book.timestamp)}"/>""")
        }
        sb.appendLine("""    </metadata>""")
        sb.appendLine("""    <guide>""")
        if (book.hasCover) {
            sb.appendLine("""        <reference type="cover" title="Cover" href="cover.jpg"/>""")
        }
        sb.appendLine("""    </guide>""")
        sb.appendLine("""</package>""")
        return sb.toString()
    }

    fun esc(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
