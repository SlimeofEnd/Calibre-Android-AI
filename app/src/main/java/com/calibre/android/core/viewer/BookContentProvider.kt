package com.calibre.android.core.viewer

import com.calibre.android.core.convert.MobiParser
import com.calibre.android.core.metadata.BookMetadataExtractor
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Unified book content loader for the Calibre Android E-book Viewer (`ebook-viewer`)
 * and converter pipeline.
 */
object BookContentProvider {

    data class ReaderChapter(
        val index: Int,
        val title: String,
        val htmlContent: String,
        val zipPath: String = ""
    )

    data class LoadedBook(
        val title: String,
        val format: String,
        val chapters: List<ReaderChapter>,
        val isComic: Boolean = false,
        val isPdf: Boolean = false,
        val comicPageEntries: List<String> = emptyList(),
        val sourceFile: File
    )

    fun load(file: File, format: String, fallbackTitle: String): LoadedBook {
        val upper = format.uppercase(Locale.ROOT)
        return when (upper) {
            "EPUB" -> loadEpub(file, fallbackTitle)
            "MOBI", "AZW", "AZW3", "PRC" -> loadMobi(file, upper, fallbackTitle)
            "FB2" -> loadFb2(file, fallbackTitle)
            "HTML", "HTM", "XHTML" -> loadHtml(file, upper, fallbackTitle)
            "MD", "MARKDOWN" -> loadMarkdown(file, fallbackTitle)
            "CBZ" -> loadCbz(file, fallbackTitle)
            "PDF" -> LoadedBook(
                title = fallbackTitle,
                format = "PDF",
                chapters = emptyList(),
                isPdf = true,
                sourceFile = file
            )
            else -> loadPlainText(file, upper, fallbackTitle)
        }
    }

    private fun loadEpub(file: File, fallbackTitle: String): LoadedBook {
        val chapters = mutableListOf<ReaderChapter>()
        var bookTitle = fallbackTitle

        ZipFile(file).use { zip ->
            val containerEntry = zip.getEntry("META-INF/container.xml")
            val opfPath = containerEntry?.let {
                val doc = Jsoup.parse(zip.getInputStream(it).bufferedReader().readText(), "", Parser.xmlParser())
                doc.selectFirst("rootfile")?.attr("full-path")?.ifBlank { null }
            } ?: zip.entries().asSequence().firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }?.name

            if (opfPath == null) {
                // Fallback: load all html/xhtml files sorted
                val htmlEntries = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.lowercase(Locale.ROOT).let { n -> n.endsWith(".xhtml") || n.endsWith(".html") } }
                    .sortedBy { it.name }
                    .toList()
                htmlEntries.forEachIndexed { idx, entry ->
                    val raw = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                    val doc = Jsoup.parse(raw)
                    val title = doc.title().ifBlank { doc.selectFirst("h1, h2")?.text() }.orEmpty()
                        .ifBlank { "Chapter ${idx + 1}" }
                    chapters.add(ReaderChapter(idx, title, doc.body()?.html() ?: raw, entry.name))
                }
                return LoadedBook(bookTitle, "EPUB", chapters, sourceFile = file)
            }

            val opfDir = opfPath.substringBeforeLast('/', "")
            val opfXml = zip.getInputStream(zip.getEntry(opfPath)).bufferedReader(Charsets.UTF_8).readText()
            val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
            opfDoc.selectFirst("dc\\:title, title")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { bookTitle = it }

            val manifest = mutableMapOf<String, Pair<String, String>>() // id -> (href, mediaType)
            opfDoc.select("manifest item").forEach { item ->
                val id = item.attr("id")
                val href = item.attr("href")
                val mt = item.attr("media-type")
                if (id.isNotBlank() && href.isNotBlank()) manifest[id] = Pair(href, mt)
            }

