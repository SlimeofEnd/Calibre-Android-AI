package com.calibre.android.core.server

import com.calibre.android.core.metadata.OpfMetadataParser
import com.calibre.android.core.metadata.SearchQueryParser
import com.calibre.android.data.model.Book
import com.google.gson.Gson
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Base64
import java.util.Locale

/**
 * Built-in Calibre Android Content Server (`calibre-server`) powered by NanoHTTPD.
 * Serves:
 *  - Responsive Web Library UI (`/`) featuring the official Calibre logo
 *  - Book covers (`/get/cover/<id>`) & downloads (`/get/<format>/<id>`)
 *  - Calibre-style REST JSON API (`/ajax/books`, `/ajax/book/<id>`, `/ajax/search`)
 *  - OPDS 1.2 Atom XML Catalog (`/opds`, `/opds/navcatalog`, `/opds/search`)
 */
class CalibreContentServer(
    port: Int = 8080,
    private val booksProvider: () -> List<Book>,
    private val coverFileProvider: (Book) -> File,
    private val formatFileProvider: (Book, String) -> File?,
    private val logoBytesProvider: () -> ByteArray?,
    private val username: String = "",
    private val password: String = ""
) : NanoHTTPD(port) {

    private val gson = Gson()
    @Volatile
    var requestCount: Long = 0L
        private set

    override fun serve(session: IHTTPSession): Response {
        requestCount++

        if (username.isNotBlank() && password.isNotBlank()) {
            val auth = session.headers["authorization"] ?: ""
            val expected = "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
            if (auth != expected) {
                return newFixedLengthResponse(Response.Status.UNAUTHORIZED, MIME_PLAINTEXT, "Authentication required").apply {
                    addHeader("WWW-Authenticate", """Basic realm="Calibre Android Content Server"""")
                }
            }
        }

        val uri = session.uri ?: "/"
        val params = session.parameters ?: emptyMap()
        val query = params["q"]?.firstOrNull() ?: params["query"]?.firstOrNull() ?: ""

        return when {
            uri == "/" || uri == "/index.html" -> serveWebUi(query)
            uri == "/logo.png" || uri == "/favicon.png" || uri == "/favicon.ico" -> serveLogo()
            uri == "/ajax/books" -> serveAjaxBooks(query)
            uri == "/ajax/search" -> serveAjaxBooks(query)
            uri.startsWith("/ajax/book/") -> {
                val id = uri.removePrefix("/ajax/book/").toLongOrNull()
                serveAjaxBookDetail(id)
            }
            uri == "/opds" || uri == "/opds/" || uri.startsWith("/opds/search") -> serveOpdsCatalog(query)
            uri.startsWith("/get/cover/") -> {
                val id = uri.removePrefix("/get/cover/").substringBefore('?').toLongOrNull()
                serveCover(id)
            }
            uri.startsWith("/get/") -> {
                val parts = uri.removePrefix("/get/").split("/")
                if (parts.size >= 2) {
                    val format = parts[0].uppercase(Locale.ROOT)
                    val id = parts[1].substringBefore('?').toLongOrNull()
                    serveBookFormat(id, format)
                } else {
                    newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Invalid download path")
                }
            }
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found: $uri")
        }
    }

    private fun serveLogo(): Response {
        val bytes = logoBytesProvider()
        return if (bytes != null && bytes.isNotEmpty()) {
            newFixedLengthResponse(Response.Status.OK, "image/png", ByteArrayInputStream(bytes), bytes.size.toLong())
        } else {
            newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Logo unavailable")
        }
    }

    private fun serveCover(bookId: Long?): Response {
        val book = booksProvider().firstOrNull { it.id == bookId }
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Book not found")
        val file = coverFileProvider(book)
        if (!file.exists()) return serveLogo()
        val mime = if (file.extension.equals("png", true)) "image/png" else "image/jpeg"
        return newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(file), file.length())
    }

    private fun serveBookFormat(bookId: Long?, format: String): Response {
        val book = booksProvider().firstOrNull { it.id == bookId }
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Book not found")
        val file = formatFileProvider(book, format)
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Format $format not found")
        val mime = formatToMime(format)
        return newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(file), file.length()).apply {
            addHeader("Content-Disposition", """attachment; filename="${file.name.replace("\"", "")}"""")
        }
    }

    private fun serveAjaxBooks(query: String): Response {
        val list = SearchQueryParser.filterAndSort(booksProvider(), query)
        val payload = mapOf(
            "total_num" to list.size,
            "query" to query,
            "book_ids" to list.map { it.id },
            "books" to list.map { bookToJsonMap(it) }
        )
        return newFixedLengthResponse(Response.Status.OK, "application/json", gson.toJson(payload))
    }

    private fun serveAjaxBookDetail(bookId: Long?): Response {
        val book = booksProvider().firstOrNull { it.id == bookId }
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", """{"error":"not found"}""")
        return newFixedLengthResponse(Response.Status.OK, "application/json", gson.toJson(bookToJsonMap(book)))
    }

    private fun bookToJsonMap(book: Book): Map<String, Any?> = mapOf(
        "id" to book.id,
        "title" to book.title,
        "authors" to book.authors,
        "series" to book.series,
        "series_index" to book.seriesIndex,
        "tags" to book.tags,
        "publisher" to book.publisher,
        "language" to book.language,
        "rating" to book.rating,
        "comments" to book.comments,
        "identifiers" to book.identifiers,
        "formats" to book.formats.map { it.format },
        "cover" to "/get/cover/${book.id}",
        "download_urls" to book.formats.associate { it.format to "/get/${it.format.lowercase(Locale.ROOT)}/${book.id}" }
    )

    private fun serveOpdsCatalog(query: String): Response {
        val list = SearchQueryParser.filterAndSort(booksProvider(), query)
        val entries = list.joinToString("\n") { book ->
            val links = buildString {
                if (book.hasCover) {
                    appendLine("""    <link rel="http://opds-spec.org/image" href="/get/cover/${book.id}" type="image/jpeg"/>""")
                    appendLine("""    <link rel="http://opds-spec.org/image/thumbnail" href="/get/cover/${book.id}" type="image/jpeg"/>""")
                }
                book.formats.forEach { fmt ->
                    appendLine("""    <link rel="http://opds-spec.org/acquisition" href="/get/${fmt.format.lowercase(Locale.ROOT)}/${book.id}" type="${formatToMime(fmt.format)}"/>""")
                }
            }
            val authorsXml = book.authors.joinToString("\n") { "    <author><name>${OpfMetadataParser.esc(it)}</name></author>" }
            val cats = book.tags.joinToString("\n") { """    <category term="${OpfMetadataParser.esc(it)}" label="${OpfMetadataParser.esc(it)}"/>""" }
            """  <entry>
    <id>urn:uuid:${OpfMetadataParser.esc(book.uuid.ifBlank { "calibre-${book.id}" })}</id>
    <title>${OpfMetadataParser.esc(book.title)}</title>
$authorsXml
    <updated>${book.lastModified.ifBlank { "2026-01-01T00:00:00Z" }.replace(" ", "T")}Z</updated>
    <summary type="text">${OpfMetadataParser.esc(book.comments.take(400))}</summary>
$cats
$links
  </entry>"""
        }

        val opdsXml = """<?xml version="1.0" encoding="UTF-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xmlns:opds="http://opds-spec.org/2010/catalog">
  <id>urn:calibre-android:opds</id>
  <title>Calibre Android Library</title>
  <link rel="self" href="/opds" type="application/atom+xml;profile=opds-catalog;kind=acquisition"/>
  <link rel="start" href="/opds" type="application/atom+xml;profile=opds-catalog;kind=acquisition"/>
  <link rel="search" href="/opds/search?q={searchTerms}" type="application/atom+xml"/>
  <author><name>Calibre Android</name></author>
$entries
</feed>"""
        return newFixedLengthResponse(Response.Status.OK, "application/atom+xml; charset=utf-8", opdsXml)
    }

    private fun serveWebUi(query: String): Response {
        val books = SearchQueryParser.filterAndSort(booksProvider(), query)
        val cards = books.joinToString("\n") { book ->
            val formatBadges = book.formats.joinToString(" ") { fmt ->
                """<a class="dl" href="/get/${fmt.format.lowercase(Locale.ROOT)}/${book.id}">${fmt.format}</a>"""
            }
            """<article class="card">
  <img class="cover" src="/get/cover/${book.id}" alt="${OpfMetadataParser.esc(book.title)}" loading="lazy"/>
  <div class="meta">
    <h3>${OpfMetadataParser.esc(book.title)}</h3>
    <p class="author">${OpfMetadataParser.esc(book.authorsDisplay)}</p>
    ${book.series?.let { "<p class=\"series\">${OpfMetadataParser.esc(it)} #${book.seriesIndex}</p>" } ?: ""}
    <div class="actions">$formatBadges</div>
  </div>
</article>"""
        }

        val html = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1"/>
<link rel="icon" href="/favicon.png"/>
<title>Calibre Android Content Server</title>
<style>
  body { margin:0; font-family: system-ui, -apple-system, sans-serif; background:#faf6ee; color:#1f1b16; }
  header { background:#5c2c06; color:#faf6ee; padding:14px 20px; display:flex; align-items:center; gap:14px; flex-wrap:wrap; }
  header img { width:40px; height:40px; border-radius:8px; background:#faf6ee; padding:2px; }
  header h1 { margin:0; font-size:20px; flex:1; }
  header a { color:#f5c86b; text-decoration:none; font-weight:600; font-size:14px; }
  .toolbar { padding:16px 20px; display:flex; gap:10px; max-width:1200px; margin:auto; }
  .toolbar input { flex:1; padding:10px 14px; border:1px solid #d2c6b0; border-radius:8px; font-size:15px; background:#fff; }
  .toolbar button { padding:10px 18px; border:none; border-radius:8px; background:#5c2c06; color:#fff; font-weight:600; cursor:pointer; }
  main { max-width:1200px; margin:auto; padding:0 20px 32px; display:grid; grid-template-columns:repeat(auto-fill, minmax(220px, 1fr)); gap:16px; }
  .card { background:#fff; border-radius:12px; overflow:hidden; box-shadow:0 2px 8px rgba(0,0,0,0.08); display:flex; flex-direction:column; }
  .cover { width:100%; height:240px; object-fit:cover; background:#eee8dc; }
  .meta { padding:12px; display:flex; flex-direction:column; gap:6px; flex:1; }
  .meta h3 { margin:0; font-size:15px; }
  .author { margin:0; font-size:13px; color:#5e5346; }
  .series { margin:0; font-size:12px; color:#8b5e2d; font-weight:600; }
  .actions { margin-top:auto; display:flex; flex-wrap:wrap; gap:6px; padding-top:8px; }
  .dl { background:#4e6b73; color:#fff; text-decoration:none; font-size:12px; font-weight:600; padding:5px 10px; border-radius:6px; }
  .empty { text-align:center; padding:48px; color:#6e6253; grid-column:1/-1; }
</style>
</head>
<body>
<header>
  <img src="/logo.png" alt="Calibre"/>
  <h1>Calibre Android Content Server (${books.size} books)</h1>
  <a href="/opds">OPDS Feed</a>
  <a href="/ajax/books">JSON API</a>
</header>
<form class="toolbar" method="get" action="/">
  <input type="text" name="q" value="${OpfMetadataParser.esc(query)}" placeholder="Search title, author:, tag:, format:..."/>
  <button type="submit">Search</button>
</form>
<main>
  ${if (books.isEmpty()) "<div class='empty'>No matching books found.</div>" else cards}
</main>
</body>
</html>"""
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }

    companion object {
        fun formatToMime(format: String): String = when (format.uppercase(Locale.ROOT)) {
            "EPUB" -> "application/epub+zip"
            "MOBI", "AZW", "AZW3", "PRC" -> "application/x-mobipocket-ebook"
            "PDF" -> "application/pdf"
            "FB2" -> "application/x-fictionbook+xml"
            "CBZ" -> "application/vnd.comicbook+zip"
            "HTML", "HTM" -> "text/html"
            "MD" -> "text/markdown"
            "TXT" -> "text/plain"
            else -> "application/octet-stream"
        }

        fun getLocalIpAddress(): String {
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val ni = interfaces.nextElement()
                    if (!ni.isUp || ni.isLoopback) continue
                    val addrs = ni.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            return addr.hostAddress ?: continue
                        }
                    }
                }
            }
            return "127.0.0.1"
        }
    }
}
