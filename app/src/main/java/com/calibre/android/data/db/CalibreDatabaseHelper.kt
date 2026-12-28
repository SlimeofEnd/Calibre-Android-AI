package com.calibre.android.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.calibre.android.data.model.Book
import com.calibre.android.data.model.BookBookmark
import com.calibre.android.data.model.BookFormat
import com.calibre.android.data.model.CustomColumnDef
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Directly manages Calibre's `metadata.db` file inside any library directory so libraries can be
 * copied freely between desktop Calibre and Calibre Android.
 */
class CalibreDatabaseHelper(
    val libraryDir: File
) {
    private val dbFile = File(libraryDir, CalibreSchema.DB_NAME)
    private val gson = Gson()
    private var database: SQLiteDatabase? = null

    init {
        libraryDir.mkdirs()
    }

    @Synchronized
    fun getDatabase(): SQLiteDatabase {
        val existing = database
        if (existing != null && existing.isOpen) return existing
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        ensureSchema(db)
        database = db
        return db
    }

    @Synchronized
    fun close() {
        database?.let { if (it.isOpen) it.close() }
        database = null
    }

    private fun ensureSchema(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            CalibreSchema.TABLE_STATEMENTS.forEach { db.execSQL(it) }
            CalibreSchema.INDEX_STATEMENTS.forEach { db.execSQL(it) }
            // Ensure library_id exists
            db.rawQuery("SELECT uuid FROM library_id LIMIT 1", null).use { c ->
                if (!c.moveToFirst()) {
                    val cv = ContentValues().apply { put("uuid", UUID.randomUUID().toString()) }
                    db.insert("library_id", null, cv)
                }
            }
            db.execSQL("PRAGMA application_id = ${CalibreSchema.APPLICATION_ID}")
            if (db.version < CalibreSchema.SCHEMA_VERSION) {
                db.version = CalibreSchema.SCHEMA_VERSION
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getLibraryUuid(): String {
        val db = getDatabase()
        db.rawQuery("SELECT uuid FROM library_id LIMIT 1", null).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return ""
    }

    fun getAllBooks(): List<Book> {
        val db = getDatabase()
        val books = mutableListOf<Book>()
        val sql = """
            SELECT id, title, sort, timestamp, pubdate, series_index, author_sort, path, uuid, has_cover, last_modified
            FROM books ORDER BY sort COLLATE NOCASE ASC, id ASC
        """.trimIndent()
        db.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val authors = queryAuthors(db, id)
                val tags = queryTags(db, id)
                val series = querySeries(db, id)
                val publisher = queryPublisher(db, id)
                val rating = queryRating(db, id)
                val language = queryLanguage(db, id)
                val comments = queryComments(db, id)
                val identifiers = queryIdentifiers(db, id)
                val formats = queryFormats(db, id)
                val progress = queryReadingProgress(db, id)
                val customValues = queryCustomValues(db, id)
                books.add(
                    Book(
                        id = id,
                        title = c.getString(1) ?: "Unknown",
                        sort = c.getString(2) ?: "",
                        timestamp = c.getString(3) ?: "",
                        pubDate = c.getString(4) ?: "",
                        seriesIndex = c.getDouble(5),
                        authorSort = c.getString(6) ?: "",
                        path = c.getString(7) ?: "",
                        uuid = c.getString(8) ?: "",
                        hasCover = c.getInt(9) != 0,
                        lastModified = c.getString(10) ?: "",
                        authors = authors,
                        tags = tags,
                        series = series,
                        publisher = publisher,
                        rating = rating,
                        language = language,
                        comments = comments,
                        identifiers = identifiers,
                        formats = formats,
                        readingProgress = progress,
                        customValues = customValues
                    )
                )
            }
        }
        return books
    }

    fun getBookById(id: Long): Book? = getAllBooks().firstOrNull { it.id == id }

    fun insertBook(book: Book): Long {
        val db = getDatabase()
        val now = isoNow()
        val uuid = book.uuid.ifBlank { UUID.randomUUID().toString() }
        val sort = book.sort.ifBlank { CalibreSchema.titleSort(book.title) }
        val authorSort = book.authorSort.ifBlank {
            book.authors.joinToString(" & ") { CalibreSchema.authorSort(it) }
        }

        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("title", book.title.ifBlank { "Unknown" })
                put("sort", sort)
                put("timestamp", book.timestamp.ifBlank { now })
                put("pubdate", book.pubDate.ifBlank { now })
                put("series_index", book.seriesIndex)
                put("author_sort", authorSort)
                put("path", book.path)
                put("uuid", uuid)
                put("has_cover", if (book.hasCover) 1 else 0)
                put("last_modified", now)
            }
            val bookId = db.insertOrThrow("books", null, cv)

            // Update path to canonical Calibre structure: Author/Title (id)
            val canonicalPath = book.path.ifBlank {
                "${CalibreSchema.sanitizePathSegment(book.primaryAuthor)}/${CalibreSchema.sanitizePathSegment(book.title)} ($bookId)"
            }
            val pathCv = ContentValues().apply { put("path", canonicalPath) }
            db.update("books", pathCv, "id=?", arrayOf(bookId.toString()))

            // Ensure books_pages_link row
            val pagesCv = ContentValues().apply { put("book", bookId) }
            db.insertWithOnConflict("books_pages_link", null, pagesCv, SQLiteDatabase.CONFLICT_IGNORE)

            writeBookRelations(db, bookId, book)
            db.setTransactionSuccessful()
            return bookId
        } finally {
            db.endTransaction()
        }
    }

    fun updateBook(book: Book) {
        val db = getDatabase()
        val now = isoNow()
        val sort = CalibreSchema.titleSort(book.title)
        val authorSort = book.authors.joinToString(" & ") { CalibreSchema.authorSort(it) }

        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("title", book.title.ifBlank { "Unknown" })
                put("sort", sort)
                put("pubdate", book.pubDate.ifBlank { now })
                put("series_index", book.seriesIndex)
                put("author_sort", authorSort)
                put("has_cover", if (book.hasCover) 1 else 0)
                put("last_modified", now)
                if (book.path.isNotBlank()) put("path", book.path)
            }
            db.update("books", cv, "id=?", arrayOf(book.id.toString()))

            // Clear & rewrite relations
            listOf(
                "books_authors_link", "books_tags_link", "books_series_link",
                "books_publishers_link", "books_ratings_link", "books_languages_link",
                "comments", "identifiers", "data"
            ).forEach { table ->
                db.delete(table, "book=?", arrayOf(book.id.toString()))
            }

            writeBookRelations(db, book.id, book)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun addOrUpdateFormat(bookId: Long, format: BookFormat) {
        val db = getDatabase()
        val cv = ContentValues().apply {
            put("book", bookId)
            put("format", format.format.uppercase(Locale.ROOT))
            put("uncompressed_size", format.uncompressedSize)
            put("name", format.fileName)
        }
        db.insertWithOnConflict("data", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        val modCv = ContentValues().apply { put("last_modified", isoNow()) }
        db.update("books", modCv, "id=?", arrayOf(bookId.toString()))
    }

    fun deleteFormat(bookId: Long, format: String) {
        getDatabase().delete("data", "book=? AND format=?", arrayOf(bookId.toString(), format.uppercase(Locale.ROOT)))
    }

    fun deleteBook(bookId: Long) {
        val db = getDatabase()
        db.beginTransaction()
        try {
            listOf(
                "books_authors_link", "books_tags_link", "books_series_link",
                "books_publishers_link", "books_ratings_link", "books_languages_link",
                "books_plugin_data", "books_pages_link", "book_storage",
                "comments", "identifiers", "data", "last_read_positions",
                "annotations", "metadata_dirtied", "annotations_dirtied"
            ).forEach { table ->
                db.delete(table, "book=?", arrayOf(bookId.toString()))
            }
            db.delete("books", "id=?", arrayOf(bookId.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun setLastReadPosition(bookId: Long, format: String, cfi: String, posFrac: Float) {
        val db = getDatabase()
        val cv = ContentValues().apply {
            put("book", bookId)
            put("format", format.uppercase(Locale.ROOT))
            put("user", "local")
            put("device", "CalibreAndroid")
            put("cfi", cfi)
            put("epoch", System.currentTimeMillis() / 1000.0)
            put("pos_frac", posFrac.coerceIn(0f, 1f).toDouble())
        }
        db.insertWithOnConflict("last_read_positions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getLastReadPosition(bookId: Long, format: String? = null): Pair<String, Float>? {
        val db = getDatabase()
        val cursor = if (format != null) {
            db.rawQuery(
                "SELECT cfi, pos_frac FROM last_read_positions WHERE book=? AND format=? ORDER BY epoch DESC LIMIT 1",
                arrayOf(bookId.toString(), format.uppercase(Locale.ROOT))
            )
        } else {
            db.rawQuery(
                "SELECT cfi, pos_frac FROM last_read_positions WHERE book=? ORDER BY epoch DESC LIMIT 1",
                arrayOf(bookId.toString())
            )
        }
        cursor.use { c ->
            if (c.moveToFirst()) return Pair(c.getString(0) ?: "", c.getFloat(1))
        }
        return null
    }

    fun saveBookmark(bm: BookBookmark) {
        val db = getDatabase()
        val payload = gson.toJson(
            mapOf(
                "chapterTitle" to bm.chapterTitle,
                "chapterIndex" to bm.chapterIndex,
                "positionFrac" to bm.positionFrac,
                "selectedText" to bm.selectedText,
                "notes" to bm.notes,
                "color" to bm.color
            )
        )
        val cv = ContentValues().apply {
            put("book", bm.bookId)
            put("format", bm.format.uppercase(Locale.ROOT))
            put("user_type", "local")
            put("user", "viewer")
            put("timestamp", bm.timestamp)
            put("annot_id", bm.annotId)
            put("annot_type", bm.annotType)
            put("annot_data", payload)
            put("searchable_text", "${bm.chapterTitle} ${bm.selectedText} ${bm.notes}".trim())
        }
        db.insertWithOnConflict("annotations", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getBookmarks(bookId: Long): List<BookBookmark> {
        val db = getDatabase()
        val out = mutableListOf<BookBookmark>()
        val type = object : TypeToken<Map<String, Any>>() {}.type
        db.rawQuery(
            "SELECT id, book, format, annot_id, annot_type, annot_data, timestamp FROM annotations WHERE book=? ORDER BY timestamp DESC",
            arrayOf(bookId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val map: Map<String, Any> = try {
                    gson.fromJson(c.getString(5), type) ?: emptyMap()
                } catch (_: Exception) {
                    emptyMap()
                }
                out.add(
                    BookBookmark(
                        id = c.getLong(0),
                        bookId = c.getLong(1),
                        format = c.getString(2),
                        annotId = c.getString(3),
                        annotType = c.getString(4),
                        chapterTitle = map["chapterTitle"]?.toString() ?: "Bookmark",
                        chapterIndex = (map["chapterIndex"] as? Number)?.toInt() ?: 0,
                        positionFrac = (map["positionFrac"] as? Number)?.toFloat() ?: 0f,
                        selectedText = map["selectedText"]?.toString() ?: "",
                        notes = map["notes"]?.toString() ?: "",
                        color = map["color"]?.toString() ?: "#F6D365",
                        timestamp = c.getDouble(6)
                    )
                )
            }
        }
        return out
    }

    fun deleteBookmark(id: Long) {
        getDatabase().delete("annotations", "id=?", arrayOf(id.toString()))
    }

    fun setPreference(key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("val", value)
        }
        getDatabase().insertWithOnConflict("preferences", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getPreference(key: String, default: String = ""): String {
        getDatabase().rawQuery("SELECT val FROM preferences WHERE key=? LIMIT 1", arrayOf(key)).use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: default
        }
        return default
    }

    fun saveFeedRecord(title: String, scriptJson: String) {
        val cv = ContentValues().apply {
            put("title", title)
            put("script", scriptJson)
        }
        getDatabase().insertWithOnConflict("feeds", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getFeeds(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        getDatabase().rawQuery("SELECT title, script FROM feeds ORDER BY title COLLATE NOCASE", null).use { c ->
            while (c.moveToNext()) list.add(Pair(c.getString(0), c.getString(1)))
        }
        return list
    }

    fun deleteFeed(title: String) {
        getDatabase().delete("feeds", "title=?", arrayOf(title))
    }

    fun getCustomColumns(): List<CustomColumnDef> {
        val list = mutableListOf<CustomColumnDef>()
        getDatabase().rawQuery(
            "SELECT id, label, name, datatype, is_multiple FROM custom_columns WHERE mark_for_delete=0 ORDER BY name",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CustomColumnDef(
                        id = c.getLong(0),
                        label = c.getString(1),
                        name = c.getString(2),
                        datatype = c.getString(3),
                        isMultiple = c.getInt(4) != 0
                    )
                )
            }
        }
        return list
    }

    fun addCustomColumn(label: String, name: String, datatype: String, isMultiple: Boolean): Long {
        val cleanLabel = label.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_]"), "_").trim('_')
        val cv = ContentValues().apply {
            put("label", cleanLabel)
            put("name", name)
            put("datatype", datatype)
            put("is_multiple", if (isMultiple) 1 else 0)
            put("normalized", 0)
            put("editable", 1)
            put("mark_for_delete", 0)
            put("display", "{}")
        }
        return getDatabase().insertWithOnConflict("custom_columns", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun setCustomValue(bookId: Long, label: String, value: String) {
        val cv = ContentValues().apply {
            put("book", bookId)
            put("name", "custom:$label")
            put("val", value)
        }
        getDatabase().insertWithOnConflict("books_plugin_data", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun writeBookRelations(db: SQLiteDatabase, bookId: Long, book: Book) {
        // Authors
        val authorsList = book.authors.filter { it.isNotBlank() }.ifEmpty { listOf("Unknown") }
        authorsList.forEach { name ->
            val aid = getOrCreateNamed(db, "authors", name, CalibreSchema.authorSort(name))
            val cv = ContentValues().apply {
                put("book", bookId)
                put("author", aid)
            }
            db.insertWithOnConflict("books_authors_link", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }

        // Tags
        book.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { tag ->
            val tid = getOrCreateSimple(db, "tags", "name", tag)
            val cv = ContentValues().apply {
                put("book", bookId)
                put("tag", tid)
            }
            db.insertWithOnConflict("books_tags_link", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }

        // Series
        book.series?.trim()?.takeIf { it.isNotEmpty() }?.let { ser ->
            val sid = getOrCreateNamed(db, "series", ser, CalibreSchema.titleSort(ser))
            val cv = ContentValues().apply {
                put("book", bookId)
                put("series", sid)
            }
            db.insertWithOnConflict("books_series_link", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

        // Publisher
        book.publisher?.trim()?.takeIf { it.isNotEmpty() }?.let { pub ->
            val pid = getOrCreateNamed(db, "publishers", pub, pub)
            val cv = ContentValues().apply {
                put("book", bookId)
                put("publisher", pid)
            }
            db.insertWithOnConflict("books_publishers_link", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

        // Rating (0..10)
        if (book.rating > 0) {
            val rVal = book.rating.coerceIn(0, 10)
            val rid = getOrCreateRating(db, rVal)
            val cv = ContentValues().apply {
                put("book", bookId)
                put("rating", rid)
            }
            db.insertWithOnConflict("books_ratings_link", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

        // Language
        if (book.language.isNotBlank()) {
            val lid = getOrCreateSimple(db, "languages", "lang_code", book.language.lowercase(Locale.ROOT))
            val cv = ContentValues().apply {
                put("book", bookId)
                put("lang_code", lid)
                put("item_order", 0)
            }
            db.insertWithOnConflict("books_languages_link", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

        // Comments
        if (book.comments.isNotBlank()) {
            val cv = ContentValues().apply {
                put("book", bookId)
                put("text", book.comments)
            }
            db.insertWithOnConflict("comments", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

        // Identifiers
        book.identifiers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                val cv = ContentValues().apply {
                    put("book", bookId)
                    put("type", k.lowercase(Locale.ROOT))
                    put("val", v.trim())
                }
                db.insertWithOnConflict("identifiers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }

        // Formats
        book.formats.forEach { fmt ->
            val cv = ContentValues().apply {
                put("book", bookId)
                put("format", fmt.format.uppercase(Locale.ROOT))
                put("uncompressed_size", fmt.uncompressedSize)
                put("name", fmt.fileName)
            }
            db.insertWithOnConflict("data", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }

        // Custom values
        book.customValues.forEach { (k, v) ->
            val cv = ContentValues().apply {
                put("book", bookId)
                put("name", "custom:$k")
                put("val", v)
            }
            db.insertWithOnConflict("books_plugin_data", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun getOrCreateNamed(db: SQLiteDatabase, table: String, name: String, sort: String): Long {
        db.rawQuery("SELECT id FROM $table WHERE name=? COLLATE NOCASE LIMIT 1", arrayOf(name)).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        val cv = ContentValues().apply {
            put("name", name)
            put("sort", sort)
            put("link", "")
        }
        return db.insertOrThrow(table, null, cv)
    }

    private fun getOrCreateSimple(db: SQLiteDatabase, table: String, col: String, value: String): Long {
        db.rawQuery("SELECT id FROM $table WHERE $col=? COLLATE NOCASE LIMIT 1", arrayOf(value)).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        val cv = ContentValues().apply {
            put(col, value)
            put("link", "")
        }
        return db.insertOrThrow(table, null, cv)
    }

    private fun getOrCreateRating(db: SQLiteDatabase, rating: Int): Long {
        db.rawQuery("SELECT id FROM ratings WHERE rating=? LIMIT 1", arrayOf(rating.toString())).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        val cv = ContentValues().apply {
            put("rating", rating)
            put("link", "")
        }
        return db.insertOrThrow("ratings", null, cv)
    }

    private fun queryAuthors(db: SQLiteDatabase, bookId: Long): List<String> {
        val list = mutableListOf<String>()
        db.rawQuery(
            "SELECT a.name FROM authors a JOIN books_authors_link l ON a.id=l.author WHERE l.book=? ORDER BY l.id ASC",
            arrayOf(bookId.toString())
        ).use { c -> while (c.moveToNext()) list.add(c.getString(0)) }
        return list.ifEmpty { listOf("Unknown") }
    }

    private fun queryTags(db: SQLiteDatabase, bookId: Long): List<String> {
        val list = mutableListOf<String>()
        db.rawQuery(
            "SELECT t.name FROM tags t JOIN books_tags_link l ON t.id=l.tag WHERE l.book=? ORDER BY t.name COLLATE NOCASE",
            arrayOf(bookId.toString())
        ).use { c -> while (c.moveToNext()) list.add(c.getString(0)) }
        return list
    }

    private fun querySeries(db: SQLiteDatabase, bookId: Long): String? {
        db.rawQuery(
            "SELECT s.name FROM series s JOIN books_series_link l ON s.id=l.series WHERE l.book=? LIMIT 1",
            arrayOf(bookId.toString())
        ).use { c -> if (c.moveToFirst()) return c.getString(0) }
        return null
    }

    private fun queryPublisher(db: SQLiteDatabase, bookId: Long): String? {
        db.rawQuery(
            "SELECT p.name FROM publishers p JOIN books_publishers_link l ON p.id=l.publisher WHERE l.book=? LIMIT 1",
            arrayOf(bookId.toString())
        ).use { c -> if (c.moveToFirst()) return c.getString(0) }
        return null
    }

    private fun queryRating(db: SQLiteDatabase, bookId: Long): Int {
        db.rawQuery(
            "SELECT r.rating FROM ratings r JOIN books_ratings_link l ON r.id=l.rating WHERE l.book=? LIMIT 1",
            arrayOf(bookId.toString())
        ).use { c -> if (c.moveToFirst()) return c.getInt(0) }
        return 0
    }

    private fun queryLanguage(db: SQLiteDatabase, bookId: Long): String {
        db.rawQuery(
            "SELECT lg.lang_code FROM languages lg JOIN books_languages_link l ON lg.id=l.lang_code WHERE l.book=? ORDER BY l.item_order LIMIT 1",
            arrayOf(bookId.toString())
        ).use { c -> if (c.moveToFirst()) return c.getString(0) }
        return "eng"
    }

    private fun queryComments(db: SQLiteDatabase, bookId: Long): String {
        db.rawQuery("SELECT text FROM comments WHERE book=? LIMIT 1", arrayOf(bookId.toString())).use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: ""
        }
        return ""
    }

    private fun queryIdentifiers(db: SQLiteDatabase, bookId: Long): Map<String, String> {
        val map = linkedMapOf<String, String>()
        db.rawQuery("SELECT type, val FROM identifiers WHERE book=?", arrayOf(bookId.toString())).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getString(1)
        }
        return map
    }

    private fun queryFormats(db: SQLiteDatabase, bookId: Long): List<BookFormat> {
        val list = mutableListOf<BookFormat>()
        db.rawQuery("SELECT format, uncompressed_size, name FROM data WHERE book=? ORDER BY format", arrayOf(bookId.toString())).use { c ->
            while (c.moveToNext()) list.add(BookFormat(c.getString(0), c.getLong(1), c.getString(2)))
        }
        return list
    }

    private fun queryReadingProgress(db: SQLiteDatabase, bookId: Long): Float {
        db.rawQuery("SELECT MAX(pos_frac) FROM last_read_positions WHERE book=?", arrayOf(bookId.toString())).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getFloat(0)
        }
        return 0f
    }

    private fun queryCustomValues(db: SQLiteDatabase, bookId: Long): Map<String, String> {
        val map = linkedMapOf<String, String>()
        db.rawQuery(
            "SELECT name, val FROM books_plugin_data WHERE book=? AND name LIKE 'custom:%'",
            arrayOf(bookId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0).removePrefix("custom:")
                map[key] = c.getString(1)
            }
        }
        return map
    }

    private fun isoNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }
}
