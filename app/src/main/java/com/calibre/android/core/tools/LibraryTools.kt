package com.calibre.android.core.tools

import com.calibre.android.core.convert.EpubBuilder
import com.calibre.android.core.editor.EpubEditorEngine
import com.calibre.android.core.metadata.OpfMetadataParser
import com.calibre.android.data.model.Book
import com.google.gson.GsonBuilder
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Calibre Android maintenance & library tools (`ebook-polish`, `calibredb check_library`,
 * duplicate finder, catalog generator, and library backup).
 */
object LibraryTools {

    data class LibraryCheckReport(
        val healthyBooks: Int,
        val missingFiles: List<String>,
        val missingCovers: List<String>,
        val missingOpf: List<String>,
        val totalChecked: Int
    ) {
        val isClean: Boolean
            get() = missingFiles.isEmpty() && missingCovers.isEmpty() && missingOpf.isEmpty()
    }

    data class DuplicateGroup(
        val reason: String,
        val books: List<Book>
    )

    fun checkLibrary(
        books: List<Book>,
        bookDirProvider: (Book) -> File,
        formatFileProvider: (Book, String) -> File?
    ): LibraryCheckReport {
        val missingFiles = mutableListOf<String>()
        val missingCovers = mutableListOf<String>()
        val missingOpf = mutableListOf<String>()
        var healthy = 0

        books.forEach { book ->
            val dir = bookDirProvider(book)
            var ok = true
            book.formats.forEach { fmt ->
                val f = formatFileProvider(book, fmt.format)
                if (f == null || !f.exists()) {
                    missingFiles.add("${book.title} [${fmt.format}]")
                    ok = false
                }
            }
            if (book.hasCover && !File(dir, "cover.jpg").exists()) {
                missingCovers.add(book.title)
                ok = false
            }
            if (!File(dir, "metadata.opf").exists()) {
                missingOpf.add(book.title)
                ok = false
            }
            if (ok) healthy++
        }
        return LibraryCheckReport(healthy, missingFiles, missingCovers, missingOpf, books.size)
    }

