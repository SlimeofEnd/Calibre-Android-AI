package com.calibre.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calibre.android.data.model.Book
import com.calibre.android.data.model.BookBookmark
import com.calibre.android.ui.components.BookCoverView
import com.calibre.android.ui.components.FormatBadge
import com.calibre.android.ui.components.StarRatingBar
import com.calibre.android.ui.components.formatFileSize
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreen(
    book: Book,
    coverFile: File,
    bookmarks: List<BookBookmark>,
    statusMessage: String?,
    onBack: () -> Unit,
    onRead: (String) -> Unit,
    onEditMetadata: () -> Unit,
    onConvert: () -> Unit,
    onEditEpub: () -> Unit,
    onPolish: () -> Unit,
    onShare: (String) -> Unit,
    onDelete: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val hasEpub = book.formats.any { it.format.equals("EPUB", true) }
    val primaryFormat = book.formats.firstOrNull { it.format.equals("EPUB", true) }?.format
        ?: book.formats.firstOrNull()?.format ?: "EPUB"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Book Details", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { onShare(primaryFormat) }) {
                        Icon(Icons.Default.Share, contentDescription = "Share")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!statusMessage.isNullOrBlank()) {
                Card(shape = RoundedCornerShape(10.dp)) {
                    Text(
                        statusMessage,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                BookCoverView(
                    book = book,
                    coverFile = coverFile,
                    modifier = Modifier
                        .width(120.dp)
                        .height(176.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        book.authorsDisplay,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    book.series?.let {
                        Text(
                            "Series: $it #${book.seriesIndex}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (book.starRating > 0) StarRatingBar(book.starRating, size = 18.dp)
                    book.publisher?.let {
                        Text("Publisher: $it", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Language: ${book.language.uppercase()}", style = MaterialTheme.typography.bodySmall)
                    if (book.readingProgress > 0f) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Progress: ${(book.readingProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                        LinearProgressIndicator(
                            progress = { book.readingProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Primary actions
            Button(
                onClick = { onRead(primaryFormat) },
                modifier = Modifier.fillMaxWidth(),
                enabled = book.formats.isNotEmpty()
            ) {
                Icon(Icons.Default.Book, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (book.readingProgress > 0.01f) "Continue Reading ($primaryFormat)" else "Read ($primaryFormat)")
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(onClick = onEditMetadata) {
                    Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Metadata")
                }
                FilledTonalButton(onClick = onConvert, enabled = book.formats.isNotEmpty()) {
                    Icon(Icons.Default.Transform, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Convert")
                }
                if (hasEpub) {
                    FilledTonalButton(onClick = onEditEpub) {
                        Icon(Icons.Default.Code, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit EPUB")
                    }
                    OutlinedButton(onClick = onPolish) {
                        Icon(Icons.Default.AutoFixHigh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Polish")
                    }
                }
            }

            // Formats
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Available Formats", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    book.formats.forEach { fmt ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FormatBadge(fmt.format)
                                Spacer(Modifier.width(10.dp))
                                Text(formatFileSize(fmt.uncompressedSize), style = MaterialTheme.typography.bodySmall)
                            }
                            Row {
                                TextButton(onClick = { onRead(fmt.format) }) { Text("Open") }
                                TextButton(onClick = { onShare(fmt.format) }) { Text("Export") }
                            }
                        }
                    }
                }
            }

            if (book.tags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Tags", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        book.tags.forEach { tag ->
                            AssistChip(onClick = {}, label = { Text(tag) })
                        }
                    }
                }
            }

            if (book.comments.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Description", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(book.comments, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (book.identifiers.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Identifiers", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        book.identifiers.forEach { (k, v) ->
                            Text("${k.uppercase()}: $v", style = MaterialTheme.typography.bodySmall)
                        }
                        if (book.uuid.isNotBlank()) {
                            Text("UUID: ${book.uuid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bookmark, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Bookmarks & Notes (${bookmarks.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        bookmarks.forEach { bm ->
                            Text(
                                "• ${bm.chapterTitle} (${(bm.positionFrac * 100).toInt()}%) ${if (bm.notes.isNotBlank()) "— ${bm.notes}" else ""}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Book?") },
            text = { Text("Remove '${book.title}' and all its format files from your Calibre library?") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}
