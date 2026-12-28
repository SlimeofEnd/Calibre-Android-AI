package com.calibre.android.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calibre.android.core.plugins.CalibrePlugin
import com.calibre.android.core.plugins.CompatibilityStatus
import com.calibre.android.core.plugins.PluginCategory
import com.calibre.android.core.plugins.PluginExecutionResult
import com.calibre.android.ui.components.CalibreLogo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(
    plugins: List<CalibrePlugin>,
    onTogglePlugin: (String, Boolean) -> Unit,
    onRunPlugin: (String) -> PluginExecutionResult,
    onImportPluginZip: () -> Unit,
    onRemovePlugin: (String) -> Unit
) {
    var selectedCategory by remember { mutableStateOf<PluginCategory?>(null) }
    var lastResult by remember { mutableStateOf<PluginExecutionResult?>(null) }

    val filtered = remember(plugins, selectedCategory) {
        if (selectedCategory == null) plugins else plugins.filter { it.category == selectedCategory }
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
                            Text("Plugins", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${plugins.count { it.enabled }} enabled · ${plugins.size} total",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onImportPluginZip) {
                Icon(Icons.Default.Add, "Import Calibre .zip plugin")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All") }
                )
                PluginCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.label, maxLines = 1) }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Card(shape = RoundedCornerShape(10.dp)) {
                        Text(
                            "Tap + to import any Calibre .zip plugin or calibre-android.json bundle. " +
                                "Native Android & recipe plugins execute directly on-device; desktop PyQt/C-extension plugins are inspected with full metadata & honest compatibility status.",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(filtered, key = { it.id }) { plugin ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Extension, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(plugin.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${plugin.category.label} · v${plugin.version} · ${plugin.author}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = plugin.enabled,
                                    onCheckedChange = { onTogglePlugin(plugin.id, it) }
                                )
                            }

                            CompatibilityChip(plugin.compatibility)

                            Text(plugin.description, style = MaterialTheme.typography.bodySmall)

                            if (plugin.compatibilityNote.isNotBlank()) {
                                Text(
                                    plugin.compatibilityNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (plugin.canRunOnLibrary && plugin.enabled) {
                                    FilledTonalButton(onClick = { lastResult = onRunPlugin(plugin.id) }) {
                                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Run on Library")
                                    }
                                }
                                if (!plugin.isBuiltin) {
                                    IconButton(onClick = { onRemovePlugin(plugin.id) }) {
                                        Icon(Icons.Default.Delete, "Remove plugin")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    lastResult?.let { res ->
        AlertDialog(
            onDismissRequest = { lastResult = null },
            title = { Text(res.pluginName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(res.message, fontWeight = FontWeight.SemiBold)
                    res.details.take(12).forEach { line ->
                        Text("• $line", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { lastResult = null }) { Text("OK") } }
        )
    }
}

@Composable
private fun CompatibilityChip(status: CompatibilityStatus) {
    val bg = when (status) {
        CompatibilityStatus.NATIVE_ANDROID -> Color(0xFF2E6F40)
        CompatibilityStatus.RECIPE_DATA_COMPATIBLE -> Color(0xFF1F578A)
        CompatibilityStatus.DESKTOP_PYTHON_QT_ONLY -> Color(0xFF8A4B08)
    }
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            status.label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}
