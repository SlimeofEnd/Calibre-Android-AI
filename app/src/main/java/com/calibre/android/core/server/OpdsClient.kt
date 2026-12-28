package com.calibre.android.core.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * OPDS 1.2 Atom client for connecting to desktop Calibre Content Servers and public book stores
 * (Standard Ebooks, Project Gutenberg, Feedbooks, ManyBooks, custom OPDS URLs).
 */
object OpdsClient {

    data class OpdsCatalogPreset(
        val name: String,
        val url: String,
        val description: String
    )

    val PRESET_CATALOGS = listOf(
        OpdsCatalogPreset(
            "Standard Ebooks",
            "https://standardebooks.org/opds/all",
            "Carefully formatted, proofread public-domain classics."
        ),
        OpdsCatalogPreset(
            "Project Gutenberg",
            "https://m.gutenberg.org/ebooks.opds/",
            "Over 70,000 free public-domain e-books."
        ),
        OpdsCatalogPreset(
            "Feedbooks Public Domain",
            "https://catalog.feedbooks.com/publicdomain/browse/top.atom",
            "Popular classic novels & literature."
        )
    )

    data class OpdsAcquisitionLink(
        val url: String,
        val format: String,
        val mimeType: String
    )

    data class OpdsEntry(
        val title: String,
        val author: String,
        val summary: String,
        val coverUrl: String? = null,
        val navUrl: String? = null,
        val acquisitions: List<OpdsAcquisitionLink> = emptyList()
    ) {
        val isNavigation: Boolean
            get() = acquisitions.isEmpty() && !navUrl.isNullOrBlank()
    }

    data class OpdsFeed(
        val title: String,
        val entries: List<OpdsEntry>,
        val nextPageUrl: String? = null
    )

    suspend fun fetchFeed(feedUrl: String): Result<OpdsFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(feedUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CalibreAndroid/1.0")
            }
            val xml = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseFeed(xml, feedUrl)
        }
    }

    fun parseFeed(xml: String, baseUrl: String): OpdsFeed {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val feedTitle = doc.selectFirst("feed > title, title")?.text()?.trim().orEmpty().ifEmpty { "OPDS Catalog" }
        val nextUrl = doc.selectFirst("feed > link[rel=next]")?.attr("href")?.let { resolveUrl(baseUrl, it) }

        val entries = doc.select("entry").map { entry ->
            val title = entry.selectFirst("title")?.text()?.trim().orEmpty().ifEmpty { "Untitled" }
            val authors = entry.select("author name").map { it.text().trim() }.filter { it.isNotEmpty() }
                .joinToString(", ").ifEmpty { "Unknown" }
            val summary = entry.selectFirst("summary, content")?.text()?.let {
                Jsoup.parse(it).text().trim()
            }.orEmpty()

            var coverUrl: String? = null
            var navUrl: String? = null
            val acquisitions = mutableListOf<OpdsAcquisitionLink>()

            entry.select("link").forEach { link ->
                val rel = link.attr("rel").lowercase()
                val href = link.attr("href")
                val type = link.attr("type").lowercase()
                if (href.isBlank()) return@forEach
                val absUrl = resolveUrl(baseUrl, href)

                when {
                    rel.contains("acquisition") -> {
                        val fmt = mimeToFormat(type, href)
                        acquisitions.add(OpdsAcquisitionLink(absUrl, fmt, type))
                    }
                    rel.contains("image") && coverUrl == null -> coverUrl = absUrl
                    type.contains("opds-catalog") || type.contains("atom+xml") -> {
                        if (navUrl == null) navUrl = absUrl
                    }
                }
            }

            OpdsEntry(
                title = title,
                author = authors,
                summary = summary,
                coverUrl = coverUrl,
                navUrl = navUrl,
                acquisitions = acquisitions
            )
        }
        return OpdsFeed(feedTitle, entries, nextUrl)
    }

    suspend fun downloadBook(url: String, outputFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CalibreAndroid/1.0")
            }
            outputFile.parentFile?.mkdirs()
            conn.inputStream.use { input ->
                outputFile.outputStream().use { output -> input.copyTo(output) }
            }
            outputFile
        }
    }

    private fun resolveUrl(base: String, href: String): String = runCatching {
        URI(base).resolve(href).toString()
    }.getOrDefault(href)

    private fun mimeToFormat(mime: String, href: String): String = when {
        mime.contains("epub") -> "EPUB"
        mime.contains("mobipocket") || mime.contains("mobi") -> "MOBI"
        mime.contains("pdf") -> "PDF"
        mime.contains("fictionbook") || mime.contains("fb2") -> "FB2"
        mime.contains("comicbook") || mime.contains("cbz") -> "CBZ"
        mime.contains("plain") -> "TXT"
        href.endsWith(".epub", true) -> "EPUB"
        href.endsWith(".mobi", true) -> "MOBI"
        href.endsWith(".pdf", true) -> "PDF"
        href.endsWith(".fb2", true) -> "FB2"
        else -> "EPUB"
    }
}
