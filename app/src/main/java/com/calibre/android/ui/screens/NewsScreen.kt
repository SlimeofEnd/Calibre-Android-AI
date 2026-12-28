package com.calibre.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calibre.android.core.news.NewsRecipeEngine
import com.calibre.android.data.model.NewsFeedRecord
import com.calibre.android.ui.components.CalibreLogo
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(
    customFeeds: List<NewsFeedRecord>,
    cacheDir: File,
    logoBytes: ByteArray?,
    onSaveCustomFeed: (NewsFeedRecord) -> Unit,
    onDeleteCustomFeed: (String) -> Unit,
    onAddPeriodicalEpub: suspend (File, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var showAddDialog by remember { mutableStateOf(false) }
    var fetchingId by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val allRecipes = remember(customFeeds) { NewsRecipeEngine.BUILTIN_RECIPES + customFeeds }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CalibreLogo(size = 28.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Fetch News", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Compile RSS/Atom recipes into EPUB", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, "Add custom feed")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            statusMessage?.let { msg ->
                item {
                    Card(shape = RoundedCornerShape(10.dp)) {
                        Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            items(allRecipes, key = { "${it.isBuiltin}_${it.title}_${it.url}" }) { recipe ->
                val busy = fetchingId == recipe.url
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(recipe.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "${recipe.category} · ${if (recipe.isBuiltin) "Built-in Recipe" else "Custom Feed"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (!recipe.isBuiltin) {
                                IconButton(onClick = { onDeleteCustomFeed(recipe.title) }) {
                                    Icon(Icons.Default.Delete, "Delete recipe")
                                }
                            }
                        }
                        if (recipe.description.isNotBlank()) {
                            Text(recipe.description, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            recipe.url,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Button(
                            onClick = {
                                fetchingId = recipe.url
                                statusMessage = "Fetching '${recipe.title}'..."
                                scope.launch {
                                    val out = File(cacheDir, "news_${System.currentTimeMillis()}.epub")
                                    NewsRecipeEngine.fetchAndBuildEpub(recipe, out, logoBytes)
                                        .onSuccess { res ->
                                            onAddPeriodicalEpub(res.epubFile, "${res.issueTitle}.epub")
                                            res.epubFile.delete()
                                            statusMessage = "✓ Added '${res.issueTitle}' (${res.articleCount} articles) to your library!"
                                        }
                                        .onFailure { err ->
                                            statusMessage = "Failed to fetch ${recipe.title}: ${err.message}"
                                        }
                                    fetchingId = null
                                }
                            },
                            enabled = !busy
                        ) {
                            if (busy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (busy) "Compiling EPUB..." else "Fetch Issue to Library")
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        var category by remember { mutableStateOf("Custom") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add News Recipe (RSS / Atom)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Recipe Title") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("RSS / Atom Feed URL") }, singleLine = true)
                    OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (title.isNotBlank() && url.startsWith("http")) {
                            onSaveCustomFeed(
                                NewsFeedRecord(
                                    title = title.trim(),
                                    url = url.trim(),
                                    category = category.trim().ifEmpty { "Custom" },
                                    description = "Custom RSS/Atom feed",
                                    isBuiltin = false
                                )
                            )
                            showAddDialog = false
                        }
                    }
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}
