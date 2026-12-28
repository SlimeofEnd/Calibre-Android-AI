package com.calibre.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.FileProvider
import com.calibre.android.core.plugins.CalibrePlugin
import com.calibre.android.core.server.CalibreContentServer
import com.calibre.android.core.tools.LibraryTools
import com.calibre.android.data.model.NewsFeedRecord
import com.calibre.android.ui.components.formatFileSize
import com.calibre.android.ui.screens.BookDetailScreen
import com.calibre.android.ui.screens.ConvertScreen
import com.calibre.android.ui.screens.EditMetadataScreen
import com.calibre.android.ui.screens.EditorScreen
import com.calibre.android.ui.screens.LibraryScreen
import com.calibre.android.ui.screens.NewsScreen
import com.calibre.android.ui.screens.PluginsScreen
import com.calibre.android.ui.screens.ReaderScreen
import com.calibre.android.ui.screens.ServerScreen
import com.calibre.android.ui.screens.ToolsScreen
import com.calibre.android.ui.theme.CalibreAndroidTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class MainTab(val label: String, val icon: ImageVector) {
    LIBRARY("Library", Icons.AutoMirrored.Filled.LibraryBooks),
    NEWS("News", Icons.Default.Newspaper),
    SERVER("Server", Icons.Default.Dns),
    PLUGINS("Plugins", Icons.Default.Extension),
    TOOLS("Tools", Icons.Default.Build)
}

private sealed class ActiveScreen {
    data object Tabs : ActiveScreen()
    data class BookDetail(val bookId: Long) : ActiveScreen()
    data class EditMetadata(val bookId: Long) : ActiveScreen()
    data class Reader(val bookId: Long, val format: String) : ActiveScreen()
    data class Convert(val bookId: Long) : ActiveScreen()
    data class Editor(val bookId: Long) : ActiveScreen()
}

class MainActivity : ComponentActivity() {

    private var pendingImportUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.action == Intent.ACTION_VIEW) {
            pendingImportUri = intent.data
        }

        val app = application as CalibreApp

        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkTheme by remember { mutableStateOf(systemDark) }

            LaunchedEffect(Unit) {
                app.libraryRepository.initialize()
                val saved = app.libraryRepository.getPreference("dark_theme", "")
                if (saved == "true") darkTheme = true
                else if (saved == "false") darkTheme = false
            }

            CalibreAndroidTheme(darkTheme = darkTheme) {
                CalibreAndroidRoot(
                    app = app,
                    activity = this,
                    darkTheme = darkTheme,
                    pendingImportUri = pendingImportUri,
                    onConsumeImportUri = { pendingImportUri = null },
                    onToggleDarkTheme = { enabled ->
                        darkTheme = enabled
                        app.libraryRepository.setPreference("dark_theme", enabled.toString())
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            pendingImportUri = intent.data
        }
    }
}

