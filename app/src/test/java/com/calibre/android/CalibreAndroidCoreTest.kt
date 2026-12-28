package com.calibre.android

import com.calibre.android.core.convert.EbookConverter
import com.calibre.android.core.convert.EpubBuilder
import com.calibre.android.core.convert.MobiParser
import com.calibre.android.core.editor.EpubEditorEngine
import com.calibre.android.core.metadata.BookMetadataExtractor
import com.calibre.android.core.metadata.OpfMetadataParser
import com.calibre.android.core.metadata.SearchQueryParser
import com.calibre.android.core.news.NewsRecipeEngine
import com.calibre.android.core.plugins.CompatibilityStatus
import com.calibre.android.core.plugins.PluginCategory
import com.calibre.android.core.plugins.PluginManager
import com.calibre.android.core.server.CalibreContentServer
import com.calibre.android.core.server.OpdsClient
import com.calibre.android.core.tools.LibraryTools
import com.calibre.android.core.viewer.BookContentProvider
import com.calibre.android.data.db.CalibreSchema
import com.calibre.android.data.model.Book
import com.calibre.android.data.model.BookFormat
import com.calibre.android.data.model.BookSortField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.sql.DriverManager
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class CalibreAndroidCoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun calibreSqliteSchema_executesCleanlyWithMatchingMagicAndVersion() {
        val dbFile = File(tempFolder.root, "metadata.db")
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            conn.createStatement().use { stmt ->
                CalibreSchema.TABLE_STATEMENTS.forEach { stmt.execute(it) }
                CalibreSchema.INDEX_STATEMENTS.forEach { stmt.execute(it) }
                stmt.execute("PRAGMA application_id = ${CalibreSchema.APPLICATION_ID}")
                stmt.execute("PRAGMA user_version = ${CalibreSchema.SCHEMA_VERSION}")

                val appId = stmt.executeQuery("PRAGMA application_id").use { it.next(); it.getInt(1) }
                val version = stmt.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) }
                assertEquals(0x63616c69, appId)
                assertEquals(28, version)

                val tables = mutableSetOf<String>()
                stmt.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) tables.add(rs.getString(1))
                }
                listOf("books", "authors", "tags", "series", "data", "comments", "identifiers",
                    "custom_columns", "feeds", "preferences", "last_read_positions", "annotations")
                    .forEach { assertTrue("Missing table $it", it in tables) }
            }
        }
    }

    @Test
    fun opfMetadata_roundTripsAllFields() {
        val original = Book(
            id = 42,
            title = "The Hitchhiker's Guide",
            authors = listOf("Douglas Adams"),
            authorSort = "Adams, Douglas",
            series = "Hitchhiker",
            seriesIndex = 1.0,
            tags = listOf("Sci-Fi", "Humor"),
            publisher = "Pan Books",
            pubDate = "1979-10-12",
            language = "eng",
            rating = 10,
            comments = "Don't panic!",
            identifiers = mapOf("isbn" to "9780345391803"),
            uuid = "11111111-2222-3333-4444-555555555555",
            hasCover = true
        )
        val xml = OpfMetadataParser.generateOpf(original)
        val parsed = OpfMetadataParser.parse(xml)

        assertEquals(original.title, parsed.title)
        assertEquals(original.authors, parsed.authors)
        assertEquals(original.series, parsed.series)
        assertEquals(original.seriesIndex, parsed.seriesIndex, 0.001)
        assertEquals(original.tags, parsed.tags)
        assertEquals(original.publisher, parsed.publisher)
        assertEquals(original.rating, parsed.rating)
        assertEquals(original.comments, parsed.comments)
        assertEquals("9780345391803", parsed.isbn)
        assertEquals(original.uuid, parsed.uuid)
    }

    @Test
    fun searchQueryParser_supportsCalibreSyntax() {
        val b1 = Book(id = 1, title = "Dune", authors = listOf("Frank Herbert"), tags = listOf("Sci-Fi", "Read"), rating = 10, formats = listOf(BookFormat("EPUB", 1000, "dune")))
        val b2 = Book(id = 2, title = "Foundation", authors = listOf("Isaac Asimov"), tags = listOf("Sci-Fi"), rating = 8, formats = listOf(BookFormat("MOBI", 2000, "found")))
        val b3 = Book(id = 3, title = "Pride and Prejudice", authors = listOf("Jane Austen"), tags = listOf("Classic"), rating = 6, formats = listOf(BookFormat("PDF", 3000, "pride")))
        val all = listOf(b1, b2, b3)

        assertEquals(listOf(b1), SearchQueryParser.filterAndSort(all, "author:herbert format:epub"))
        assertEquals(listOf(b2), SearchQueryParser.filterAndSort(all, "tag:sci-fi -tag:read"))
        assertEquals(2, SearchQueryParser.filterAndSort(all, "rating:>=4").size)
        assertEquals(listOf("Dune", "Foundation", "Pride and Prejudice"),
            SearchQueryParser.filterAndSort(all, "", BookSortField.TITLE, true).map { it.title })
    }

    @Test
    fun epubBuildExtractReadEditValidatePolish_fullLifecycle() {
        val epubFile = File(tempFolder.root, "sample.epub")
        EpubBuilder.build(
            EpubBuilder.EpubOptions(
                title = "Calibre Test Book",
                authors = listOf("Ada Lovelace"),
                tags = listOf("Computing", "Classic"),
                description = "A test EPUB created by Calibre Android."
            ),
            listOf(
                EpubBuilder.Chapter("Chapter One", "<h1>Chapter One</h1><p>Hello \"Calibre\" world...</p>"),
                EpubBuilder.Chapter("Chapter Two", "<h1>Chapter Two</h1><p>Second chapter content.</p>")
            ),
            epubFile
        )

        // Verify mimetype is entry #0 and STORED uncompressed
        ZipFile(epubFile).use { zip ->
            val first = zip.entries().nextElement()
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
        }

        // Metadata extraction
        val extracted = BookMetadataExtractor.extract(epubFile)
        assertEquals("Calibre Test Book", extracted.book.title)
        assertEquals(listOf("Ada Lovelace"), extracted.book.authors)
        assertEquals("EPUB", extracted.format)

        // Reader loading
        val loaded = BookContentProvider.load(epubFile, "EPUB", "Fallback")
        assertEquals(2, loaded.chapters.size)
        assertEquals("Chapter One", loaded.chapters[0].title)

        // Editor open, validate, edit, save
        val pkg = EpubEditorEngine.open(epubFile)
        val issues = EpubEditorEngine.checkBook(pkg)
        assertTrue("Expected zero errors, got $issues", issues.none { it.severity == EpubEditorEngine.ValidationIssue.Severity.ERROR })

        val ch1 = pkg.entries.first { it.path.endsWith("ch_1.xhtml") || it.path.endsWith("chapter_1.xhtml") }
        pkg.updateText(ch1.path, ch1.textContent.replace("world", "Android"))
        EpubEditorEngine.save(pkg, epubFile)

        val reloaded = BookContentProvider.load(epubFile, "EPUB", "Fallback")
        assertTrue(reloaded.chapters[0].htmlContent.contains("Android"))

        // Polish metadata
        val polishedBook = extracted.book.copy(title = "Polished Calibre Book")
        val polishMsg = LibraryTools.polishEpub(polishedBook, epubFile, null)
        assertTrue(polishMsg.contains("Polished"))
        assertEquals("Polished Calibre Book", BookMetadataExtractor.extract(epubFile).book.title)
    }

    @Test
    fun ebookConverter_convertsEpubToHtmlTxtMdFb2AndMdToEpub() {
        val epubFile = File(tempFolder.root, "conv_in.epub")
        val book = Book(id = 1, title = "Sample", authors = listOf("Author One"), tags = listOf("Fiction"))
        EpubBuilder.build(
            EpubBuilder.EpubOptions(title = book.title, authors = book.authors),
            listOf(EpubBuilder.Chapter("Intro", "<h1>Intro</h1><p>This is a \"great\" test -- really...</p>")),
            epubFile
        )

        listOf("HTML", "TXT", "MD", "FB2").forEach { outFmt ->
            val out = File(tempFolder.root, "out.${outFmt.lowercase()}")
            val res = EbookConverter.convert(
                book, epubFile, "EPUB", null, out,
                EbookConverter.ConversionOptions(outputFormat = outFmt, smartQuotes = true)
            )
            assertTrue(out.exists() && res.outputSizeBytes > 50)
            val content = out.readText()
            assertTrue("Expected smart quote/title in $outFmt", content.contains("Sample", ignoreCase = true))
        }

        // Convert MD -> EPUB
        val mdFile = File(tempFolder.root, "notes.md").apply {
            writeText("# My Markdown Book\n\n## First\n\nHello **bold** world.\n\n- item 1\n- item 2\n")
        }
        val mdOut = File(tempFolder.root, "notes.epub")
        val mdRes = EbookConverter.convert(
            book.copy(title = "My Markdown Book"), mdFile, "MD", null, mdOut,
            EbookConverter.ConversionOptions(outputFormat = "EPUB")
        )
        assertTrue(mdRes.outputSizeBytes > 500)
        assertEquals("My Markdown Book", BookMetadataExtractor.extract(mdOut).book.title)
    }

    @Test
    fun mobiParser_decompressesPalmDocLz77() {
        // Simple PalmDOC sequence: literal ASCII "Hello " + space-encoded 'W' (0xC0 | ('W' xor 0x80))?
        // Actually space+char rule is (0xC0..0xFF) -> ' ' + (c xor 0x80)
        val encoded = byteArrayOf(
            'H'.code.toByte(), 'e'.code.toByte(), 'l'.code.toByte(), 'l'.code.toByte(), 'o'.code.toByte(),
            (0x80 xor 'W'.code).toByte(), // -> ' ' + 'W'
            'o'.code.toByte(), 'r'.code.toByte(), 'l'.code.toByte(), 'd'.code.toByte()
        )
        // Wait: 'W' (0x57) xor 0x80 = 0xD7 (in 0xC0..0xFF)
        val result = String(MobiParser.decompressPalmDoc(encoded), Charsets.US_ASCII)
        assertEquals("Hello World", result)
    }

    @Test
    fun newsRecipeEngine_parsesRssAndAtomFeeds() {
        val rss = """<?xml version="1.0"?><rss><channel><title>Test Feed</title>
            <item><title>Story 1</title><link>https://example.com/1</link><description>Body 1</description></item>
            <item><title>Story 2</title><link>https://example.com/2</link><description>Body 2</description></item>
        </channel></rss>"""
        val (title, items) = NewsRecipeEngine.parseRssOrAtom(rss)
        assertEquals("Test Feed", title)
        assertEquals(2, items.size)
        assertEquals("Story 1", items[0].title)

        val atom = """<?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom"><title>Atom Feed</title>
            <entry><title>Atom 1</title><link href="https://example.com/a1"/><summary>Sum 1</summary></entry>
        </feed>"""
        val (atTitle, atItems) = NewsRecipeEngine.parseRssOrAtom(atom)
        assertEquals("Atom Feed", atTitle)
        assertEquals(1, atItems.size)
        assertEquals("https://example.com/a1", atItems[0].link)
    }

    @Test
    fun contentServerAndOpdsClient_serveAndParseLiveHttp() {
        val epubFile = File(tempFolder.root, "served.epub")
        EpubBuilder.build(
            EpubBuilder.EpubOptions(title = "Served Book", authors = listOf("Server Author")),
            listOf(EpubBuilder.Chapter("One", "<p>Served text</p>")),
            epubFile
        )
        val book = Book(
            id = 7, title = "Served Book", authors = listOf("Server Author"),
            formats = listOf(BookFormat("EPUB", epubFile.length(), "served"))
        )
        val server = CalibreContentServer(
            port = 0, // ephemeral free port
            booksProvider = { listOf(book) },
            coverFileProvider = { File(tempFolder.root, "missing.jpg") },
            formatFileProvider = { _, fmt -> if (fmt == "EPUB") epubFile else null },
            logoBytesProvider = { byteArrayOf(1, 2, 3, 4) }
        )
        server.start()
        try {
            val port = server.listeningPort
            val webHtml = URL("http://127.0.0.1:$port/").readText()
            assertTrue(webHtml.contains("Calibre Android Content Server"))
            assertTrue(webHtml.contains("Served Book"))

            val json = URL("http://127.0.0.1:$port/ajax/books").readText()
            assertTrue(json.contains("\"total_num\":1"))

            val opdsXml = URL("http://127.0.0.1:$port/opds").readText()
            val feed = OpdsClient.parseFeed(opdsXml, "http://127.0.0.1:$port/opds")
            assertEquals(1, feed.entries.size)
            assertEquals("Served Book", feed.entries[0].title)
            assertEquals("EPUB", feed.entries[0].acquisitions[0].format)

            val conn = URL("http://127.0.0.1:$port/get/epub/7").openConnection() as HttpURLConnection
            assertEquals(200, conn.responseCode)
            assertEquals(epubFile.length(), conn.inputStream.use { it.readBytes() }.size.toLong())
        } finally {
            server.stop()
        }
    }

    @Test
    fun pluginSystem_runsBuiltinAndInspectsDesktopAndAndroidZips() {
        val pm = PluginManager(File(tempFolder.root, "registry.json"))
        assertTrue(pm.getAll().size >= 10)

        val updated = mutableListOf<Book>()
        val books = listOf(
            Book(id = 1, title = "THE GREAT GATSBY", comments = "Classic story", tags = emptyList()),
            Book(id = 2, title = "Android Programming Guide", comments = "Learn Kotlin and software", tags = emptyList())
        )
        val normRes = pm.runLibraryPlugin("builtin.tool.title_normalizer", books) { updated.add(it) }
        assertTrue(normRes.success)
        assertEquals("The Great Gatsby", updated.first().title)

        updated.clear()
        val tagRes = pm.runLibraryPlugin("builtin.tool.auto_tagger", books) { updated.add(it) }
        assertTrue(tagRes.success)
        assertTrue(updated.first().tags.contains("Technology"))
        assertTrue(updated.first().tags.contains("Guide"))

        // Inspect desktop Calibre plugin zip
        val desktopZip = File(tempFolder.root, "desktop_plugin.zip")
        ZipOutputStream(FileOutputStream(desktopZip)).use { zip ->
            zip.putNextEntry(ZipEntry("plugin-import-name-demo_tool.txt")); zip.closeEntry()
            zip.putNextEntry(ZipEntry("__init__.py"))
            zip.write("""
                from calibre.customize import InterfaceActionBase
                class DemoPlugin(InterfaceActionBase):
                    name = 'Demo Desktop Tool'
                    description = 'Uses PyQt UI'
                    author = 'Tester'
                    version = (2, 1, 0)
            """.trimIndent().toByteArray())
            zip.closeEntry()
        }
        val inspectedDesktop = pm.installZipPlugin(desktopZip)
        assertEquals("Demo Desktop Tool", inspectedDesktop.name)
        assertEquals("2.1.0", inspectedDesktop.version)
        assertEquals(PluginCategory.INTERFACE_ACTION, inspectedDesktop.category)
        assertEquals(CompatibilityStatus.DESKTOP_PYTHON_QT_ONLY, inspectedDesktop.compatibility)
        assertFalse(inspectedDesktop.enabled)

        // Inspect native Calibre Android plugin zip
        val androidZip = File(tempFolder.root, "android_plugin.zip")
        ZipOutputStream(FileOutputStream(androidZip)).use { zip ->
            zip.putNextEntry(ZipEntry("calibre-android.json"))
            zip.write("""{"id":"my_tool","name":"Android Helper","description":"Native plugin","author":"Dev","version":"1.2.0","category":"INTERFACE_ACTION"}""".toByteArray())
            zip.closeEntry()
        }
        val inspectedAndroid = pm.installZipPlugin(androidZip)
        assertEquals("Android Helper", inspectedAndroid.name)
        assertEquals(CompatibilityStatus.NATIVE_ANDROID, inspectedAndroid.compatibility)
        assertTrue(inspectedAndroid.enabled)
    }

    @Test
    fun libraryTools_findsDuplicatesGeneratesCatalogsAndBackups() {
        val books = listOf(
            Book(id = 1, title = "Dune", authors = listOf("Frank Herbert"), identifiers = mapOf("isbn" to "9780441172719")),
            Book(id = 2, title = "Dune!", authors = listOf("Frank Herbert"), identifiers = mapOf("isbn" to "978-0441172719"))
        )
        val dupes = LibraryTools.findDuplicates(books)
        assertTrue(dupes.isNotEmpty())

        listOf("CSV", "JSON", "HTML", "EPUB").forEach { fmt ->
            val out = File(tempFolder.root, "cat.${fmt.lowercase()}")
            LibraryTools.generateCatalog(books, fmt, out)
            assertTrue(out.exists() && out.length() > 20)
        }

        val libDir = File(tempFolder.root, "lib").apply { mkdirs() }
        File(libDir, "metadata.db").writeText("sqlite-placeholder")
        val backup = File(tempFolder.root, "backup.zip")
        LibraryTools.backupLibraryToZip(libDir, backup)
        assertNotNull(ZipFile(backup).getEntry("metadata.db"))
    }
}
