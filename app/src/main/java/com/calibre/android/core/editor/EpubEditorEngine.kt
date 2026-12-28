package com.calibre.android.core.editor

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Calibre Android E-book Editor engine (`ebook-edit`).
 * Opens an EPUB package, lets users inspect/edit/add/delete internal XHTML/CSS/OPF/NCX files,
 * validates the EPUB structure, beautifies markup, and repackages cleanly.
 */
object EpubEditorEngine {

    data class PackageEntry(
        val path: String,
        val bytes: ByteArray,
        val isText: Boolean
    ) {
        val textContent: String
            get() = if (isText) String(bytes, Charsets.UTF_8) else ""

        val sizeBytes: Int
            get() = bytes.size

        val category: String
            get() {
                val lower = path.lowercase(Locale.ROOT)
                return when {
                    lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") -> "Text"
                    lower.endsWith(".css") -> "Styles"
                    lower.endsWith(".opf") || lower.endsWith(".ncx") || lower.endsWith(".xml") -> "Metadata / Structure"
                    lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".svg") || lower.endsWith(".gif") -> "Images"
                    lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".woff") || lower.endsWith(".woff2") -> "Fonts"
                    else -> "Misc"
                }
            }
    }

    data class ValidationIssue(
        val severity: Severity,
        val path: String,
        val message: String
    ) {
        enum class Severity { ERROR, WARNING, INFO }
    }

    class EpubPackage(val entries: MutableList<PackageEntry>) {
        fun getEntry(path: String): PackageEntry? = entries.firstOrNull { it.path == path }

        fun updateText(path: String, newText: String) {
            val idx = entries.indexOfFirst { it.path == path }
            val updated = PackageEntry(path, newText.toByteArray(Charsets.UTF_8), true)
            if (idx >= 0) entries[idx] = updated else entries.add(updated)
        }

        fun addFile(path: String, bytes: ByteArray) {
            val isText = isTextPath(path)
            val idx = entries.indexOfFirst { it.path == path }
            val entry = PackageEntry(path, bytes, isText)
            if (idx >= 0) entries[idx] = entry else entries.add(entry)
        }

        fun deleteEntry(path: String) {
            if (path == "mimetype" || path == "META-INF/container.xml") return
            entries.removeAll { it.path == path }
        }
    }

    fun open(epubFile: File): EpubPackage {
        val list = mutableListOf<PackageEntry>()
        ZipFile(epubFile).use { zip ->
            zip.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                list.add(PackageEntry(entry.name, bytes, isTextPath(entry.name)))
            }
        }
        return EpubPackage(list.sortedWith(compareBy({ it.category }, { it.path })).toMutableList())
    }

    fun save(pkg: EpubPackage, outputFile: File) {
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
        ZipOutputStream(FileOutputStream(tempFile)).use { zip ->
            // Write mimetype uncompressed first
            val mimeEntryData = pkg.getEntry("mimetype")?.bytes ?: "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimeEntryData) }
            val mimeZipEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeEntryData.size.toLong()
                compressedSize = mimeEntryData.size.toLong()
                this.crc = crc.value
            }
            zip.putNextEntry(mimeZipEntry)
            zip.write(mimeEntryData)
            zip.closeEntry()

            pkg.entries.filter { it.path != "mimetype" }.forEach { entry ->
                zip.putNextEntry(ZipEntry(entry.path))
                zip.write(entry.bytes)
                zip.closeEntry()
            }
        }
        if (outputFile.exists()) outputFile.delete()
        tempFile.renameTo(outputFile)
    }

    fun checkBook(pkg: EpubPackage): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val paths = pkg.entries.map { it.path }.toSet()

        // 1. Check mimetype
        val mime = pkg.getEntry("mimetype")
        if (mime == null) {
            issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, "mimetype", "Missing mimetype file"))
        } else if (String(mime.bytes, Charsets.US_ASCII).trim() != "application/epub+zip") {
            issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, "mimetype", "Invalid mimetype content"))
        }

        // 2. Check container.xml
        val container = pkg.getEntry("META-INF/container.xml")
        var opfPath: String? = null
        if (container == null) {
            issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, "META-INF/container.xml", "Missing container.xml"))
        } else {
            val doc = Jsoup.parse(container.textContent, "", Parser.xmlParser())
            opfPath = doc.selectFirst("rootfile")?.attr("full-path")?.ifBlank { null }
            if (opfPath == null) {
                issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, "META-INF/container.xml", "Missing <rootfile full-path>"))
            } else if (opfPath !in paths) {
                issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, opfPath, "Referenced OPF file not found in archive"))
            }
        }

        // 3. Check OPF manifest & spine
        if (opfPath != null && opfPath in paths) {
            val opfEntry = pkg.getEntry(opfPath)!!
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opfDoc = Jsoup.parse(opfEntry.textContent, "", Parser.xmlParser())

            if (opfDoc.selectFirst("dc\\:title, title")?.text().isNullOrBlank()) {
                issues.add(ValidationIssue(ValidationIssue.Severity.WARNING, opfPath, "Missing <dc:title> metadata"))
            }
            if (opfDoc.select("dc\\:identifier, identifier").isEmpty()) {
                issues.add(ValidationIssue(ValidationIssue.Severity.WARNING, opfPath, "Missing <dc:identifier> metadata"))
            }
            if (opfDoc.selectFirst("dc\\:language, language")?.text().isNullOrBlank()) {
                issues.add(ValidationIssue(ValidationIssue.Severity.WARNING, opfPath, "Missing <dc:language> metadata"))
            }

            val manifestIds = mutableSetOf<String>()
            opfDoc.select("manifest item").forEach { item ->
                val id = item.attr("id")
                val href = item.attr("href")
                manifestIds.add(id)
                val full = resolvePath(opfDir, href)
                if (full !in paths) {
                    issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, full, "Manifest item '$id' missing file: $href"))
                }
            }

            opfDoc.select("spine itemref").forEach { ref ->
                val idref = ref.attr("idref")
                if (idref !in manifestIds) {
                    issues.add(ValidationIssue(ValidationIssue.Severity.ERROR, opfPath, "Spine references unknown manifest id '$idref'"))
                }
            }
        }

        // 4. Check HTML files for missing titles or unclosed parser errors
        pkg.entries.filter { it.category == "Text" }.forEach { entry ->
            val xmlParser = Parser.xmlParser().setTrackErrors(5)
            Jsoup.parse(entry.textContent, "", xmlParser)
            xmlParser.errors.forEach { err ->
                issues.add(ValidationIssue(ValidationIssue.Severity.WARNING, entry.path, "XML warning: ${err.errorMessage}"))
            }
        }

        if (issues.isEmpty()) {
            issues.add(ValidationIssue(ValidationIssue.Severity.INFO, "EPUB", "No errors or warnings found. EPUB package looks healthy!"))
        }
        return issues
    }

    fun beautify(path: String, content: String): String {
        val lower = path.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".xml") || lower.endsWith(".opf") || lower.endsWith(".ncx") -> {
                val doc = Jsoup.parse(content, "", Parser.xmlParser())
                doc.outputSettings().prettyPrint(true).indentAmount(2)
                doc.outerHtml()
            }
            lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") -> {
                val doc = Jsoup.parse(content)
                doc.outputSettings().prettyPrint(true).indentAmount(2)
                doc.outerHtml()
            }
            lower.endsWith(".css") -> {
                content
                    .replace(Regex("\\s*\\{\\s*"), " {\n  ")
                    .replace(Regex("\\s*;\\s*"), ";\n  ")
                    .replace(Regex("\\s*}\\s*"), "\n}\n\n")
                    .replace("  \n}", "}")
                    .trim()
            }
            else -> content
        }
    }

    private fun isTextPath(path: String): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        return lower == "mimetype" || listOf(".xml", ".opf", ".ncx", ".xhtml", ".html", ".htm", ".css", ".txt", ".svg", ".js", ".json")
            .any { lower.endsWith(it) }
    }

    private fun resolvePath(baseDir: String, href: String): String {
        val clean = href.substringBefore('#').trimStart('/')
        if (baseDir.isEmpty()) return clean
        val stack = ArrayDeque<String>()
        "$baseDir/$clean".split("/").forEach { seg ->
            when (seg) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(seg)
            }
        }
        return stack.joinToString("/")
    }
}