            // Build TOC label map from NCX or NAV
            val tocLabels = mutableMapOf<String, String>()
            val ncxItem = manifest.values.firstOrNull { it.second.contains("ncx", ignoreCase = true) || it.first.endsWith(".ncx", true) }
            if (ncxItem != null) {
                val ncxPath = BookMetadataExtractor.resolveZipPath(opfDir, ncxItem.first)
                zip.getEntry(ncxPath)?.let { entry ->
                    val ncxDoc = Jsoup.parse(zip.getInputStream(entry).bufferedReader().readText(), "", Parser.xmlParser())
                    ncxDoc.select("navPoint").forEach { np ->
                        val label = np.selectFirst("navLabel text")?.text()?.trim().orEmpty()
                        val src = np.selectFirst("content")?.attr("src")?.substringBefore('#').orEmpty()
                        if (label.isNotEmpty() && src.isNotEmpty()) {
                            tocLabels[BookMetadataExtractor.resolveZipPath(opfDir, src)] = label
                            tocLabels[src.substringAfterLast('/')] = label
                        }
                    }
                }
            }
            val navItem = opfDoc.selectFirst("item[properties*=nav]")
            if (navItem != null && tocLabels.isEmpty()) {
                val navPath = BookMetadataExtractor.resolveZipPath(opfDir, navItem.attr("href"))
                zip.getEntry(navPath)?.let { entry ->
                    val navDoc = Jsoup.parse(zip.getInputStream(entry).bufferedReader().readText())
                    val navDir = navPath.substringBeforeLast('/', "")
                    navDoc.select("nav a[href]").forEach { a ->
                        val label = a.text().trim()
                        val src = a.attr("href").substringBefore('#')
                        if (label.isNotEmpty() && src.isNotEmpty()) {
                            tocLabels[BookMetadataExtractor.resolveZipPath(navDir, src)] = label
                            tocLabels[src.substringAfterLast('/')] = label
                        }
                    }
                }
            }

            val spineRefs = opfDoc.select("spine itemref").map { it.attr("idref") }
            val orderedHrefs = spineRefs.mapNotNull { manifest[it]?.first }
                .ifEmpty { manifest.values.filter { it.second.contains("html") }.map { it.first } }

            orderedHrefs.forEachIndexed { idx, href ->
                val resolvedPath = BookMetadataExtractor.resolveZipPath(opfDir, href)
                val entry = zip.getEntry(resolvedPath)
                    ?: zip.entries().asSequence().firstOrNull { it.name.equals(resolvedPath, ignoreCase = true) }
                    ?: return@forEachIndexed
                val rawHtml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                val doc = Jsoup.parse(rawHtml)
                val entryDir = entry.name.substringBeforeLast('/', "")

                // Inline relative images as data URIs so WebView displays them seamlessly offline
                doc.select("img[src]").forEach { img ->
                    val src = img.attr("src")
                    if (!src.startsWith("http") && !src.startsWith("data:")) {
                        val imgPath = BookMetadataExtractor.resolveZipPath(entryDir, src)
                        val imgEntry = zip.getEntry(imgPath)
                            ?: zip.entries().asSequence().firstOrNull { it.name.endsWith(src.substringAfterLast('/'), true) }
                        if (imgEntry != null) {
                            runCatching {
                                val bytes = zip.getInputStream(imgEntry).use { it.readBytes() }
                                if (bytes.size <= 3 * 1024 * 1024) {
                                    val mime = guessMime(imgEntry.name)
                                    val b64 = Base64.getEncoder().encodeToString(bytes)
                                    img.attr("src", "data:$mime;base64,$b64")
                                }
                            }
                        }
                    }
                }

                val chapterTitle = tocLabels[entry.name]
                    ?: tocLabels[entry.name.substringAfterLast('/')]
                    ?: doc.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotEmpty() && it.length < 80 }
                    ?: doc.title().trim().takeIf { it.isNotEmpty() && it.length < 80 }
                    ?: "Section ${idx + 1}"

