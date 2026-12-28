package com.calibre.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calibre.android.core.metadata.MetadataFetcher
import com.calibre.android.data.model.Book
import com.calibre.android.ui.theme.CalibreGold
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditMetadataScreen(
    book: Book,
    onBack: () -> Unit,
    onSave: (Book, ByteArray?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(book.title) }
    var authors by remember { mutableStateOf(book.authors.joinToString(", ")) }
    var series by remember { mutableStateOf(book.series.orEmpty()) }
    var seriesIndex by remember { mutableStateOf(book.seriesIndex.toString()) }
    var tags by remember { mutableStateOf(book.tags.joinToString(", ")) }
    var publisher by remember { mutableStateOf(book.publisher.orEmpty()) }
    var pubDate by remember { mutableStateOf(book.pubDate) }
    var language by remember { mutableStateOf(book.language) }
    var isbn by remember { mutableStateOf(book.isbn.orEmpty()) }
    var comments by remember { mutableStateOf(book.comments) }
    var stars by remember { mutableIntStateOf(book.starRating) }

    var isFetching by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<MetadataFetcher.MetadataCandidate>>(emptyList()) }
    var downloadedCover by remember { mutableStateOf<ByteArray?>(null) }

    fun saveNow() {
        val ids = book.identifiers.toMutableMap()
        if (isbn.isNotBlank()) ids["isbn"] = isbn.trim() else ids.remove("isbn")
        val updated = book.copy(
            title = title.trim().ifEmpty { book.title },
            authors = authors.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Unknown") },
            series = series.trim().ifEmpty { null },
            seriesIndex = seriesIndex.toDoubleOrNull() ?: 1.0,
            tags = tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            publisher = publisher.trim().ifEmpty { null },
            pubDate = pubDate.trim(),
            language = language.trim().ifEmpty { "eng" },
            rating = (stars * 2).coerceIn(0, 10),
            comments = comments.trim(),
            identifiers = ids
        )
        onSave(updated, downloadedCover)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit Metadata") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = ::saveNow) {
                        Icon(Icons.Default.Save, "Save metadata")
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Online metadata fetch section
            FilledTonalButton(
                onClick = {
                    isFetching = true
                    fetchError = null
                    scope.launch {
                        val results = MetadataFetcher.search(title, authors.substringBefore(",").trim(), isbn.ifBlank { null })
                        isFetching = false
                        candidates = results
                        if (results.isEmpty()) fetchError = "No online matches found (check internet or ISBN/title)."
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isFetching
            ) {
                if (isFetching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.CloudDownload, null)
                }
                Spacer(Modifier.width(8.dp))
                Text("Fetch Metadata & Cover (OpenLibrary / Google Books)")
            }

            fetchError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            if (candidates.isNotEmpty()) {
                Text("Tap a match to apply:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                candidates.forEach { c ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                title = c.title
                                authors = c.authors.joinToString(", ")
                                c.publisher?.let { publisher = it }
                                if (c.pubDate.isNotBlank()) pubDate = c.pubDate
                                if (c.description.isNotBlank()) comments = c.description
                                if (c.tags.isNotEmpty()) tags = c.tags.joinToString(", ")
                                c.isbn?.let { isbn = it }
                                if (c.rating > 0) stars = (c.rating / 2).coerceIn(0, 5)
                                language = c.language
                                c.coverUrl?.let { url ->
                                    scope.launch { downloadedCover = MetadataFetcher.downloadCover(url) }
                                }
                                candidates = emptyList()
                            },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("[${c.source}] ${c.title}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${c.authors.joinToString(", ")} ${if (c.pubDate.isNotBlank()) "• ${c.pubDate.take(4)}" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (downloadedCover != null) {
                Text("✓ New cover art downloaded and ready to save.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }

            OutlinedTextField(title, { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(authors, { authors = it }, label = { Text("Authors (comma-separated)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(series, { series = it }, label = { Text("Series") }, modifier = Modifier.weight(1.7f), singleLine = true)
                OutlinedTextField(seriesIndex, { seriesIndex = it }, label = { Text("Index") }, modifier = Modifier.weight(0.7f), singleLine = true)
            }
            OutlinedTextField(tags, { tags = it }, label = { Text("Tags (comma-separated)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(publisher, { publisher = it }, label = { Text("Publisher") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(language, { language = it }, label = { Text("Language") }, modifier = Modifier.weight(0.6f), singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pubDate, { pubDate = it }, label = { Text("Published Date") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(isbn, { isbn = it }, label = { Text("ISBN") }, modifier = Modifier.weight(1f), singleLine = true)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Rating:", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                for (i in 1..5) {
                    IconButton(onClick = { stars = if (stars == i) 0 else i }) {
                        Icon(
                            if (i <= stars) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = "Rate $i",
                            tint = if (i <= stars) CalibreGold else MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            OutlinedTextField(
                value = comments,
                onValueChange = { comments = it },
                label = { Text("Comments / Description") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
            )

            Button(onClick = ::saveNow, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Save, null)
                Spacer(Modifier.width(8.dp))
                Text("Save Metadata & Update metadata.opf")
            }
        }
    }
}
