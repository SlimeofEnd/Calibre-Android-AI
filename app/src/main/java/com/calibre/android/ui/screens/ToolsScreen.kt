package com.calibre.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import com.calibre.android.data.model.CustomColumnDef
import com.calibre.android.data.model.LibraryStats
import com.calibre.android.ui.components.CalibreLogo
import com.calibre.android.ui.components.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ToolsScreen(
    stats: LibraryStats,
    libraryPath: String,
    customColumns: List<CustomColumnDef>,
    darkThemeEnabled: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    onCheckLibrary: suspend () -> String,
    onFindDuplicates: () -> String,
    onPolishAll: suspend () -> String,
    onGenerateCatalog: suspend (String) -> String,
    onBackupLibrary: suspend () -> String,
    onAddCustomColumn: (String, String, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var dialogTitle by remember { mutableStateOf<String?>(null) }
    var dialogBody by remember { mutableStateOf("") }
    var showColumnDialog by remember { mutableStateOf(false) }

    fun showReport(title: String, body: String) {
        dialogTitle = title
        dialogBody = body
    }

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
                            Text("Tools & Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Maintenance, Catalogs, Custom Columns & About", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Library Statistics
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.LibraryBooks, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Library Overview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Books: ${stats.totalBooks}  ·  Authors: ${stats.totalAuthors}  ·  Tags: ${stats.totalTags}  ·  Series: ${stats.totalSeries}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Total Storage: ${formatFileSize(stats.totalSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (stats.formatCounts.isNotEmpty()) {
                            Text(
                                "Formats: " + stats.formatCounts.entries.joinToString(" · ") { "${it.key} (${it.value})" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "DB Path: $libraryPath/metadata.db (Calibre Schema v28)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            // Maintenance actions
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Library Maintenance (calibredb / ebook-polish)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = {
                                scope.launch { showReport("Check Library Report", onCheckLibrary()) }
                            }) {
                                Icon(Icons.Default.HealthAndSafety, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Check Library")
                            }
                            FilledTonalButton(onClick = {
                                showReport("Duplicate Finder", onFindDuplicates())
                            }) {
                                Icon(Icons.Default.FindReplace, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Find Duplicates")
                            }
                            FilledTonalButton(onClick = {
                                scope.launch { showReport("Polish Books", onPolishAll()) }
                            }) {
                                Icon(Icons.Default.AutoFixHigh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Polish All EPUBs")
                            }
                            FilledTonalButton(onClick = {
                                scope.launch { showReport("Backup Library", onBackupLibrary()) }
                            }) {
                                Icon(Icons.Default.Backup, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Backup ZIP")
                            }
                        }
                    }
                }
            }

            // Catalog generator
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.TableChart, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Generate Library Catalog", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("CSV", "JSON", "HTML", "EPUB").forEach { fmt ->
                                OutlinedButton(onClick = {
                                    scope.launch { showReport("Catalog Export ($fmt)", onGenerateCatalog(fmt)) }
                                }) {
                                    Text(fmt)
                                }
                            }
                        }
                    }
                }
            }

            // Custom Columns
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Custom Columns (${customColumns.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { showColumnDialog = true }) { Text("+ Add") }
                        }
                        if (customColumns.isEmpty()) {
                            Text("No custom columns defined yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            customColumns.forEach { col ->
                                Text("• #${col.label} — ${col.name} (${col.datatype})", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // Preferences
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Dark Theme", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Use warm dark parchment colors", style = MaterialTheme.typography.labelSmall)
                        }
                        Switch(checked = darkThemeEnabled, onCheckedChange = onToggleDarkTheme)
                    }
                }
            }

            // About with original Calibre logo
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CalibreLogo(size = 84.dp)
                        Text("Calibre Android", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Version 1.0.0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Inspired by & compatible with kovidgoyal/calibre",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            "Original Calibre logo and SQLite metadata.db schema (v28) from calibre by Kovid Goyal (GNU GPLv3).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    dialogTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { dialogTitle = null },
            title = { Text(title) },
            text = { Text(dialogBody, style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { dialogTitle = null }) { Text("Close") } }
        )
    }

    if (showColumnDialog) {
        var label by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var datatype by remember { mutableStateOf("text") }
        AlertDialog(
            onDismissRequest = { showColumnDialog = false },
            title = { Text("Add Custom Column") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(label, { label = it }, label = { Text("Lookup name (e.g. read_status)") }, singleLine = true)
                    OutlinedTextField(name, { name = it }, label = { Text("Column Heading (e.g. Read Status)") }, singleLine = true)
                    OutlinedTextField(datatype, { datatype = it }, label = { Text("Type (text, bool, int, rating)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (label.isNotBlank() && name.isNotBlank()) {
                        onAddCustomColumn(label.trim(), name.trim(), datatype.trim().ifEmpty { "text" })
                        showColumnDialog = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showColumnDialog = false }) { Text("Cancel") } }
        )
    }
}