                val bodyHtml = doc.body()?.html()?.trim().orEmpty()
                if (bodyHtml.isNotEmpty()) {
                    chapters.add(ReaderChapter(chapters.size, chapterTitle, bodyHtml, entry.name))
                }
            }
        }

        return LoadedBook(
            title = bookTitle,
            format = "EPUB",
            chapters = chapters.ifEmpty { listOf(ReaderChapter(0, bookTitle, "<p>Empty EPUB content.</p>")) },
            sourceFile = file
        )
    }

    private fun loadMobi(file: File, format: String, fallbackTitle: String): LoadedBook {
        val mobi = MobiParser.parse(file)
        val doc = Jsoup.parse(mobi.htmlContent)
        val bodyHtml = doc.body()?.html() ?: mobi.htmlContent
        val parts = splitHtmlByHeadings(bodyHtml, mobi.title.ifBlank { fallbackTitle })
        return LoadedBook(
            title = mobi.title.ifBlank { fallbackTitle },
            format = format,
            chapters = parts,
            sourceFile = file
        )
    }

    private fun loadFb2(file: File, fallbackTitle: String): LoadedBook {
        val doc = Jsoup.parse(file.readText(Charsets.UTF_8), "", Parser.xmlParser())
        val title = doc.selectFirst("book-title")?.text()?.trim().orEmpty().ifEmpty { fallbackTitle }
        val sections = doc.select("body > section")
        val chapters = if (sections.isNotEmpty()) {
            sections.mapIndexed { idx, sec ->
                val chTitle = sec.selectFirst("title")?.text()?.trim().orEmpty().ifEmpty { "Chapter ${idx + 1}" }
                val sb = StringBuilder("<h1>${esc(chTitle)}</h1>\n")
                sec.select("p, subtitle, poem, cite, empty-line").forEach { el ->
                    when (el.tagName().lowercase()) {
                        "subtitle" -> sb.append("<h2>${esc(el.text())}</h2>\n")
                        "empty-line" -> sb.append("<br/>\n")
                        "cite" -> sb.append("<blockquote>${esc(el.text())}</blockquote>\n")
                        "p" -> sb.append("<p>${esc(el.text())}</p>\n")
                    }
                }
                ReaderChapter(idx, chTitle, sb.toString())
            }
        } else {
            val paras = doc.select("body p").joinToString("\n") { "<p>${esc(it.text())}</p>" }
            listOf(ReaderChapter(0, title, "<h1>${esc(title)}</h1>\n$paras"))
        }
        return LoadedBook(title, "FB2", chapters, sourceFile = file)
    }

    private fun loadHtml(file: File, format: String, fallbackTitle: String): LoadedBook {
        val doc = Jsoup.parse(file.readText(Charsets.UTF_8))
        val title = doc.title().trim().ifEmpty { fallbackTitle }
        val bodyHtml = doc.body()?.html() ?: file.readText(Charsets.UTF_8)
        return LoadedBook(title, format, splitHtmlByHeadings(bodyHtml, title), sourceFile = file)
    }

    private fun loadMarkdown(file: File, fallbackTitle: String): LoadedBook {
        val md = file.readText(Charsets.UTF_8)
        val html = markdownToHtml(md)
        val title = Regex("^#\\s+(.+)$", RegexOption.MULTILINE).find(md)?.groupValues?.get(1)?.trim() ?: fallbackTitle
        return LoadedBook(title, "MD", splitHtmlByHeadings(html, title), sourceFile = file)
    }

    private fun loadPlainText(file: File, format: String, fallbackTitle: String): LoadedBook {
        val text = file.readText(Charsets.UTF_8)
        val html = plainTextToHtml(text)
        return LoadedBook(fallbackTitle, format, splitHtmlByHeadings(html, fallbackTitle), sourceFile = file)
    }

    private fun loadCbz(file: File, fallbackTitle: String): LoadedBook {
        val pages = ZipFile(file).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "webp", "gif") }
                .map { it.name }
                .sortedBy { it.lowercase(Locale.ROOT) }
                .toList()
        }
        return LoadedBook(
            title = fallbackTitle,
            format = "CBZ",
            chapters = emptyList(),
            isComic = true,
            comicPageEntries = pages,
            sourceFile = file
        )
    }

    fun readCbzPage(file: File, entryName: String): ByteArray? = runCatching {
        ZipFile(file).use { zip ->
            zip.getEntry(entryName)?.let { zip.getInputStream(it).use { s -> s.readBytes() } }
        }
    }.getOrNull()

    fun splitHtmlByHeadings(html: String, defaultTitle: String): List<ReaderChapter> {
        val headingRegex = Regex("(<h[12][^>]*>.*?</h[12]>)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val matches = headingRegex.findAll(html).toList()
        if (matches.size <= 1) {
            val h = matches.firstOrNull()?.value?.let { Jsoup.parse(it).text().trim() }?.ifEmpty { defaultTitle } ?: defaultTitle
            return listOf(ReaderChapter(0, h, html))
        }
        val chapters = mutableListOf<ReaderChapter>()
        if (matches.first().range.first > 0) {
            val pre = html.substring(0, matches.first().range.first).trim()
            if (Jsoup.parse(pre).text().isNotBlank()) {
                chapters.add(ReaderChapter(0, "Introduction", pre))
            }
        }
        matches.forEachIndexed { idx, match ->
            val start = match.range.first
            val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else html.length
            val chunk = html.substring(start, end)
            val title = Jsoup.parse(match.value).text().trim().ifEmpty { "Chapter ${idx + 1}" }
            chapters.add(ReaderChapter(chapters.size, title, chunk))
        }
        return chapters
    }

    fun markdownToHtml(md: String): String {
        val lines = md.replace("\r\n", "\n").lines()
        val sb = StringBuilder()
        var inCode = false
        var inList = false
        val para = mutableListOf<String>()

        fun flushPara() {
            if (para.isNotEmpty()) {
                sb.append("<p>").append(formatInlineMd(para.joinToString(" "))).append("</p>\n")
                para.clear()
            }
        }
        fun closeList() {
            if (inList) {
                sb.append("</ul>\n")
                inList = false
            }
        }

        for (line in lines) {
            if (line.trim().startsWith("```")) {
                flushPara(); closeList()
                if (!inCode) {
                    sb.append("<pre><code>")
                    inCode = true
                } else {
                    sb.append("</code></pre>\n")
                    inCode = false
                }
                continue
            }
            if (inCode) {
                sb.append(esc(line)).append("\n")
                continue
            }
            val t = line.trim()
            when {
                t.isEmpty() -> { flushPara(); closeList() }
                t.startsWith("### ") -> { flushPara(); closeList(); sb.append("<h3>${formatInlineMd(t.drop(4))}</h3>\n") }
                t.startsWith("## ") -> { flushPara(); closeList(); sb.append("<h2>${formatInlineMd(t.drop(3))}</h2>\n") }
                t.startsWith("# ") -> { flushPara(); closeList(); sb.append("<h1>${formatInlineMd(t.drop(2))}</h1>\n") }
                t.startsWith("> ") -> { flushPara(); closeList(); sb.append("<blockquote>${formatInlineMd(t.drop(2))}</blockquote>\n") }
                t.startsWith("- ") || t.startsWith("* ") -> {
                    flushPara()
                    if (!inList) { sb.append("<ul>\n"); inList = true }
                    sb.append("<li>${formatInlineMd(t.drop(2))}</li>\n")
                }
                t == "---" || t == "***" -> { flushPara(); closeList(); sb.append("<hr/>\n") }
                else -> { closeList(); para.add(t) }
            }
        }
        flushPara(); closeList()
        if (inCode) sb.append("</code></pre>\n")
        return sb.toString()
    }

    private fun formatInlineMd(text: String): String {
        var s = esc(text)
        s = s.replace(Regex("`([^`]+)`")) { "<code>${it.groupValues[1]}</code>" }
        s = s.replace(Regex("\\*\\*([^*]+)\\*\\*")) { "<strong>${it.groupValues[1]}</strong>" }
        s = s.replace(Regex("\\*([^*]+)\\*")) { "<em>${it.groupValues[1]}</em>" }
        s = s.replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)")) { "<a href=\"${it.groupValues[2]}\">${it.groupValues[1]}</a>" }
        return s
    }

    fun plainTextToHtml(text: String): String {
        val normalized = text.replace("\r\n", "\n")
        val blocks = normalized.split(Regex("\n\\s*\n"))
        val chapterHeading = Regex("^(chapter|part|book|section)\\s+[0-9ivxlcdm]+.*$", RegexOption.IGNORE_CASE)
        return blocks.joinToString("\n") { block ->
            val trimmed = block.trim()
            if (trimmed.isEmpty()) ""
            else if (trimmed.length < 80 && chapterHeading.matches(trimmed.lines().first())) {
                "<h2>${esc(trimmed.replace("\n", " "))}</h2>"
            } else {
                "<p>${esc(trimmed).replace("\n", "<br/>")}</p>"
            }
        }
    }

    private fun guessMime(path: String): String = when (path.substringAfterLast('.').lowercase(Locale.ROOT)) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        else -> "image/jpeg"
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