    fun findDuplicates(books: List<Book>): List<DuplicateGroup> {
        val groups = mutableListOf<DuplicateGroup>()

        // Group by normalized title + author
        val byTitleAuthor = books.groupBy {
            "${it.title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")}|" +
                it.primaryAuthor.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        }
        byTitleAuthor.values.filter { it.size > 1 }.forEach { dupes ->
            groups.add(DuplicateGroup("Same title & author", dupes))
        }

        // Group by ISBN
        val byIsbn = books.filter { !it.isbn.isNullOrBlank() }
            .groupBy { it.isbn!!.replace(Regex("[^0-9Xx]"), "").uppercase(Locale.ROOT) }
        byIsbn.values.filter { it.size > 1 }.forEach { dupes ->
            if (groups.none { g -> g.books.map { it.id }.toSet() == dupes.map { it.id }.toSet() }) {
                groups.add(DuplicateGroup("Matching ISBN (${dupes.first().isbn})", dupes))
            }
        }
        return groups
    }

    /**
     * Polishes an EPUB by updating its internal OPF metadata and cover image from the library DB.
     */
    fun polishEpub(book: Book, epubFile: File, coverFile: File?): String {
        val pkg = EpubEditorEngine.open(epubFile)
        val containerEntry = pkg.getEntry("META-INF/container.xml")
            ?: return "Skipped: missing container.xml"
        val containerDoc = Jsoup.parse(containerEntry.textContent, "", Parser.xmlParser())
        val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")
            ?: return "Skipped: OPF path not found"
        val opfEntry = pkg.getEntry(opfPath) ?: return "Skipped: $opfPath missing"
        val opfDir = opfPath.substringBeforeLast('/', "")

        val opfDoc = Jsoup.parse(opfEntry.textContent, "", Parser.xmlParser())
        val metadataEl = opfDoc.selectFirst("metadata") ?: return "Skipped: <metadata> missing"

        // Update title
        metadataEl.select("dc\\:title, title").remove()
        metadataEl.appendElement("dc:title").text(book.title)

        // Update authors
        metadataEl.select("dc\\:creator, creator").remove()
        book.authors.forEach { author ->
            metadataEl.appendElement("dc:creator").text(author)
        }

        // Update tags/subjects
        metadataEl.select("dc\\:subject, subject").remove()
        book.tags.forEach { tag ->
            metadataEl.appendElement("dc:subject").text(tag)
        }

        // Update description
        if (book.comments.isNotBlank()) {
            metadataEl.select("dc\\:description, description").remove()
            metadataEl.appendElement("dc:description").text(book.comments)
        }

        // Update publisher
        if (!book.publisher.isNullOrBlank()) {
            metadataEl.select("dc\\:publisher, publisher").remove()
            metadataEl.appendElement("dc:publisher").text(book.publisher)
        }

        // Embed updated cover if available
        var updatedCover = false
        if (coverFile != null && coverFile.exists()) {
            val coverBytes = coverFile.readBytes()
            val coverId = opfDoc.selectFirst("meta[name=cover]")?.attr("content")
            val coverHref = coverId?.let { id -> opfDoc.selectFirst("item[id=$id]")?.attr("href") }
                ?: opfDoc.selectFirst("item[properties*=cover-image]")?.attr("href")
            if (!coverHref.isNullOrBlank()) {
                val targetPath = if (opfDir.isEmpty()) coverHref else "$opfDir/$coverHref"
                pkg.addFile(targetPath, coverBytes)
                updatedCover = true
            }
        }

        opfDoc.outputSettings().prettyPrint(true).indentAmount(2)
        pkg.updateText(opfPath, opfDoc.outerHtml())
        EpubEditorEngine.save(pkg, epubFile)
        return "Polished '${book.title}'" + if (updatedCover) " (metadata + cover embedded)" else " (metadata embedded)"
    }

    fun generateCatalog(books: List<Book>, format: String, outputFile: File): File {
        outputFile.parentFile?.mkdirs()
        when (format.uppercase(Locale.ROOT)) {
            "CSV" -> {
                val sb = StringBuilder("id,title,authors,series,series_index,tags,publisher,rating,language,formats,isbn\n")
                books.forEach { b ->
                    fun q(s: String) = "\"${s.replace("\"", "\"\"")}\""
                    sb.appendLine(
                        listOf(
                            b.id.toString(),
                            q(b.title),
                            q(b.authorsDisplay),
                            q(b.series.orEmpty()),
                            b.seriesIndex.toString(),
                            q(b.tags.joinToString("; ")),
                            q(b.publisher.orEmpty()),
                            b.starRating.toString(),
                            q(b.language),
                            q(b.formats.joinToString(";") { it.format }),
                            q(b.isbn.orEmpty())
                        ).joinToString(",")
                    )
                }
                outputFile.writeText(sb.toString(), Charsets.UTF_8)
            }
            "JSON" -> {
                val gson = GsonBuilder().setPrettyPrinting().create()
                outputFile.writeText(gson.toJson(books), Charsets.UTF_8)
            }
            "HTML" -> {
                val rows = books.joinToString("\n") { b ->
                    "<tr><td>${b.id}</td><td>${OpfMetadataParser.esc(b.title)}</td>" +
                        "<td>${OpfMetadataParser.esc(b.authorsDisplay)}</td>" +
                        "<td>${OpfMetadataParser.esc(b.series.orEmpty())}</td>" +
                        "<td>${OpfMetadataParser.esc(b.tags.joinToString(", "))}</td>" +
                        "<td>${b.formats.joinToString(", ") { it.format }}</td></tr>"
                }
                outputFile.writeText(
                    """<!DOCTYPE html><html><head><meta charset="utf-8"/><title>Calibre Android Catalog</title>
<style>body{font-family:sans-serif;padding:24px;background:#faf6ee}table{width:100%;border-collapse:collapse;background:#fff}th,td{border:1px solid #d5cbb8;padding:8px;text-align:left}th{background:#5c2c06;color:#fff}</style></head>
<body><h1>Calibre Android Library Catalog (${books.size} books)</h1>
<table><thead><tr><th>ID</th><th>Title</th><th>Authors</th><th>Series</th><th>Tags</th><th>Formats</th></tr></thead>
<tbody>$rows</tbody></table></body></html>""",
                    Charsets.UTF_8
                )
            }
            "EPUB" -> {
                val rows = books.joinToString("\n") { b ->
                    "<li><strong>${OpfMetadataParser.esc(b.title)}</strong> — ${OpfMetadataParser.esc(b.authorsDisplay)}" +
                        " (${b.formats.joinToString(", ") { it.format }})</li>"
                }
                EpubBuilder.build(
                    EpubBuilder.EpubOptions(title = "Calibre Android Library Catalog", authors = listOf("Calibre Android")),
                    listOf(EpubBuilder.Chapter("Catalog (${books.size} books)", "<h1>Library Catalog</h1><ul>$rows</ul>")),
                    outputFile
                )
            }
            else -> error("Unsupported catalog format: $format")
        }
        return outputFile
    }

    fun backupLibraryToZip(libraryDir: File, outputZip: File): File {
        outputZip.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(outputZip)).use { zip ->
            libraryDir.walkTopDown().filter { it.isFile }.forEach { file ->
                val rel = file.relativeTo(libraryDir).path.replace('\\', '/')
                zip.putNextEntry(ZipEntry(rel))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return outputZip
    }
}
