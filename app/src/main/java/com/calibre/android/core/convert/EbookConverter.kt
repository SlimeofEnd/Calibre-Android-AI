package com.calibre.android.core.convert

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.calibre.android.core.metadata.OpfMetadataParser
import com.calibre.android.core.viewer.BookContentProvider
import com.calibre.android.data.model.Book
import org.jsoup.Jsoup
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Calibre Android on-device e-book conversion pipeline (`ebook-convert`).
 * Supports converting between EPUB, HTML, TXT, MD, FB2, PDF, and CBZ (from comic/image inputs).
 */
object EbookConverter {

    val SUPPORTED_INPUT_FORMATS = listOf("EPUB", "MOBI", "AZW", "AZW3", "FB2", "HTML", "MD", "TXT", "CBZ")
    val SUPPORTED_OUTPUT_FORMATS = listOf("EPUB", "HTML", "TXT", "MD", "FB2", "PDF")

    enum class OutputProfile(val label: String, val pageWidthPt: Int, val pageHeightPt: Int) {
        PHONE("Phone (360×640pt)", 360, 640),
        TABLET("Tablet (540×760pt)", 540, 760),
        KINDLE("Kindle / e-Ink (432×576pt)", 432, 576),
        KOBO("Kobo / 7-inch (460×612pt)", 460, 612),
        A4("A4 Print (595×842pt)", 595, 842)
    }

    data class ConversionOptions(
        val outputFormat: String = "EPUB",
        val titleOverride: String? = null,
        val authorOverride: String? = null,
        val fontSizePx: Int = 16,
        val lineHeight: Float = 1.6f,
        val marginPercent: Int = 5,
        val justifyText: Boolean = true,
        val smartQuotes: Boolean = true,
        val embedCover: Boolean = true,
        val profile: OutputProfile = OutputProfile.TABLET
    )

    data class ConversionResult(
        val outputFile: File,
        val format: String,
        val chaptersProcessed: Int,
        val outputSizeBytes: Long,
        val log: String
    )

    fun convert(
        book: Book,
        sourceFile: File,
        sourceFormat: String,
        coverFile: File?,
        outputFile: File,
        options: ConversionOptions
    ): ConversionResult {
        val log = StringBuilder()
        val srcFmt = sourceFormat.uppercase(Locale.ROOT)
        val outFmt = options.outputFormat.uppercase(Locale.ROOT)
        val title = options.titleOverride?.takeIf { it.isNotBlank() } ?: book.title
        val authors = options.authorOverride?.takeIf { it.isNotBlank() }
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: book.authors

        log.appendLine("Input format: $srcFmt (${sourceFile.length()} bytes)")
        log.appendLine("Output format: $outFmt | Profile: ${options.profile.label}")

        val coverBytes = if (options.embedCover && coverFile?.exists() == true) {
            coverFile.readBytes()
        } else null

        val loaded = BookContentProvider.load(sourceFile, srcFmt, title)
        val chapters = if (loaded.isComic && outFmt == "EPUB") {
            convertCbzToEpub(sourceFile, loaded.comicPageEntries, title, authors, coverBytes, outputFile, options)
            log.appendLine("Packed ${loaded.comicPageEntries.size} comic pages into EPUB.")
            return ConversionResult(outputFile, outFmt, loaded.comicPageEntries.size, outputFile.length(), log.toString())
        } else {
            loaded.chapters.map { ch ->
                val processedHtml = if (options.smartQuotes) applySmartQuotesToHtml(ch.htmlContent) else ch.htmlContent
                EpubBuilder.Chapter(ch.title, processedHtml, "ch_${ch.index + 1}")
            }
        }

        log.appendLine("Parsed ${chapters.size} chapter(s)/section(s).")

        outputFile.parentFile?.mkdirs()
        when (outFmt) {
            "EPUB" -> {
                EpubBuilder.build(
                    EpubBuilder.EpubOptions(
                        title = title,
                        authors = authors,
                        language = book.language.ifBlank { "en" },
                        publisher = book.publisher ?: "Calibre Android",
                        description = book.comments,
                        tags = book.tags,
                        identifier = book.uuid.ifBlank { java.util.UUID.randomUUID().toString() },
                        coverBytes = coverBytes,
                        coverMime = if (coverBytes != null && coverBytes.size >= 4 && coverBytes[1] == 'P'.code.toByte()) "image/png" else "image/jpeg",
                        fontSizePx = options.fontSizePx,
                        lineHeight = options.lineHeight,
                        justifyText = options.justifyText,
                        marginPercent = options.marginPercent
                    ),
                    chapters,
                    outputFile
                )
            }
            "HTML" -> outputFile.writeText(buildSingleHtml(title, authors, chapters, options), Charsets.UTF_8)
            "TXT" -> outputFile.writeText(buildPlainText(title, authors, chapters), Charsets.UTF_8)
            "MD" -> outputFile.writeText(buildMarkdown(title, authors, chapters), Charsets.UTF_8)
            "FB2" -> outputFile.writeText(buildFb2(title, authors, book, chapters), Charsets.UTF_8)
            "PDF" -> buildPdf(title, authors, chapters, options, outputFile)
            else -> error("Unsupported output format: $outFmt")
        }

        log.appendLine("Conversion complete → ${outputFile.name} (${outputFile.length()} bytes)")
        return ConversionResult(
            outputFile = outputFile,
            format = outFmt,
            chaptersProcessed = chapters.size,
            outputSizeBytes = outputFile.length(),
            log = log.toString()
        )
    }

