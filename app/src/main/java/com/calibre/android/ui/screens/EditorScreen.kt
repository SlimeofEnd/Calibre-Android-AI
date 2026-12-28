package com.calibre.android.ui.screens

import android.webkit.WebView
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.calibre.android.core.editor.EpubEditorEngine
import com.calibre.android.data.model.Book
import com.calibre.android.ui.components.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    book: Book,
    epubFile: File,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pkg by remember { mutableStateOf<EpubEditorEngine.EpubPackage?>(null) }
    var selectedPath by remember { mutableStateOf<String?>(null) }
    var editorText by remember { mutableStateOf("") }
    var showPreview by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Loading EPUB package...") }
    var issues by remember { mutableStateOf<List<EpubEditorEngine.ValidationIssue>?>(null) }

    LaunchedEffect(epubFile.absolutePath) {
        withContext(Dispatchers.IO) {
            runCatching { EpubEditorEngine.open(epubFile) }
                .onSuccess { opened ->
                    pkg = opened
                    val firstEditable = opened.entries.firstOrNull { it.isText && it.category == "Text" }
                        ?: opened.entries.firstOrNull { it.isText }
                    selectedPath = firstEditable?.path
                    editorText = firstEditable?.textContent.orEmpty()
                    statusText = "${opened.entries.size} files in package"
                }
                .onFailure { statusText = "Error: ${it.message}" }
        }
    }

    fun commitCurrentText() {
        val current = selectedPath ?: return
        val p = pkg ?: return
        if (p.getEntry(current)?.isText == true) {
            p.updateText(current, editorText)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("EPUB Editor", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(selectedPath ?: book.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    IconButton(onClick = {
                        val path = selectedPath ?: return@IconButton
                        editorText = EpubEditorEngine.beautify(path, editorText)
                        statusText = "Beautified $path"
                    }) { Icon(Icons.Default.AutoFixHigh, "Beautify") }
                    IconButton(onClick = { showPreview = !showPreview }) { Icon(Icons.Default.Visibility, "Preview") }
                    IconButton(onClick = {
                        commitCurrentText()
                        pkg?.let { issues = EpubEditorEngine.checkBook(it) }
                    }) { Icon(Icons.Default.CheckCircle, "Check Book") }
                    IconButton(onClick = {
                        commitCurrentText()
                        val p = pkg ?: return@IconButton
                        scope.launch {
                            withContext(Dispatchers.IO) { EpubEditorEngine.save(p, epubFile) }
                            statusText = "Saved & repackaged EPUB!"
                            onSaved()
                        }
                    }) { Icon(Icons.Default.Save, "Save EPUB") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(statusText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)

            val opened = pkg
            if (opened != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !showPreview, onClick = { showPreview = false }, label = { Text("Code") })
                    FilterChip(selected = showPreview, onClick = { showPreview = true }, label = { Text("Live Preview") })
                }

                // Compact package entry picker
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                ) {
                    items(opened.entries) { entry ->
                        val active = entry.path == selectedPath
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clickable {
                                    commitCurrentText()
                                    selectedPath = entry.path
                                    editorText = entry.textContent
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    entry.path,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${entry.category} · ${formatFileSize(entry.sizeBytes.toLong())}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (showPreview && selectedPath?.let { it.endsWith(".xhtml") || it.endsWith(".html") } == true) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx -> WebView(ctx) },
                            update = { wv ->
                                wv.loadDataWithBaseURL("https://preview.calibre/", editorText, "text/html", "UTF-8", null)
                            }
                        )
                    } else if (selectedPath != null && opened.getEntry(selectedPath!!)?.isText == true) {
                        OutlinedTextField(
                            value = editorText,
                            onValueChange = { editorText = it },
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            "Binary entry selected (${selectedPath.orEmpty()}). Pick an XHTML, CSS, OPF, or NCX file to edit.",
                            modifier = Modifier.align(Alignment.Center).padding(16.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    issues?.let { list ->
        AlertDialog(
            onDismissRequest = { issues = null },
            title = { Text("Check Book Report (${list.size})") },
            text = {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(list) { issue ->
                        Text(
                            "[${issue.severity}] ${issue.path}: ${issue.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = when (issue.severity) {
                                EpubEditorEngine.ValidationIssue.Severity.ERROR -> MaterialTheme.colorScheme.error
                                EpubEditorEngine.ValidationIssue.Severity.WARNING -> MaterialTheme.colorScheme.tertiary
                                EpubEditorEngine.ValidationIssue.Severity.INFO -> MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { issues = null }) { Text("Close") } }
        )
    }
}
