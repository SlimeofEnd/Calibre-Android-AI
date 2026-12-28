package com.calibre.android.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.calibre.android.core.viewer.BookContentProvider
import com.calibre.android.data.model.Book
import com.calibre.android.data.model.BookBookmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class ReaderTheme(val label: String, val bgHex: String, val fgHex: String, val linkHex: String, val bgColor: Color) {
    LIGHT("Light", "#FFFFFF", "#1F1B16", "#1E5AA8", Color(0xFFFFFFFF)),
    SEPIA("Sepia", "#F5ECDA", "#3C2F21", "#6D3A13", Color(0xFFF5ECDA)),
    DARK("Dark", "#1E1B18", "#EAE0D0", "#8CBAD9", Color(0xFF1E1B18)),
    AMOLED("Black", "#000000", "#DCD6CC", "#90C8E8", Color(0xFF000000))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    book: Book,
    format: String,
    sourceFile: File,
    initialChapterIndex: Int,
    bookmarks: List<BookBookmark>,
    onBack: () -> Unit,
    onProgressChange: (String, Float) -> Unit,
    onAddBookmark: (BookBookmark) -> Unit
) {
    var loadedBook by remember { mutableStateOf<BookContentProvider.LoadedBook?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var chapterIndex by remember { mutableIntStateOf(initialChapterIndex) }
    var theme by remember { mutableStateOf(ReaderTheme.SEPIA) }
    var fontSizePx by remember { mutableIntStateOf(18) }
    var lineHeight by remember { mutableFloatStateOf(1.65f) }
    var marginPx by remember { mutableIntStateOf(18) }
    var serifFont by remember { mutableStateOf(true) }

    var showTocSheet by remember { mutableStateOf(false) }
    var showStyleSheet by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var searchTerm by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(sourceFile.absolutePath, format) {
        withContext(Dispatchers.IO) {
            runCatching { BookContentProvider.load(sourceFile, format, book.title) }
                .onSuccess { loaded ->
                    loadedBook = loaded
                    val maxIdx = maxOf(0, (if (loaded.isComic) loaded.comicPageEntries.size else loaded.chapters.size) - 1)
                    chapterIndex = initialChapterIndex.coerceIn(0, maxIdx)
                }
                .onFailure { loadError = it.message ?: "Failed to open book" }
        }
    }

    val totalUnits = when {
        loadedBook?.isComic == true -> loadedBook!!.comicPageEntries.size
        loadedBook?.isPdf == true -> 1
        else -> loadedBook?.chapters?.size ?: 1
    }.coerceAtLeast(1)

    LaunchedEffect(chapterIndex, totalUnits) {
        if (loadedBook != null && !loadedBook!!.isPdf) {
            val frac = (chapterIndex + 1).toFloat() / totalUnits.toFloat()
            onProgressChange(chapterIndex.toString(), frac.coerceIn(0f, 1f))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        val subtitle = loadedBook?.let { lb ->
                            when {
                                lb.isPdf -> "PDF Reader"
                                lb.isComic -> "Page ${chapterIndex + 1} / $totalUnits"
                                else -> lb.chapters.getOrNull(chapterIndex)?.title ?: "Section ${chapterIndex + 1} / $totalUnits"
                            }
                        } ?: "Loading..."
                        Text(subtitle, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    if (loadedBook != null && !loadedBook!!.isPdf) {
                        IconButton(onClick = { showTocSheet = true }) { Icon(Icons.AutoMirrored.Filled.FormatListBulleted, "TOC & Bookmarks") }
                        if (!loadedBook!!.isComic) {
                            IconButton(onClick = { showSearchDialog = true }) { Icon(Icons.Default.Search, "Find in book") }
                            IconButton(onClick = { showStyleSheet = true }) { Icon(Icons.Default.TextFields, "Typography") }
                        }
                        IconButton(onClick = { showBookmarkDialog = true }) { Icon(Icons.Default.BookmarkAdd, "Bookmark") }
                    }
                }
            )
        },
        bottomBar = {
            if (loadedBook != null && !loadedBook!!.isPdf && totalUnits > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (chapterIndex > 0) chapterIndex-- },
                        enabled = chapterIndex > 0
                    ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous") }
                    Slider(
                        value = chapterIndex.toFloat(),
                        onValueChange = { chapterIndex = it.toInt() },
                        valueRange = 0f..(totalUnits - 1).toFloat(),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${chapterIndex + 1}/$totalUnits",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    IconButton(
                        onClick = { if (chapterIndex < totalUnits - 1) chapterIndex++ },
                        enabled = chapterIndex < totalUnits - 1
                    ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next") }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(theme.bgColor)
        ) {
            when {
                loadError != null -> Text(
                    "Error opening book: $loadError",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                loadedBook == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                loadedBook!!.isPdf -> PdfViewerPane(sourceFile, onPageChange = { idx, total ->
                    onProgressChange(idx.toString(), (idx + 1).toFloat() / total.coerceAtLeast(1))
                })
                loadedBook!!.isComic -> ComicViewerPane(
                    file = sourceFile,
                    entryName = loadedBook!!.comicPageEntries.getOrNull(chapterIndex).orEmpty()
                )
                else -> {
                    val chapter = loadedBook!!.chapters.getOrNull(chapterIndex)
                    if (chapter != null) {
                        val fontCss = if (serifFont) "Georgia, serif" else "sans-serif"
                        val fullHtml = """<!DOCTYPE html><html><head><meta charset="utf-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1"/>
<style>
  body {
    background: ${theme.bgHex};
    color: ${theme.fgHex};
    font-family: $fontCss;
    font-size: ${fontSizePx}px;
    line-height: $lineHeight;
    padding: 12px ${marginPx}px 48px ${marginPx}px;
    word-wrap: break-word;
  }
  a { color: ${theme.linkHex}; }
  img { max-width: 100%; height: auto; display: block; margin: 12px auto; }
  blockquote { border-left: 3px solid ${theme.linkHex}; padding-left: 12px; margin-left: 4px; opacity: 0.9; }
  pre, code { font-family: monospace; font-size: 0.88em; background: rgba(128,128,128,0.14); padding: 2px 4px; border-radius: 4px; }
  pre { padding: 10px; overflow-x: auto; white-space: pre-wrap; }
</style></head><body>${chapter.htmlContent}</body></html>"""

                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = false
                                    settings.builtInZoomControls = false
                                    settings.allowFileAccess = false
                                    webViewClient = WebViewClient()
                                    webViewRef = this
                                }
                            },
                            update = { wv ->
                                webViewRef = wv
                                wv.setBackgroundColor(android.graphics.Color.parseColor(theme.bgHex))
                                wv.loadDataWithBaseURL("https://local.calibre/", fullHtml, "text/html", "UTF-8", null)
                            }
                        )
                    }
                }
            }
        }
    }

    if (showTocSheet && loadedBook != null) {
        ModalBottomSheet(onDismissRequest = { showTocSheet = false }) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Table of Contents", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    if (loadedBook!!.isComic) {
                        itemsIndexed(loadedBook!!.comicPageEntries) { idx, name ->
                            Text(
                                "Page ${idx + 1}: ${name.substringAfterLast('/')}",
                                fontWeight = if (idx == chapterIndex) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    chapterIndex = idx; showTocSheet = false
                                }.padding(vertical = 10.dp)
                            )
                        }
                    } else {
                        itemsIndexed(loadedBook!!.chapters) { idx, ch ->
                            Text(
                                ch.title,
                                fontWeight = if (idx == chapterIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (idx == chapterIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    chapterIndex = idx; showTocSheet = false
                                }.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
                if (bookmarks.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Bookmarks (${bookmarks.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    bookmarks.take(6).forEach { bm ->
                        Text(
                            "• ${bm.chapterTitle} ${if (bm.notes.isNotBlank()) "— ${bm.notes}" else ""}",
                            modifier = Modifier.fillMaxWidth().clickable {
                                chapterIndex = bm.chapterIndex.coerceIn(0, totalUnits - 1)
                                showTocSheet = false
                            }.padding(vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showStyleSheet) {
        ModalBottomSheet(onDismissRequest = { showStyleSheet = false }) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Reading Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderTheme.entries.forEach { t ->
                        FilterChip(selected = theme == t, onClick = { theme = t }, label = { Text(t.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = serifFont, onClick = { serifFont = true }, label = { Text("Serif") })
                    FilterChip(selected = !serifFont, onClick = { serifFont = false }, label = { Text("Sans-Serif") })
                }
                Text("Font Size: ${fontSizePx}px", style = MaterialTheme.typography.labelMedium)
                Slider(value = fontSizePx.toFloat(), onValueChange = { fontSizePx = it.toInt() }, valueRange = 12f..32f)
                Text("Line Spacing: ${String.format("%.2f", lineHeight)}", style = MaterialTheme.typography.labelMedium)
                Slider(value = lineHeight, onValueChange = { lineHeight = it }, valueRange = 1.2f..2.2f)
                Text("Margins: ${marginPx}px", style = MaterialTheme.typography.labelMedium)
                Slider(value = marginPx.toFloat(), onValueChange = { marginPx = it.toInt() }, valueRange = 6f..48f)
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showSearchDialog) {
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("Find in Chapter") },
            text = {
                OutlinedTextField(
                    value = searchTerm,
                    onValueChange = { searchTerm = it },
                    label = { Text("Search text") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (searchTerm.isNotBlank()) webViewRef?.findAllAsync(searchTerm)
                    showSearchDialog = false
                }) { Text("Find") }
            },
            dismissButton = {
                TextButton(onClick = { webViewRef?.clearMatches(); showSearchDialog = false }) { Text("Clear") }
            }
        )
    }

    if (showBookmarkDialog) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = { Text("Add Bookmark") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Optional note") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val chTitle = loadedBook?.chapters?.getOrNull(chapterIndex)?.title ?: "Page ${chapterIndex + 1}"
                    val frac = (chapterIndex + 1).toFloat() / totalUnits.toFloat()
                    onAddBookmark(
                        BookBookmark(
                            bookId = book.id,
                            format = format,
                            annotId = UUID.randomUUID().toString(),
                            annotType = "bookmark",
                            chapterTitle = chTitle,
                            chapterIndex = chapterIndex,
                            positionFrac = frac,
                            notes = note.trim()
                        )
                    )
                    showBookmarkDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBookmarkDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ComicViewerPane(file: File, entryName: String) {
    var bitmap by remember(entryName) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file, entryName) {
        withContext(Dispatchers.IO) {
            val bytes = BookContentProvider.readCbzPage(file, entryName)
            bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = entryName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } ?: CircularProgressIndicator()
    }
}

@Composable
private fun PdfViewerPane(file: File, onPageChange: (Int, Int) -> Unit) {
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(file.absolutePath) {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val r = PdfRenderer(fd)
        pfd = fd
        renderer = r
        pageCount = r.pageCount
        onDispose {
            runCatching { r.close() }
            runCatching { fd.close() }
        }
    }

    LaunchedEffect(renderer, pageIndex) {
        val r = renderer ?: return@LaunchedEffect
        if (pageIndex !in 0 until r.pageCount) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val page = r.openPage(pageIndex)
            val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            pageBitmap = bmp
        }
        onPageChange(pageIndex, r.pageCount)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF333333)), contentAlignment = Alignment.Center) {
            pageBitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "PDF Page ${pageIndex + 1}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } ?: CircularProgressIndicator()
        }
        if (pageCount > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (pageIndex > 0) pageIndex-- }, enabled = pageIndex > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Prev Page")
                }
                Slider(
                    value = pageIndex.toFloat(),
                    onValueChange = { pageIndex = it.toInt() },
                    valueRange = 0f..(pageCount - 1).toFloat(),
                    modifier = Modifier.weight(1f)
                )
                Text("${pageIndex + 1}/$pageCount", style = MaterialTheme.typography.labelSmall)
                IconButton(onClick = { if (pageIndex < pageCount - 1) pageIndex++ }, enabled = pageIndex < pageCount - 1) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next Page")
                }
            }
        }
    }
}