@Composable
private fun CalibreAndroidRoot(
    app: CalibreApp,
    activity: MainActivity,
    darkTheme: Boolean,
    pendingImportUri: Uri?,
    onConsumeImportUri: () -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val repo = app.libraryRepository
    val pluginManager = app.pluginManager

    val books by repo.books.collectAsState()
    val customColumns by repo.customColumns.collectAsState()
    var plugins by remember { mutableStateOf<List<CalibrePlugin>>(pluginManager.getAll()) }
    var customFeeds by remember { mutableStateOf<List<NewsFeedRecord>>(emptyList()) }

    var activeTab by remember { mutableStateOf(MainTab.LIBRARY) }
    var screen by remember { mutableStateOf<ActiveScreen>(ActiveScreen.Tabs) }
    var detailStatusMessage by remember { mutableStateOf<String?>(null) }

    val logoBytes = remember {
        runCatching { activity.assets.open("calibre_logo.png").use { it.readBytes() } }.getOrNull()
    }

    LaunchedEffect(Unit) {
        customFeeds = withContext(Dispatchers.IO) { repo.getCustomNewsFeeds() }
    }

    fun toast(msg: String) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
    }

    // Handle VIEW intent import
    LaunchedEffect(pendingImportUri) {
        pendingImportUri?.let { uri ->
            onConsumeImportUri()
            repo.importBookFromUri(uri)
                .onSuccess { book ->
                    toast("Imported '${book.title}'")
                    val fmt = book.formats.firstOrNull()?.format ?: "EPUB"
                    screen = ActiveScreen.Reader(book.id, fmt)
                }
                .onFailure { toast("Import failed: ${it.message}") }
        }
    }

    val importBookLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                repo.importBookFromUri(uri)
                    .onSuccess { book -> toast("Added '${book.title}' to library") }
                    .onFailure { toast("Import failed: ${it.message}") }
            }
        }
    }

    val importPluginLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val pluginsDir = File(activity.filesDir, "plugins").apply { mkdirs() }
                    val dest = File(pluginsDir, "plugin_${System.currentTimeMillis()}.zip")
                    withContext(Dispatchers.IO) {
                        activity.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(dest).use { out -> input.copyTo(out) }
                        } ?: error("Cannot read plugin archive")
                        pluginManager.installZipPlugin(dest)
                    }
                }.onSuccess { installed ->
                    plugins = pluginManager.getAll()
                    toast("Installed plugin: ${installed.name} (${installed.compatibility.label})")
                }.onFailure {
                    toast("Plugin install failed: ${it.message}")
                }
            }
        }
    }

    fun shareFile(file: File, mimeType: String, title: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, title))
        }.onFailure { toast("Share failed: ${it.message}") }
    }

    when (val current = screen) {
        is ActiveScreen.Tabs -> {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) }
                            )
                        }
                    }
                }
            ) { padding ->
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    when (activeTab) {
                        MainTab.LIBRARY -> LibraryScreen(
                            books = books,
                            coverFileProvider = { repo.getBookCoverFile(it) },
                            onBookClick = { book ->
                                detailStatusMessage = null
                                screen = ActiveScreen.BookDetail(book.id)
                            },
                            onImportBook = {
                                importBookLauncher.launch(arrayOf("*/*"))
                            }
                        )
                        MainTab.NEWS -> NewsScreen(
                            customFeeds = customFeeds,
                            cacheDir = activity.cacheDir,
                            logoBytes = logoBytes,
                            onSaveCustomFeed = { feed ->
                                repo.saveNewsFeed(feed)
                                customFeeds = repo.getCustomNewsFeeds()
                                toast("Added recipe '${feed.title}'")
                            },
                            onDeleteCustomFeed = { title ->
                                repo.deleteNewsFeed(title)
                                customFeeds = repo.getCustomNewsFeeds()
                            },
                            onAddPeriodicalEpub = { file, name ->
                                repo.addBookFromFile(file, name)
                                toast("Periodical saved to Library!")
                            }
                        )
                        MainTab.SERVER -> ServerScreen(
                            cacheDir = activity.cacheDir,
                            onAddDownloadedBook = { file, name ->
                                repo.addBookFromFile(file, name)
                            }
                        )
                        MainTab.PLUGINS -> PluginsScreen(
                            plugins = plugins,
                            onTogglePlugin = { id, enabled ->
                                pluginManager.togglePlugin(id, enabled)
                                plugins = pluginManager.getAll()
                            },
                            onRunPlugin = { id ->
                                val result = pluginManager.runLibraryPlugin(id, books) { updated ->
                                    scope.launch { repo.updateBook(updated) }
                                }
                                result
                            },
                            onImportPluginZip = {
                                importPluginLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                            },
                            onRemovePlugin = { id ->
                                pluginManager.removePlugin(id)
                                plugins = pluginManager.getAll()
                            }
                        )
                        MainTab.TOOLS -> ToolsScreen(
                            stats = remember(books) { repo.getLibraryStats() },
                            libraryPath = repo.libraryDir.absolutePath,
                            customColumns = customColumns,
                            darkThemeEnabled = darkTheme,
                            onToggleDarkTheme = onToggleDarkTheme,
                            onCheckLibrary = {
                                withContext(Dispatchers.IO) {
                                    val report = LibraryTools.checkLibrary(
                                        books = books,
                                        bookDirProvider = { repo.getBookDir(it) },
                                        formatFileProvider = { b, f -> repo.getBookFormatFile(b, f) }
                                    )
                                    buildString {
                                        appendLine("Checked ${report.totalChecked} book(s). Healthy: ${report.healthyBooks}.")
                                        if (report.isClean) appendLine("✓ Library is completely healthy!")
                                        if (report.missingFiles.isNotEmpty()) appendLine("Missing format files:\n- " + report.missingFiles.joinToString("\n- "))
                                        if (report.missingCovers.isNotEmpty()) appendLine("Missing covers:\n- " + report.missingCovers.joinToString("\n- "))
                                        if (report.missingOpf.isNotEmpty()) appendLine("Missing metadata.opf:\n- " + report.missingOpf.joinToString("\n- "))
                                    }
                                }
                            },
                            onFindDuplicates = {
                                val groups = LibraryTools.findDuplicates(books)
                                if (groups.isEmpty()) "✓ No duplicate books found!"
                                else groups.joinToString("\n\n") { g ->
                                    "${g.reason}:\n" + g.books.joinToString("\n") { "  • #${it.id} ${it.title} — ${it.authorsDisplay}" }
                                }
                            },
                            onPolishAll = {
                                withContext(Dispatchers.IO) {
                                    val logs = mutableListOf<String>()
                                    books.forEach { b ->
                                        val epub = repo.getBookFormatFile(b, "EPUB")
                                        if (epub != null && epub.exists()) {
                                            logs.add(LibraryTools.polishEpub(b, epub, repo.getBookCoverFile(b)))
                                        }
                                    }
                                    if (logs.isEmpty()) "No EPUB books to polish."
                                    else logs.joinToString("\n")
                                }
                            },
                            onGenerateCatalog = { format ->
                                withContext(Dispatchers.IO) {
                                    val outDir = File(activity.filesDir, "exports").apply { mkdirs() }
                                    val outFile = File(outDir, "calibre_catalog.${format.lowercase()}")
                                    LibraryTools.generateCatalog(books, format, outFile)
                                    withContext(Dispatchers.Main) {
                                        shareFile(outFile, CalibreContentServer.formatToMime(format), "Export Catalog ($format)")
                                    }
                                    "Generated ${outFile.name} (${formatFileSize(outFile.length())}) and opened share sheet."
                                }
                            },
                            onBackupLibrary = {
                                withContext(Dispatchers.IO) {
                                    val outDir = File(activity.filesDir, "exports").apply { mkdirs() }
                                    val outZip = File(outDir, "calibre_library_backup.zip")
                                    LibraryTools.backupLibraryToZip(repo.libraryDir, outZip)
                                    withContext(Dispatchers.Main) {
                                        shareFile(outZip, "application/zip", "Backup Calibre Library")
                                    }
                                    "Backed up metadata.db & ${books.size} book(s) to ${outZip.name} (${formatFileSize(outZip.length())})."
                                }
                            },
                            onAddCustomColumn = { label, name, datatype ->
                                scope.launch { repo.addCustomColumn(label, name, datatype, false) }
                                toast("Added custom column '#$label'")
                            }
                        )
                    }
                }
            }
        }

        is ActiveScreen.BookDetail -> {
            val book = books.firstOrNull { it.id == current.bookId }
            if (book == null) {
                screen = ActiveScreen.Tabs
            } else {
                val bookmarks = remember(book.id, screen) { repo.getBookmarks(book.id) }
                BookDetailScreen(
                    book = book,
                    coverFile = repo.getBookCoverFile(book),
                    bookmarks = bookmarks,
                    statusMessage = detailStatusMessage,
                    onBack = { screen = ActiveScreen.Tabs },
                    onRead = { fmt -> screen = ActiveScreen.Reader(book.id, fmt) },
                    onEditMetadata = { screen = ActiveScreen.EditMetadata(book.id) },
                    onConvert = { screen = ActiveScreen.Convert(book.id) },
                    onEditEpub = { screen = ActiveScreen.Editor(book.id) },
                    onPolish = {
                        scope.launch {
                            val epub = repo.getBookFormatFile(book, "EPUB")
                            if (epub != null && epub.exists()) {
                                val msg = withContext(Dispatchers.IO) {
                                    LibraryTools.polishEpub(book, epub, repo.getBookCoverFile(book))
                                }
                                detailStatusMessage = "✓ $msg"
                            } else {
                                detailStatusMessage = "No EPUB file found to polish."
                            }
                        }
                    },
                    onShare = { fmt ->
                        val f = repo.getBookFormatFile(book, fmt)
                        if (f != null && f.exists()) {
                            shareFile(f, CalibreContentServer.formatToMime(fmt), "Export ${book.title}")
                        } else toast("File not found for $fmt")
                    },
                    onDelete = {
                        scope.launch {
                            repo.deleteBook(book.id)
                            screen = ActiveScreen.Tabs
                            toast("Deleted '${book.title}'")
                        }
                    }
                )
            }
        }

        is ActiveScreen.EditMetadata -> {
            val book = books.firstOrNull { it.id == current.bookId }
            if (book == null) {
                screen = ActiveScreen.Tabs
            } else {
                EditMetadataScreen(
                    book = book,
                    onBack = { screen = ActiveScreen.BookDetail(book.id) },
                    onSave = { updated, coverBytes ->
                        scope.launch {
                            repo.updateBook(updated, coverBytes)
                            detailStatusMessage = "✓ Metadata & metadata.opf updated."
                            screen = ActiveScreen.BookDetail(book.id)
                        }
                    }
                )
            }
        }

        is ActiveScreen.Reader -> {
            val book = books.firstOrNull { it.id == current.bookId }
            val file = book?.let { repo.getBookFormatFile(it, current.format) }
            if (book == null || file == null || !file.exists()) {
                screen = ActiveScreen.Tabs
            } else {
                val savedPos = remember(book.id, current.format) {
                    repo.getReadingPosition(book.id, current.format)?.first?.toIntOrNull() ?: 0
                }
                var bookmarks by remember(book.id) { mutableStateOf(repo.getBookmarks(book.id)) }
                ReaderScreen(
                    book = book,
                    format = current.format,
                    sourceFile = file,
                    initialChapterIndex = savedPos,
                    bookmarks = bookmarks,
                    onBack = { screen = ActiveScreen.BookDetail(book.id) },
                    onProgressChange = { cfi, frac ->
                        repo.saveReadingPosition(book.id, current.format, cfi, frac)
                    },
                    onAddBookmark = { bm ->
                        repo.saveBookmark(bm)
                        bookmarks = repo.getBookmarks(book.id)
                        toast("Bookmark saved")
                    }
                )
            }
        }

        is ActiveScreen.Convert -> {
            val book = books.firstOrNull { it.id == current.bookId }
            if (book == null) {
                screen = ActiveScreen.Tabs
            } else {
                ConvertScreen(
                    book = book,
                    formatFileProvider = { b, fmt -> repo.getBookFormatFile(b, fmt) },
                    coverFile = repo.getBookCoverFile(book),
                    cacheDir = activity.cacheDir,
                    onBack = { screen = ActiveScreen.BookDetail(book.id) },
                    onConverted = { outFmt, outFile ->
                        repo.saveConvertedFormat(book.id, outFmt, outFile)
                    }
                )
            }
        }

        is ActiveScreen.Editor -> {
            val book = books.firstOrNull { it.id == current.bookId }
            val epubFile = book?.let { repo.getBookFormatFile(it, "EPUB") }
            if (book == null || epubFile == null || !epubFile.exists()) {
                screen = ActiveScreen.Tabs
            } else {
                EditorScreen(
                    book = book,
                    epubFile = epubFile,
                    onBack = { screen = ActiveScreen.BookDetail(book.id) },
                    onSaved = {
                        scope.launch {
                            repo.refresh()
                            toast("EPUB saved!")
                        }
                    }
                )
            }
        }
    }
}
