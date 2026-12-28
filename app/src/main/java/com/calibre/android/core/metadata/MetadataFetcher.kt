package com.calibre.android.core.metadata

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online metadata & cover fetcher (Calibre's Fetch Metadata component).
 * Supports OpenLibrary and Google Books public APIs.
 */
object MetadataFetcher {

    data class MetadataCandidate(
        val source: String,
        val title: String,
        val authors: List<String>,
        val publisher: String? = null,
        val pubDate: String = "",
        val description: String = "",
        val isbn: String? = null,
        val tags: List<String> = emptyList(),
        val language: String = "eng",
        val coverUrl: String? = null,
        val rating: Int = 0
    )

    suspend fun search(
        title: String,
        author: String = "",
        isbn: String? = null,
        useOpenLibrary: Boolean = true,
        useGoogleBooks: Boolean = true
    ): List<MetadataCandidate> = withContext(Dispatchers.IO) {
        val results = mutableListOf<MetadataCandidate>()
        if (useOpenLibrary) {
            runCatching { searchOpenLibrary(title, author, isbn) }
                .onSuccess { results.addAll(it) }
        }
        if (useGoogleBooks) {
            runCatching { searchGoogleBooks(title, author, isbn) }
                .onSuccess { results.addAll(it) }
        }
        results
    }

    suspend fun downloadCover(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(url.replace("http://", "https://")).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("User-Agent", "CalibreAndroid/1.0")
            }
            conn.inputStream.use { it.readBytes() }
        }.getOrNull()
    }

    private fun searchOpenLibrary(title: String, author: String, isbn: String?): List<MetadataCandidate> {
        val query = when {
            !isbn.isNullOrBlank() -> "isbn=${enc(isbn)}"
            else -> buildString {
                append("title=${enc(title)}")
                if (author.isNotBlank() && !author.equals("Unknown", ignoreCase = true)) {
                    append("&author=${enc(author)}")
                }
            }
        }
        val url = "https://openlibrary.org/search.json?$query&limit=6"
        val json = httpGet(url)
        val root = JsonParser.parseString(json).asJsonObject
        val docs = root.getAsJsonArray("docs") ?: return emptyList()
        return docs.mapNotNull { el ->
            val obj = el.asJsonObject
            val t = obj.get("title")?.asString ?: return@mapNotNull null
            val authors = obj.getAsJsonArray("author_name")?.map { it.asString } ?: listOf("Unknown")
            val publisher = obj.getAsJsonArray("publisher")?.firstOrNull()?.asString
            val year = obj.get("first_publish_year")?.asString.orEmpty()
            val foundIsbn = obj.getAsJsonArray("isbn")?.firstOrNull()?.asString
            val coverId = obj.get("cover_i")?.asLong
            val subjects = obj.getAsJsonArray("subject")?.take(6)?.map { it.asString } ?: emptyList()
            val lang = obj.getAsJsonArray("language")?.firstOrNull()?.asString ?: "eng"
            val rating = obj.get("ratings_average")?.asDouble?.let { (it * 2).toInt().coerceIn(0, 10) } ?: 0
            MetadataCandidate(
                source = "OpenLibrary",
                title = t,
                authors = authors,
                publisher = publisher,
                pubDate = if (year.isNotBlank()) "$year-01-01" else "",
                isbn = foundIsbn,
                tags = subjects,
                language = lang,
                coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                rating = rating
            )
        }
    }

    private fun searchGoogleBooks(title: String, author: String, isbn: String?): List<MetadataCandidate> {
        val q = when {
            !isbn.isNullOrBlank() -> "isbn:$isbn"
            else -> buildString {
                append("intitle:$title")
                if (author.isNotBlank() && !author.equals("Unknown", ignoreCase = true)) {
                    append("+inauthor:$author")
                }
            }
        }
        val url = "https://www.googleapis.com/books/v1/volumes?q=${enc(q)}&maxResults=6"
        val json = httpGet(url)
        val root = JsonParser.parseString(json).asJsonObject
        val items = root.getAsJsonArray("items") ?: return emptyList()
        return items.mapNotNull { el ->
            val info = el.asJsonObject.getAsJsonObject("volumeInfo") ?: return@mapNotNull null
            val t = info.get("title")?.asString ?: return@mapNotNull null
            val authors = info.getAsJsonArray("authors")?.map { it.asString } ?: listOf("Unknown")
            val publisher = info.get("publisher")?.asString
            val pubDate = info.get("publishedDate")?.asString.orEmpty()
            val description = info.get("description")?.asString.orEmpty()
            val tags = info.getAsJsonArray("categories")?.map { it.asString } ?: emptyList()
            val lang = info.get("language")?.asString ?: "eng"
            val rating = info.get("averageRating")?.asDouble?.let { (it * 2).toInt().coerceIn(0, 10) } ?: 0
            val foundIsbn = info.getAsJsonArray("industryIdentifiers")?.firstOrNull {
                val type = it.asJsonObject.get("type")?.asString.orEmpty()
                type == "ISBN_13" || type == "ISBN_10"
            }?.asJsonObject?.get("identifier")?.asString
            val thumb = info.getAsJsonObject("imageLinks")?.get("thumbnail")?.asString
                ?.replace("http://", "https://")
            MetadataCandidate(
                source = "Google Books",
                title = t,
                authors = authors,
                publisher = publisher,
                pubDate = pubDate,
                description = description,
                isbn = foundIsbn,
                tags = tags,
                language = lang,
                coverUrl = thumb,
                rating = rating
            )
        }
    }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("User-Agent", "CalibreAndroid/1.0")
        }
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
