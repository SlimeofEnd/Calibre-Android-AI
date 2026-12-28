package com.calibre.android.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.calibre.android.core.convert.EpubBuilder
import com.calibre.android.core.metadata.BookMetadataExtractor
import com.calibre.android.core.metadata.OpfMetadataParser
import com.calibre.android.data.db.CalibreDatabaseHelper
import com.calibre.android.data.db.CalibreSchema
import com.calibre.android.data.model.Book
import com.calibre.android.data.model.BookBookmark
import com.calibre.android.data.model.BookFormat
import com.calibre.android.data.model.CustomColumnDef
import com.calibre.android.data.model.LibraryStats
import com.calibre.android.data.model.NewsFeedRecord
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class LibraryRepository(private val context: Context) {

    val libraryDir: File = File(context.filesDir, "calibre_library").apply { mkdirs() }
    val dbHelper = CalibreDatabaseHelper(libraryDir)
    private val gson = Gson()

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books.asStateFlow()

    private val _customColumns = MutableStateFlow<List<CustomColumnDef>>(emptyList())
    val customColumns: StateFlow<List<CustomColumnDef>> = _customColumns.asStateFlow()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        if (dbHelper.getAllBooks().isEmpty()) {
            seedWelcomeBook()
        }
        refresh()
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _books.value = dbHelper.getAllBooks()
        _customColumns.value = dbHelper.getCustomColumns()
    }

    fun getLibraryStats(): LibraryStats {
        val list = _books.value
        val authors = list.flatMap { it.authors }.map { it.lowercase(Locale.ROOT) }.toSet().size
        val tags = list.flatMap { it.tags }.map { it.lowercase(Locale.ROOT) }.toSet().size
        val series = list.mapNotNull { it.series?.lowercase(Locale.ROOT) }.toSet().size
        val formatCounts = mutableMapOf<String, Int>()
        var totalSize = 0L
        list.forEach { b ->
            b.formats.forEach { f ->
                formatCounts[f.format] = (formatCounts[f.format] ?: 0) + 1
                totalSize += f.uncompressedSize
            }
        }
        return LibraryStats(
            totalBooks = list.size,
            totalAuthors = authors,
            totalTags = tags,
            totalSeries = series,
            formatCounts = formatCounts.toSortedMap(),
            totalSizeBytes = totalSize
        )
    }

    fun getBookDir(book: Book): File {
        val rel = book.path.ifBlank {
            "${CalibreSchema.sanitizePathSegment(book.primaryAuthor)}/${CalibreSchema.sanitizePathSegment(book.title)} (${book.id})"
        }
        return File(libraryDir, rel).apply { mkdirs() }
    }

    fun getBookCoverFile(book: Book): File = File(getBookDir(book), "cover.jpg")

    fun getBookFormatFile(book: Book, format: String): File? {
        val upper = format.uppercase(Locale.ROOT)
        val entry = book.formats.firstOrNull { it.format.equals(upper, ignoreCase = true) }
        val dir = getBookDir(book)
        if (entry != null) {
            val candidate = File(dir, "${entry.fileName}.${upper.lowercase(Locale.ROOT)}")
            if (candidate.exists()) return candidate
        }
        return dir.listFiles()?.firstOrNull { it.extension.equals(upper, ignoreCase = true) }
    }

    suspend fun importBookFromUri(uri: Uri): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveFileName(uri) ?: "imported_book.epub"
            val ext = displayName.substringAfterLast('.', "epub").lowercase(Locale.ROOT)
            val tempFile = File(context.cacheDir, "import_${System.currentTimeMillis()}.$ext")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                } ?: error("Unable to open selected file")
                addBookFromFile(tempFile, displayName)
            } finally {
                tempFile.delete()
            }
        }
    }

    suspend fun addBookFromFile(
        sourceFile: File,
        originalFileName: String = sourceFile.name,
        overrideBook: Book? = null,
        overrideCoverBytes: ByteArray? = null
    ): Book = withContext(Dispatchers.IO) {
        val extracted = BookMetadataExtractor.extract(sourceFile, originalFileName)
        val meta = overrideBook ?: extracted.book
        val coverBytes = overrideCoverBytes ?: extracted.coverBytes
        val fmtUpper = extracted.format.uppercase(Locale.ROOT)
        val fmtLower = fmtUpper.lowercase(Locale.ROOT)

        val baseFileName = CalibreSchema.sanitizePathSegment("${meta.title} - ${meta.primaryAuthor}", 60)
        val bookToInsert = meta.copy(
            hasCover = coverBytes != null,
            formats = listOf(BookFormat(fmtUpper, sourceFile.length(), baseFileName))
        )
        val id = dbHelper.insertBook(bookToInsert)
        val stored = dbHelper.getBookById(id) ?: bookToInsert.copy(id = id)
        val bookDir = getBookDir(stored)

        val destFile = File(bookDir, "$baseFileName.$fmtLower")
        sourceFile.copyTo(destFile, overwrite = true)

        if (coverBytes != null && coverBytes.isNotEmpty()) {
            File(bookDir, "cover.jpg").writeBytes(coverBytes)
        }
        OpfMetadataParser.write(stored, File(bookDir, "metadata.opf"))

        refresh()
        stored
    }

    suspend fun saveConvertedFormat(bookId: Long, format: String, convertedFile: File): Book =
        withContext(Dispatchers.IO) {
            val book = dbHelper.getBookById(bookId) ?: error("Book not found")
            val upper = format.uppercase(Locale.ROOT)
            val lower = upper.lowercase(Locale.ROOT)
            val baseName = CalibreSchema.sanitizePathSegment("${book.title} - ${book.primaryAuthor}", 60)
            val dest = File(getBookDir(book), "$baseName.$lower")
            if (convertedFile.absolutePath != dest.absolutePath) {
                convertedFile.copyTo(dest, overwrite = true)
            }
            dbHelper.addOrUpdateFormat(bookId, BookFormat(upper, dest.length(), baseName))
            val updated = dbHelper.getBookById(bookId) ?: book
            OpfMetadataParser.write(updated, File(getBookDir(updated), "metadata.opf"))
            refresh()
            updated
        }

    suspend fun updateBook(book: Book, newCoverBytes: ByteArray? = null) = withContext(Dispatchers.IO) {
        val dir = getBookDir(book)
        val hasCover = if (newCoverBytes != null && newCoverBytes.isNotEmpty()) {
            File(dir, "cover.jpg").writeBytes(newCoverBytes)
            true
        } else {
            book.hasCover && File(dir, "cover.jpg").exists()
        }
        val updated = book.copy(hasCover = hasCover)
        dbHelper.updateBook(updated)
        OpfMetadataParser.write(updated, File(dir, "metadata.opf"))
        refresh()
    }

    suspend fun deleteBook(bookId: Long) = withContext(Dispatchers.IO) {
        val book = dbHelper.getBookById(bookId)
        if (book != null) {
            val dir = getBookDir(book)
            dir.deleteRecursively()
            // Clean empty author directory
            dir.parentFile?.let { parent ->
                if (parent != libraryDir && parent.listFiles()?.isEmpty() == true) {
                    parent.delete()
                }
            }
        }
        dbHelper.deleteBook(bookId)
        refresh()
    }

    suspend fun deleteFormat(bookId: Long, format: String) = withContext(Dispatchers.IO) {
        val book = dbHelper.getBookById(bookId) ?: return@withContext
        getBookFormatFile(book, format)?.delete()
        dbHelper.deleteFormat(bookId, format)
        refresh()
    }

    fun saveReadingPosition(bookId: Long, format: String, cfi: String, posFrac: Float) {
        dbHelper.setLastReadPosition(bookId, format, cfi, posFrac)
        val current = _books.value.toMutableList()
        val idx = current.indexOfFirst { it.id == bookId }
        if (idx >= 0) {
            current[idx] = current[idx].copy(readingProgress = maxOf(current[idx].readingProgress, posFrac))
            _books.value = current
        }
    }

    fun getReadingPosition(bookId: Long, format: String): Pair<String, Float>? =
        dbHelper.getLastReadPosition(bookId, format)

    fun saveBookmark(bm: BookBookmark) = dbHelper.saveBookmark(bm)
    fun getBookmarks(bookId: Long): List<BookBookmark> = dbHelper.getBookmarks(bookId)
    fun deleteBookmark(id: Long) = dbHelper.deleteBookmark(id)

    fun getPreference(key: String, default: String = ""): String = dbHelper.getPreference(key, default)
    fun setPreference(key: String, value: String) = dbHelper.setPreference(key, value)

    suspend fun addCustomColumn(label: String, name: String, datatype: String, isMultiple: Boolean) =
        withContext(Dispatchers.IO) {
            dbHelper.addCustomColumn(label, name, datatype, isMultiple)
            refresh()
        }

    fun saveNewsFeed(feed: NewsFeedRecord) {
        dbHelper.saveFeedRecord(feed.title, gson.toJson(feed))
    }

    fun getCustomNewsFeeds(): List<NewsFeedRecord> = dbHelper.getFeeds().mapNotNull { (_, json) ->
        runCatching { gson.fromJson(json, NewsFeedRecord::class.java) }.getOrNull()
    }

    fun deleteNewsFeed(title: String) = dbHelper.deleteFeed(title)

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment
    }

    private fun seedWelcomeBook() {
        val coverBytes = runCatching {
            context.assets.open("calibre_logo.png").use { it.readBytes() }
        }.getOrNull()

        val tempEpub = File(context.cacheDir, "welcome_calibre_android.epub")
        val options = EpubBuilder.EpubOptions(
            title = "Quick Start Guide — Calibre Android",
            authors = listOf("Kovid Goyal", "Calibre Android"),
            publisher = "calibre-ebook.com",
            language = "eng",
            description = "Welcome to Calibre Android! This guide explains how to manage your e-book library, read formats, convert books, edit EPUBs, run the OPDS Content Server, fetch news recipes, and manage plugins on Android.",
            tags = listOf("Guide", "Calibre", "Quick Start"),
            coverBytes = coverBytes,
            coverMime = "image/png"
        )
        val chapters = listOf(
            EpubBuilder.Chapter(
                "1. Welcome to Calibre Android",
                """
                <h1>Welcome to Calibre Android</h1>
                <p>Calibre Android brings the complete suite of <strong>Calibre</strong> e-book management components to your Android device, using the exact same SQLite <code>metadata.db</code> schema (v28) and <code>metadata.opf</code> sidecar files as desktop Calibre.</p>
                <blockquote>“The one stop solution for all your e-book needs.”</blockquote>
                <h2>Supported Formats</h2>
                <ul>
                  <li><strong>Read:</strong> EPUB, MOBI, AZW, AZW3, FB2, CBZ, PDF, HTML, Markdown, TXT</li>
                  <li><strong>Convert:</strong> EPUB, HTML, TXT, Markdown, FB2, PDF, and CBZ</li>
                  <li><strong>Edit:</strong> Full EPUB package browser, HTML/CSS/XML editor, validator, and live preview</li>
                </ul>
                """.trimIndent()
            ),
            EpubBuilder.Chapter(
                "2. Library, Search & Metadata",
                """
                <h1>Library, Search &amp; Metadata</h1>
                <p>Tap <strong>+</strong> on the Library screen to import e-books from your device storage. Use Calibre search syntax directly in the search bar:</p>
                <ul>
                  <li><code>author:goyal</code> — Filter by author</li>
                  <li><code>tag:guide</code> — Filter by tag</li>
                  <li><code>format:epub</code> — Filter by file format</li>
                  <li><code>rating:&gt;=4</code> — Filter by star rating</li>
                  <li><code>-tag:read</code> — Exclude books matching a tag</li>
                </ul>
                <p>Open any book to edit all metadata fields, fetch metadata &amp; covers from <strong>OpenLibrary</strong> or <strong>Google Books</strong>, or export/share the book.</p>
                """.trimIndent()
            ),
            EpubBuilder.Chapter(
                "3. Content Server, News & Plugins",
                """
                <h1>Content Server, OPDS, News &amp; Plugins</h1>
                <h2>Built-in Content Server</h2>
                <p>Start the built-in <strong>Calibre Content Server</strong> (port 8080 by default) from the Server tab to browse and download books from any web browser or OPDS reader (KOReader, Moon+ Reader, etc.) on your Wi-Fi network.</p>
                <h2>Fetch News</h2>
                <p>Choose from built-in RSS/Atom news recipes or add your own custom feeds to compile articles into clean EPUB periodicals straight into your library.</p>
                <h2>Plugin System</h2>
                <p>Enable, configure, and run built-in Android plugins across Metadata Sources, Converters, Tools, Stores, and News Recipes. You can also import desktop Calibre <code>.zip</code> plugin packages to inspect their manifest and Android compatibility.</p>
                """.trimIndent()
            )
        )
        EpubBuilder.build(options, chapters, tempEpub)

        val fmtName = "Quick Start Guide - Calibre Android"
        val book = Book(
            title = options.title,
            authors = options.authors,
            publisher = options.publisher,
            language = "eng",
            rating = 10,
            comments = options.description,
            tags = options.tags,
            series = "Calibre Guides",
            seriesIndex = 1.0,
            hasCover = coverBytes != null,
            formats = listOf(BookFormat("EPUB", tempEpub.length(), fmtName))
        )
        val id = dbHelper.insertBook(book)
        val stored = dbHelper.getBookById(id) ?: book.copy(id = id)
        val dir = getBookDir(stored)
        tempEpub.copyTo(File(dir, "$fmtName.epub"), overwrite = true)
        if (coverBytes != null) File(dir, "cover.jpg").writeBytes(coverBytes)
        OpfMetadataParser.write(stored, File(dir, "metadata.opf"))
        tempEpub.delete()
    }
}
