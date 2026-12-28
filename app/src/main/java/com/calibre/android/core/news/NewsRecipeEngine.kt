package com.calibre.android.core.news

import com.calibre.android.core.convert.EpubBuilder
import com.calibre.android.core.metadata.OpfMetadataParser
import com.calibre.android.data.model.NewsFeedRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Calibre Android News Fetcher (`fetch-ebook-news` / recipes).
 * Downloads RSS/Atom feeds, extracts article summaries or full HTML content,
 * and compiles them into a clean EPUB periodical book in the library.
 */
object NewsRecipeEngine {

    val BUILTIN_RECIPES = listOf(
        NewsFeedRecord(
            id = 1,
            title = "BBC World News",
            url = "https://feeds.bbci.co.uk/news/world/rss.xml",
            category = "World News",
            description = "Top global stories from BBC News.",
            isBuiltin = true
        ),
        NewsFeedRecord(
            id = 2,
            title = "Hacker News",
            url = "https://news.ycombinator.com/rss",
            category = "Technology",
            description = "Front page stories from Y Combinator Hacker News.",
            isBuiltin = true
        ),
        NewsFeedRecord(
            id = 3,
            title = "Ars Technica",
            url = "https://feeds.arstechnica.com/arstechnica/index",
            category = "Technology",
            description = "In-depth tech, science, and policy reporting.",
            isBuiltin = true
        ),
        NewsFeedRecord(
            id = 4,
            title = "NPR News",
            url = "https://feeds.npr.org/1001/rss.xml",
            category = "World News",
            description = "National Public Radio top headlines.",
            isBuiltin = true
        ),
        NewsFeedRecord(
            id = 5,
            title = "ScienceDaily",
            url = "https://www.sciencedaily.com/rss/all.xml",
            category = "Science",
            description = "Latest research news across science and medicine.",
            isBuiltin = true
        ),
        NewsFeedRecord(
            id = 6,
            title = "The Verge",
            url = "https://www.theverge.com/rss/index.xml",
            category = "Technology",
            description = "Technology, science, art, and culture.",
            isBuiltin = true
        )
    )

    data class NewsArticle(
        val title: String,
        val link: String,
        val author: String,
        val published: String,
        val contentHtml: String
    )

    data class FetchResult(
        val epubFile: File,
        val issueTitle: String,
        val articleCount: Int,
        val feedTitle: String
    )

    suspend fun fetchAndBuildEpub(
        recipe: NewsFeedRecord,
        outputFile: File,
        coverBytes: ByteArray? = null
    ): Result<FetchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(recipe.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CalibreAndroid/1.0 (News Recipe)")
            }
            val xml = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val (feedTitle, articles) = parseRssOrAtom(xml, recipe.maxArticles)
            require(articles.isNotEmpty()) { "No articles found in feed: ${recipe.url}" }

            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val issueTitle = "${recipe.title} ($dateStr)"

            val tocHtml = buildString {
                appendLine("<h1>${OpfMetadataParser.esc(issueTitle)}</h1>")
                appendLine("<p><em>Compiled by Calibre Android News Fetcher · ${articles.size} articles</em></p>")
                appendLine("<ol>")
                articles.forEachIndexed { idx, a ->
                    appendLine("<li><strong>${idx + 1}.</strong> ${OpfMetadataParser.esc(a.title)}</li>")
                }
                appendLine("</ol>")
            }

            val chapters = mutableListOf(
                EpubBuilder.Chapter("Headlines", tocHtml, "headlines")
            )
            articles.forEachIndexed { idx, article ->
                val body = buildString {
                    appendLine("<h1>${OpfMetadataParser.esc(article.title)}</h1>")
                    val meta = listOfNotNull(
                        article.author.takeIf { it.isNotBlank() },
                        article.published.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) appendLine("<p><em>${OpfMetadataParser.esc(meta)}</em></p>")
                    appendLine(article.contentHtml.ifBlank { "<p>No article summary provided.</p>" })
                    if (article.link.isNotBlank()) {
                        appendLine("""<hr/><p><a href="${OpfMetadataParser.esc(article.link)}">Read original article</a></p>""")
                    }
                }
                chapters.add(EpubBuilder.Chapter(article.title.take(60), body, "article_${idx + 1}"))
            }

            EpubBuilder.build(
                EpubBuilder.EpubOptions(
                    title = issueTitle,
                    authors = listOf("calibre-news", recipe.title),
                    publisher = recipe.title,
                    language = "en",
                    description = "Periodical fetched from ${recipe.url} containing ${articles.size} articles.",
                    tags = listOf("News", recipe.category, "Periodical"),
                    coverBytes = coverBytes,
                    coverMime = "image/png"
                ),
                chapters,
                outputFile
            )

            FetchResult(outputFile, issueTitle, articles.size, feedTitle.ifBlank { recipe.title })
        }
    }

    fun parseRssOrAtom(xml: String, maxArticles: Int = 15): Pair<String, List<NewsArticle>> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val isAtom = doc.selectFirst("feed") != null && doc.select("entry").isNotEmpty()
        val feedTitle = doc.selectFirst("channel > title, feed > title")?.text()?.trim().orEmpty()

        val articles = if (isAtom) {
            doc.select("entry").take(maxArticles).map { el ->
                val title = el.selectFirst("title")?.text()?.trim().orEmpty().ifEmpty { "Untitled" }
                val link = el.selectFirst("link[href]")?.attr("href").orEmpty()
                val author = el.selectFirst("author name")?.text()?.trim().orEmpty()
                val pub = el.selectFirst("updated, published")?.text()?.trim().orEmpty()
                val content = el.selectFirst("content, summary")?.text().orEmpty()
                NewsArticle(title, link, author, pub, sanitizeArticleHtml(content))
            }
        } else {
            doc.select("item").take(maxArticles).map { el ->
                val title = el.selectFirst("title")?.text()?.trim().orEmpty().ifEmpty { "Untitled" }
                val link = el.selectFirst("link")?.text()?.trim().orEmpty()
                val author = el.selectFirst("dc\\:creator, author")?.text()?.trim().orEmpty()
                val pub = el.selectFirst("pubDate")?.text()?.trim().orEmpty()
                val content = el.selectFirst("content\\:encoded, description")?.text().orEmpty()
                NewsArticle(title, link, author, pub, sanitizeArticleHtml(content))
            }
        }
        return Pair(feedTitle, articles)
    }

    private fun sanitizeArticleHtml(raw: String): String {
        val doc = Jsoup.parseBodyFragment(raw)
        doc.select("script, style, iframe, noscript").remove()
        return doc.body().html().ifBlank { "<p>${OpfMetadataParser.esc(raw)}</p>" }
    }
}
