package com.calibre.android.data.db

/**
 * SQLite schema compatible with desktop Calibre's `metadata.db` (user_version = 28,
 * application_id = 0x63616c69 "cali").
 *
 * Triggers that invoke Python UDFs (`title_sort`, `uuid4`) are intentionally omitted on Android;
 * sorting keys and UUIDs are maintained directly by [LibraryRepository].
 */
object CalibreSchema {
    const val DB_NAME = "metadata.db"
    const val SCHEMA_VERSION = 28
    const val APPLICATION_ID = 0x63616c69

    val TABLE_STATEMENTS: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS authors (
            id INTEGER PRIMARY KEY,
            name TEXT NOT NULL COLLATE NOCASE,
            sort TEXT COLLATE NOCASE,
            link TEXT NOT NULL DEFAULT '',
            UNIQUE(name)
        )""",
        """CREATE TABLE IF NOT EXISTS books (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL DEFAULT 'Unknown' COLLATE NOCASE,
            sort TEXT COLLATE NOCASE,
            timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            pubdate TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            series_index REAL NOT NULL DEFAULT 1.0,
            author_sort TEXT COLLATE NOCASE,
            path TEXT NOT NULL DEFAULT '',
            uuid TEXT,
            has_cover BOOL DEFAULT 0,
            last_modified TIMESTAMP NOT NULL DEFAULT '2000-01-01 00:00:00+00:00'
        )""",
        """CREATE TABLE IF NOT EXISTS books_authors_link (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            author INTEGER NOT NULL,
            UNIQUE(book, author)
        )""",
        """CREATE TABLE IF NOT EXISTS books_languages_link (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            lang_code INTEGER NOT NULL,
            item_order INTEGER NOT NULL DEFAULT 0,
            UNIQUE(book, lang_code)
        )""",
        """CREATE TABLE IF NOT EXISTS books_plugin_data (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            name TEXT NOT NULL,
            val TEXT NOT NULL,
            UNIQUE(book, name)
        )""",
        """CREATE TABLE IF NOT EXISTS books_publishers_link (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            publisher INTEGER NOT NULL,
            UNIQUE(book)
        )""",
        """CREATE TABLE IF NOT EXISTS books_ratings_link (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            rating INTEGER NOT NULL,
            UNIQUE(book, rating)
        )""",
        """CREATE TABLE IF NOT EXISTS books_series_link (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            series INTEGER NOT NULL,
            UNIQUE(book)
        )""",
        """CREATE TABLE IF NOT EXISTS books_pages_link (
            book INTEGER PRIMARY KEY,
            pages INTEGER DEFAULT 0 NOT NULL,
            algorithm INTEGER DEFAULT 0 NOT NULL,
            format TEXT DEFAULT '' NOT NULL COLLATE NOCASE,
            format_size INTEGER DEFAULT 0 NOT NULL,
            timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            needs_scan INTEGER NOT NULL DEFAULT 0 CHECK(needs_scan IN (0, 1))
        )""",
        """CREATE TABLE IF NOT EXISTS books_tags_link (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            tag INTEGER NOT NULL,
            UNIQUE(book, tag)
        )""",
        """CREATE TABLE IF NOT EXISTS book_storage (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            format TEXT NOT NULL COLLATE NOCASE,
            user_type TEXT NOT NULL,
            user TEXT NOT NULL,
            timestamp REAL NOT NULL,
            data TEXT NOT NULL DEFAULT '{}',
            UNIQUE(book, format, user_type, user)
        )""",
        """CREATE TABLE IF NOT EXISTS comments (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            text TEXT NOT NULL COLLATE NOCASE,
            UNIQUE(book)
        )""",
        """CREATE TABLE IF NOT EXISTS conversion_options (
            id INTEGER PRIMARY KEY,
            format TEXT NOT NULL COLLATE NOCASE,
            book INTEGER,
            data BLOB NOT NULL,
            UNIQUE(format, book)
        )""",
        """CREATE TABLE IF NOT EXISTS custom_columns (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            label TEXT NOT NULL,
            name TEXT NOT NULL,
            datatype TEXT NOT NULL,
            mark_for_delete BOOL DEFAULT 0 NOT NULL,
            editable BOOL DEFAULT 1 NOT NULL,
            display TEXT DEFAULT '{}' NOT NULL,
            is_multiple BOOL DEFAULT 0 NOT NULL,
            normalized BOOL NOT NULL,
            UNIQUE(label)
        )""",
        """CREATE TABLE IF NOT EXISTS data (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            format TEXT NOT NULL COLLATE NOCASE,
            uncompressed_size INTEGER NOT NULL,
            name TEXT NOT NULL,
            UNIQUE(book, format)
        )""",
        """CREATE TABLE IF NOT EXISTS feeds (
            id INTEGER PRIMARY KEY,
            title TEXT NOT NULL,
            script TEXT NOT NULL,
            UNIQUE(title)
        )""",
        """CREATE TABLE IF NOT EXISTS identifiers (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            type TEXT NOT NULL DEFAULT 'isbn' COLLATE NOCASE,
            val TEXT NOT NULL COLLATE NOCASE,
            UNIQUE(book, type)
        )""",
        """CREATE TABLE IF NOT EXISTS languages (
            id INTEGER PRIMARY KEY,
            lang_code TEXT NOT NULL COLLATE NOCASE,
            link TEXT NOT NULL DEFAULT '',
            UNIQUE(lang_code)
        )""",
        """CREATE TABLE IF NOT EXISTS library_id (
            id INTEGER PRIMARY KEY,
            uuid TEXT NOT NULL,
            UNIQUE(uuid)
        )""",
        """CREATE TABLE IF NOT EXISTS metadata_dirtied (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            UNIQUE(book)
        )""",
        """CREATE TABLE IF NOT EXISTS annotations_dirtied (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            UNIQUE(book)
        )""",
        """CREATE TABLE IF NOT EXISTS preferences (
            id INTEGER PRIMARY KEY,
            key TEXT NOT NULL,
            val TEXT NOT NULL,
            UNIQUE(key)
        )""",
        """CREATE TABLE IF NOT EXISTS publishers (
            id INTEGER PRIMARY KEY,
            name TEXT NOT NULL COLLATE NOCASE,
            sort TEXT COLLATE NOCASE,
            link TEXT NOT NULL DEFAULT '',
            UNIQUE(name)
        )""",
        """CREATE TABLE IF NOT EXISTS ratings (
            id INTEGER PRIMARY KEY,
            rating INTEGER CHECK(rating > -1 AND rating < 11),
            link TEXT NOT NULL DEFAULT '',
            UNIQUE(rating)
        )""",
        """CREATE TABLE IF NOT EXISTS series (
            id INTEGER PRIMARY KEY,
            name TEXT NOT NULL COLLATE NOCASE,
            sort TEXT COLLATE NOCASE,
            link TEXT NOT NULL DEFAULT '',
            UNIQUE(name)
        )""",
        """CREATE TABLE IF NOT EXISTS tags (
            id INTEGER PRIMARY KEY,
            name TEXT NOT NULL COLLATE NOCASE,
            link TEXT NOT NULL DEFAULT '',
            UNIQUE(name)
        )""",
        """CREATE TABLE IF NOT EXISTS last_read_positions (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            format TEXT NOT NULL COLLATE NOCASE,
            user TEXT NOT NULL,
            device TEXT NOT NULL,
            cfi TEXT NOT NULL,
            epoch REAL NOT NULL,
            pos_frac REAL NOT NULL DEFAULT 0,
            UNIQUE(user, device, book, format)
        )""",
        """CREATE TABLE IF NOT EXISTS annotations (
            id INTEGER PRIMARY KEY,
            book INTEGER NOT NULL,
            format TEXT NOT NULL COLLATE NOCASE,
            user_type TEXT NOT NULL,
            user TEXT NOT NULL,
            timestamp REAL NOT NULL,
            annot_id TEXT NOT NULL,
            annot_type TEXT NOT NULL,
            annot_data TEXT NOT NULL,
            searchable_text TEXT NOT NULL DEFAULT '',
            UNIQUE(book, user_type, user, format, annot_type, annot_id)
        )"""
    )

    val INDEX_STATEMENTS: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS authors_idx ON books (author_sort COLLATE NOCASE)",
        "CREATE INDEX IF NOT EXISTS books_authors_link_aidx ON books_authors_link (author)",
        "CREATE INDEX IF NOT EXISTS books_authors_link_bidx ON books_authors_link (book)",
        "CREATE INDEX IF NOT EXISTS books_idx ON books (sort COLLATE NOCASE)",
        "CREATE INDEX IF NOT EXISTS books_languages_link_aidx ON books_languages_link (lang_code)",
        "CREATE INDEX IF NOT EXISTS books_languages_link_bidx ON books_languages_link (book)",
        "CREATE INDEX IF NOT EXISTS books_publishers_link_aidx ON books_publishers_link (publisher)",
        "CREATE INDEX IF NOT EXISTS books_publishers_link_bidx ON books_publishers_link (book)",
        "CREATE INDEX IF NOT EXISTS books_ratings_link_aidx ON books_ratings_link (rating)",
        "CREATE INDEX IF NOT EXISTS books_ratings_link_bidx ON books_ratings_link (book)",
        "CREATE INDEX IF NOT EXISTS books_series_link_aidx ON books_series_link (series)",
        "CREATE INDEX IF NOT EXISTS books_series_link_bidx ON books_series_link (book)",
        "CREATE INDEX IF NOT EXISTS books_tags_link_aidx ON books_tags_link (tag)",
        "CREATE INDEX IF NOT EXISTS books_tags_link_bidx ON books_tags_link (book)",
        "CREATE INDEX IF NOT EXISTS comments_idx ON comments (book)",
        "CREATE INDEX IF NOT EXISTS data_idx ON data (book)",
        "CREATE INDEX IF NOT EXISTS formats_idx ON data (format)",
        "CREATE INDEX IF NOT EXISTS lrp_idx ON last_read_positions (book)",
        "CREATE INDEX IF NOT EXISTS annot_idx ON annotations (book)",
        "CREATE INDEX IF NOT EXISTS languages_idx ON languages (lang_code COLLATE NOCASE)",
        "CREATE INDEX IF NOT EXISTS publishers_idx ON publishers (name COLLATE NOCASE)",
        "CREATE INDEX IF NOT EXISTS series_idx ON series (name COLLATE NOCASE)",
        "CREATE INDEX IF NOT EXISTS tags_idx ON tags (name COLLATE NOCASE)"
    )

    fun titleSort(title: String): String {
        val trimmed = title.trim()
        val prefixes = listOf("The ", "An ", "A ")
        for (p in prefixes) {
            if (trimmed.startsWith(p, ignoreCase = true) && trimmed.length > p.length) {
                return "${trimmed.substring(p.length)}, ${trimmed.substring(0, p.length - 1)}"
            }
        }
        return trimmed
    }

    fun authorSort(author: String): String {
        val parts = author.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.size <= 1) return author.trim()
        val last = parts.last()
        val first = parts.dropLast(1).joinToString(" ")
        return "$last, $first"
    }

    fun sanitizePathSegment(input: String, maxLen: Int = 42): String {
        val cleaned = input.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.')
            .ifEmpty { "Unknown" }
        return if (cleaned.length > maxLen) cleaned.substring(0, maxLen).trimEnd(' ', '.') else cleaned
    }
}
