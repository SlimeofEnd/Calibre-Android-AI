package com.calibre.android.data.model

data class BookFormat(
    val format: String,
    val uncompressedSize: Long,
    val fileName: String
)

data class Book(
    val id: Long = 0,
    val title: String = "Unknown",
    val sort: String = "",
    val authors: List<String> = listOf("Unknown"),
    val authorSort: String = "",
    val series: String? = null,
    val seriesIndex: Double = 1.0,
    val tags: List<String> = emptyList(),
    val publisher: String? = null,
    val pubDate: String = "",
    val timestamp: String = "",
    val lastModified: String = "",
    val language: String = "eng",
    val rating: Int = 0, // Calibre scale: 0..10 (2 per star)
    val comments: String = "",
    val identifiers: Map<String, String> = emptyMap(),
    val formats: List<BookFormat> = emptyList(),
    val path: String = "",
    val uuid: String = "",
    val hasCover: Boolean = false,
    val readingProgress: Float = 0f,
    val customValues: Map<String, String> = emptyMap()
) {
    val primaryAuthor: String
        get() = authors.firstOrNull() ?: "Unknown"

    val authorsDisplay: String
        get() = if (authors.isEmpty()) "Unknown" else authors.joinToString(", ")

    val starRating: Int
        get() = (rating / 2).coerceIn(0, 5)

    val isbn: String?
        get() = identifiers["isbn"] ?: identifiers["ISBN"]
}

data class BookBookmark(
    val id: Long = 0,
    val bookId: Long,
    val format: String,
    val annotId: String,
    val annotType: String, // "bookmark" or "highlight"
    val chapterTitle: String,
    val chapterIndex: Int,
    val positionFrac: Float,
    val selectedText: String = "",
    val notes: String = "",
    val color: String = "#F6D365",
    val timestamp: Double = System.currentTimeMillis() / 1000.0
)

data class CustomColumnDef(
    val id: Long = 0,
    val label: String,
    val name: String,
    val datatype: String = "text", // text, bool, int, float, rating, enumeration, comments, datetime
    val isMultiple: Boolean = false
)

data class NewsFeedRecord(
    val id: Long = 0,
    val title: String,
    val url: String,
    val category: String = "News",
    val description: String = "",
    val maxArticles: Int = 15,
    val enabled: Boolean = true,
    val isBuiltin: Boolean = false,
    val lastFetched: Long = 0L
)

data class VirtualLibrary(
    val name: String,
    val searchQuery: String
)

data class SavedSearch(
    val name: String,
    val query: String
)

enum class BookSortField(val label: String) {
    TITLE("Title"),
    AUTHOR("Author"),
    DATE_ADDED("Date Added"),
    PUB_DATE("Published"),
    RATING("Rating"),
    SERIES("Series"),
    SIZE("Size")
}

data class LibraryStats(
    val totalBooks: Int = 0,
    val totalAuthors: Int = 0,
    val totalTags: Int = 0,
    val totalSeries: Int = 0,
    val formatCounts: Map<String, Int> = emptyMap(),
    val totalSizeBytes: Long = 0L
)