    private fun convertCbzToEpub(
        cbzFile: File,
        pageEntries: List<String>,
        title: String,
        authors: List<String>,
        coverBytes: ByteArray?,
        outputFile: File,
        options: ConversionOptions
    ) {
        val extraImages = linkedMapOf<String, Pair<ByteArray, String>>()
        val chapters = mutableListOf<EpubBuilder.Chapter>()
        ZipFile(cbzFile).use { zip ->
            pageEntries.forEachIndexed { idx, entryName ->
                val ext = entryName.substringAfterLast('.').lowercase(Locale.ROOT)
                val mime = when (ext) {
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    "gif" -> "image/gif"
                    else -> "image/jpeg"
                }
                val bytes = zip.getEntry(entryName)?.let { zip.getInputStream(it).use { s -> s.readBytes() } } ?: return@forEachIndexed
                val name = "page_${idx + 1}.$ext"
                extraImages[name] = Pair(bytes, mime)
                chapters.add(
                    EpubBuilder.Chapter(
                        title = "Page ${idx + 1}",
                        htmlBody = """<div style="text-align:center;"><img src="images/$name" alt="Page ${idx + 1}"/></div>"""
                    )
                )
            }
        }
        EpubBuilder.build(
            EpubBuilder.EpubOptions(
                title = title,
                authors = authors,
                coverBytes = coverBytes,
                extraImages = extraImages,
                fontSizePx = options.fontSizePx,
                lineHeight = options.lineHeight,
                justifyText = false,
                marginPercent = 0
            ),
            chapters,
            outputFile
        )
    }

