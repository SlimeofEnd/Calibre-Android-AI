package com.calibre.android.core.metadata

import com.calibre.android.data.model.Book
import com.calibre.android.data.model.BookSortField
import java.util.Locale

/**
 * Supports Calibre-style library search syntax:
 * - Free text matches title, authors, tags, series, publisher, identifiers, comments
 * - `title:dune`
 * - `author:herbert`
 * - `tag:"sci-fi"`
 * - `series:foundation`
 * - `format:epub`
 * - `publisher:tor`
 * - `rating:>=4` (accepts 1-5 stars)
 * - `language:eng`
 * - `-tag:read` (negation)
 */
object SearchQueryParser {

    private val tokenRegex = Regex("""(-?[a-z_]+:"[^"]*"|-?[a-z_]+:\S+|"[^"]*"|\S+)""")

    fun filterAndSort(
        books: List<Book>,
        query: String,
        sortField: BookSortField = BookSortField.DATE_ADDED,
        ascending: Boolean = false
    ): List<Book> {
        val filtered = if (query.isBlank()) books else {
            val tokens = tokenRegex.findAll(query.trim()).map { it.value }.toList()
            books.filter { book -> tokens.all { token -> matchesToken(book, token) } }
        }

        val comparator: Comparator<Book> = when (sortField) {
            BookSortField.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.sort.ifBlank { it.title } }
            BookSortField.AUTHOR -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.authorSort.ifBlank { it.primaryAuthor } }
            BookSortField.DATE_ADDED -> compareBy<Book> { it.timestamp }.thenBy { it.id }
            BookSortField.PUB_DATE -> compareBy { it.pubDate }
            BookSortField.RATING -> compareBy<Book> { it.rating }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            BookSortField.SERIES -> compareBy<Book, String?>(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.series }
                .thenBy { it.seriesIndex }
            BookSortField.SIZE -> compareBy { it.formats.sumOf { f -> f.uncompressedSize } }
        }

        return if (ascending) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
    }

    private fun matchesToken(book: Book, rawToken: String): Boolean {
        val negated = rawToken.startsWith("-") && rawToken.length > 1
        val token = if (negated) rawToken.substring(1) else rawToken
        val result = if (token.contains(":")) {
            val colon = token.indexOf(':')
            val key = token.substring(0, colon).lowercase(Locale.ROOT)
            val value = token.substring(colon + 1).trim('"').lowercase(Locale.ROOT)
            when (key) {
                "title" -> book.title.lowercase(Locale.ROOT).contains(value)
                "author", "authors" -> book.authors.any { it.lowercase(Locale.ROOT).contains(value) }
                "tag", "tags" -> book.tags.any { it.lowercase(Locale.ROOT).contains(value) }
                "series" -> book.series?.lowercase(Locale.ROOT)?.contains(value) == true
                "publisher", "pub" -> book.publisher?.lowercase(Locale.ROOT)?.contains(value) == true
                "format", "formats" -> book.formats.any { it.format.equals(value, ignoreCase = true) }
                "lang", "language", "languages" -> book.language.lowercase(Locale.ROOT).contains(value)
                "isbn" -> book.isbn?.replace("-", "")?.lowercase(Locale.ROOT)?.contains(value.replace("-", "")) == true
                "rating" -> matchesRating(book.starRating, value)
                "has_cover" -> (value == "true" || value == "yes" || value == "1") == book.hasCover
                "comments", "desc" -> book.comments.lowercase(Locale.ROOT).contains(value)
                else -> {
                    // Check custom columns or fallback to free text
                    book.customValues[key]?.lowercase(Locale.ROOT)?.contains(value) == true ||
                        matchesFreeText(book, token.trim('"').lowercase(Locale.ROOT))
                }
            }
        } else {
            matchesFreeText(book, token.trim('"').lowercase(Locale.ROOT))
        }
        return if (negated) !result else result
    }

    private fun matchesRating(stars: Int, expr: String): Boolean {
        return when {
            expr.startsWith(">=") -> stars >= (expr.drop(2).toIntOrNull() ?: 0)
            expr.startsWith("<=") -> stars <= (expr.drop(2).toIntOrNull() ?: 5)
            expr.startsWith(">") -> stars > (expr.drop(1).toIntOrNull() ?: 0)
            expr.startsWith("<") -> stars < (expr.drop(1).toIntOrNull() ?: 5)
            expr.startsWith("=") -> stars == (expr.drop(1).toIntOrNull() ?: 0)
            else -> stars == (expr.toIntOrNull() ?: stars)
        }
    }

    private fun matchesFreeText(book: Book, q: String): Boolean {
        if (q.isEmpty()) return true
        return book.title.lowercase(Locale.ROOT).contains(q) ||
            book.authors.any { it.lowercase(Locale.ROOT).contains(q) } ||
            book.tags.any { it.lowercase(Locale.ROOT).contains(q) } ||
            (book.series?.lowercase(Locale.ROOT)?.contains(q) == true) ||
            (book.publisher?.lowercase(Locale.ROOT)?.contains(q) == true) ||
            book.comments.lowercase(Locale.ROOT).contains(q) ||
            book.identifiers.values.any { it.lowercase(Locale.ROOT).contains(q) } ||
            book.formats.any { it.format.lowercase(Locale.ROOT).contains(q) }
    }
}