    private fun buildSingleHtml(
        title: String,
        authors: List<String>,
        chapters: List<EpubBuilder.Chapter>,
        options: ConversionOptions
    ): String {
        val align = if (options.justifyText) "justify" else "left"
        val body = chapters.joinToString("\n<hr/>\n") { "<section>\n${it.htmlBody}\n</section>" }
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="author" content="${OpfMetadataParser.esc(authors.joinToString(", "))}"/>
<meta name="viewport" content="width=device-width, initial-scale=1"/>
<title>${OpfMetadataParser.esc(title)}</title>
<style>
body { font-family: Georgia, serif; max-width: 740px; margin: 2em auto; padding: ${options.marginPercent}%; font-size: ${options.fontSizePx}px; line-height: ${options.lineHeight}; text-align: $align; color: #1f1b16; background: #faf6ee; }
h1, h2, h3 { font-family: sans-serif; color: #4a2408; }
img { max-width: 100%; height: auto; }
hr { border: none; border-top: 1px solid #d5cbb8; margin: 2em 0; }
</style>
</head>
<body>
<header>
  <h1>${OpfMetadataParser.esc(title)}</h1>
  <p><em>${OpfMetadataParser.esc(authors.joinToString(", "))}</em></p>
</header>
<hr/>
$body
</body>
</html>"""
    }

    private fun buildPlainText(title: String, authors: List<String>, chapters: List<EpubBuilder.Chapter>): String {
        val sb = StringBuilder()
        sb.appendLine(title.uppercase(Locale.ROOT))
        sb.appendLine("by ${authors.joinToString(", ")}")
        sb.appendLine("=".repeat(minOf(60, maxOf(20, title.length))))
        sb.appendLine()
        chapters.forEach { ch ->
            sb.appendLine(ch.title)
            sb.appendLine("-".repeat(minOf(40, ch.title.length.coerceAtLeast(3))))
            val doc = Jsoup.parse(ch.htmlBody)
            doc.select("br").append("\\n")
            doc.select("p, h1, h2, h3, li, blockquote").prepend("\\n\\n")
            val text = doc.text().replace("\\n", "\n").replace(Regex("\n{3,}"), "\n\n").trim()
            sb.appendLine(text)
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun buildMarkdown(title: String, authors: List<String>, chapters: List<EpubBuilder.Chapter>): String {
        val sb = StringBuilder()
        sb.appendLine("# $title")
        sb.appendLine()
        sb.appendLine("*by ${authors.joinToString(", ")}*")
        sb.appendLine()
        sb.appendLine("---")
        sb.appendLine()
        chapters.forEach { ch ->
            sb.appendLine("## ${ch.title}")
            sb.appendLine()
            val doc = Jsoup.parse(ch.htmlBody)
            doc.body()?.children()?.forEach { el ->
                when (el.tagName().lowercase()) {
                    "h1", "h2" -> sb.appendLine("## ${el.text()}\n")
                    "h3" -> sb.appendLine("### ${el.text()}\n")
                    "blockquote" -> sb.appendLine("> ${el.text()}\n")
                    "ul", "ol" -> {
                        el.select("li").forEach { li -> sb.appendLine("- ${li.text()}") }
                        sb.appendLine()
                    }
                    "pre" -> sb.appendLine("```\n${el.text()}\n```\n")
                    else -> if (el.text().isNotBlank()) sb.appendLine("${el.text()}\n")
                }
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun buildFb2(title: String, authors: List<String>, book: Book, chapters: List<EpubBuilder.Chapter>): String {
        val authorXml = authors.joinToString("\n") { name ->
            val parts = name.trim().split(Regex("\\s+"))
            val first = parts.firstOrNull().orEmpty()
            val last = if (parts.size > 1) parts.last() else ""
            """      <author><first-name>${OpfMetadataParser.esc(first)}</first-name><last-name>${OpfMetadataParser.esc(last)}</last-name></author>"""
        }
        val sectionsXml = chapters.joinToString("\n") { ch ->
            val doc = Jsoup.parse(ch.htmlBody)
            val paras = doc.select("p, li, blockquote").map { it.text().trim() }.filter { it.isNotEmpty() }
                .ifEmpty { listOf(doc.text().trim()) }
                .joinToString("\n") { "      <p>${OpfMetadataParser.esc(it)}</p>" }
            """    <section>
      <title><p>${OpfMetadataParser.esc(ch.title)}</p></title>
$paras
    </section>"""
        }
        return """<?xml version="1.0" encoding="utf-8"?>
<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
  <description>
    <title-info>
      <genre>${OpfMetadataParser.esc(book.tags.firstOrNull() ?: "prose")}</genre>
$authorXml
      <book-title>${OpfMetadataParser.esc(title)}</book-title>
      <annotation><p>${OpfMetadataParser.esc(book.comments)}</p></annotation>
      <lang>${OpfMetadataParser.esc(book.language.take(2).ifBlank { "en" })}</lang>
    </title-info>
  </description>
  <body>
$sectionsXml
  </body>
</FictionBook>"""
    }

    private fun buildPdf(
        title: String,
        authors: List<String>,
        chapters: List<EpubBuilder.Chapter>,
        options: ConversionOptions,
        outputFile: File
    ) {
        val pdf = PdfDocument()
        val width = options.profile.pageWidthPt
        val height = options.profile.pageHeightPt
        val margin = (width * options.marginPercent / 100f).coerceIn(24f, 54f)
        val contentWidth = (width - margin * 2).toInt()
        val contentHeight = height - margin * 2 - 20f

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(31, 27, 22)
            textSize = (options.fontSizePx * 0.72f).coerceIn(9f, 18f)
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(74, 36, 8)
            textSize = textPaint.textSize * 1.6f
            isFakeBoldText = true
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 9f
            textAlign = Paint.Align.CENTER
        }

        val fullText = buildString {
            appendLine(title)
            appendLine("by ${authors.joinToString(", ")}")
            appendLine()
            chapters.forEach { ch ->
                appendLine()
                appendLine(ch.title)
                appendLine()
                val doc = Jsoup.parse(ch.htmlBody)
                doc.select("p, h1, h2, h3, li, blockquote").forEach { el ->
                    val t = el.text().trim()
                    if (t.isNotEmpty()) {
                        appendLine(t)
                        appendLine()
                    }
                }
            }
        }

        val layout = StaticLayout.Builder.obtain(fullText, 0, fullText.length, textPaint, contentWidth)
            .setAlignment(if (options.justifyText) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, options.lineHeight)
            .build()

        var pageNum = 1
        var lineIdx = 0
        val totalLines = layout.lineCount
        while (lineIdx < totalLines) {
            val pageInfo = PdfDocument.PageInfo.Builder(width, height, pageNum).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas
            val startTop = layout.getLineTop(lineIdx)
            var endLine = lineIdx
            while (endLine < totalLines && (layout.getLineBottom(endLine) - startTop) <= contentHeight) {
                endLine++
            }
            if (endLine == lineIdx) endLine++

            canvas.save()
            canvas.translate(margin, margin - startTop)
            canvas.clipRect(0f, startTop.toFloat(), contentWidth.toFloat(), layout.getLineBottom(endLine - 1).toFloat())
            layout.draw(canvas)
            canvas.restore()

            canvas.drawText("$pageNum", width / 2f, height - 16f, footerPaint)
            pdf.finishPage(page)
            lineIdx = endLine
            pageNum++
            if (pageNum > 500) break
        }

        FileOutputStream(outputFile).use { pdf.writeTo(it) }
        pdf.close()
    }

    fun applySmartQuotesToHtml(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        doc.allElements.forEach { el ->
            el.textNodes().forEach { node ->
                val raw = node.text()
                val smart = raw
                    .replace(Regex("(^|[\\s(\\[])\""), "$1\u201C")
                    .replace("\"", "\u201D")
                    .replace(Regex("(^|[\\s(\\[])'"), "$1\u2018")
                    .replace("'", "\u2019")
                    .replace("--", "\u2014")
                    .replace("...", "\u2026")
                if (smart != raw) node.text(smart)
            }
        }
        return doc.body().html()
    }
}
