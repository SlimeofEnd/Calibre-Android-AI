package com.calibre.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calibre.android.core.server.ContentServerService
import com.calibre.android.core.server.OpdsClient
import com.calibre.android.ui.components.CalibreLogo
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerScreen(
    cacheDir: File,
    onAddDownloadedBook: suspend (File, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serverStatus by ContentServerService.state.collectAsState()

    var portText by remember { mutableStateOf("8080") }
    var authUser by remember { mutableStateOf("") }
    var authPass by remember { mutableStateOf("") }

    var opdsUrl by remember { mutableStateOf("https://standardebooks.org/opds/all") }
    var opdsFeed by remember { mutableStateOf<OpdsClient.OpdsFeed?>(null) }
    var isLoadingOpds by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        statusMessage = "Copied $label to clipboard."
    }

    fun loadOpds(url: String) {
        isLoadingOpds = true
        statusMessage = null
        scope.launch {
            OpdsClient.fetchFeed(url)
                .onSuccess { feed ->
                    opdsFeed = feed
                    opdsUrl = url
                }
                .onFailure { statusMessage = "OPDS error: ${it.message}" }
            isLoadingOpds = false
        }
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
                            Text("Content Server & OPDS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Serve your library & browse stores", style = MaterialTheme.typography.labelSmall)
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
            // Built-in Content Server Card
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Dns, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Built-in Calibre Content Server",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter { c -> c.isDigit() } },
                                label = { Text("Port") },
                                singleLine = true,
                                enabled = !serverStatus.isRunning,
                                modifier = Modifier.weight(0.6f)
                            )
                            OutlinedTextField(
                                value = authUser,
                                onValueChange = { authUser = it },
                                label = { Text("User (opt)") },
                                singleLine = true,
                                enabled = !serverStatus.isRunning,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = authPass,
                                onValueChange = { authPass = it },
                                label = { Text("Pass (opt)") },
                                singleLine = true,
                                enabled = !serverStatus.isRunning,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Button(
                            onClick = {
                                if (serverStatus.isRunning) {
                                    ContentServerService.stop(context)
                                } else {
                                    val port = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                                    ContentServerService.start(context, port, authUser.trim(), authPass.trim())
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(if (serverStatus.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (serverStatus.isRunning) "Stop Content Server" else "Start Content Server")
                        }

                        serverStatus.error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }

                        if (serverStatus.isRunning) {
                            EndpointRow("Web UI", serverStatus.url) { copyToClipboard("Web UI URL", serverStatus.url) }
                            EndpointRow("OPDS Feed", serverStatus.opdsUrl) { copyToClipboard("OPDS URL", serverStatus.opdsUrl) }
                            EndpointRow("JSON API", "${serverStatus.url}/ajax/books") { copyToClipboard("JSON API URL", "${serverStatus.url}/ajax/books") }
                        }
                    }
                }
            }

            // Remote OPDS & Store Browser
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Connect to Desktop Calibre / OPDS Store",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = opdsUrl,
                            onValueChange = { opdsUrl = it },
                            label = { Text("OPDS URL (e.g. http://192.168.1.50:8080/opds)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { loadOpds(opdsUrl.trim()) },
                            enabled = !isLoadingOpds,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isLoadingOpds) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.CloudDownload, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Browse OPDS Catalog")
                        }
                        HorizontalDivider()
                        Text("Built-in Public Domain Stores:", style = MaterialTheme.typography.labelMedium)
                        OpdsClient.PRESET_CATALOGS.forEach { preset ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(preset.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                    Text(preset.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { loadOpds(preset.url) }) { Text("Open") }
                            }
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                item {
                    Card(shape = RoundedCornerShape(10.dp)) {
                        Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            opdsFeed?.let { feed ->
                item {
                    Text(
                        "${feed.title} (${feed.entries.size} entries)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(feed.entries) { entry ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            Text(entry.author, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            if (entry.summary.isNotBlank()) {
                                Text(entry.summary.take(180), style = MaterialTheme.typography.bodySmall, maxLines = 3)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (entry.isNavigation) {
                                    FilledTonalButton(onClick = { entry.navUrl?.let(::loadOpds) }) {
                                        Text("Open Catalog")
                                    }
                                } else {
                                    entry.acquisitions.take(3).forEach { acq ->
                                        FilledTonalButton(onClick = {
                                            statusMessage = "Downloading ${entry.title} (${acq.format})..."
                                            scope.launch {
                                                val tmp = File(cacheDir, "opds_${System.currentTimeMillis()}.${acq.format.lowercase()}")
                                                OpdsClient.downloadBook(acq.url, tmp)
                                                    .onSuccess { file ->
                                                        onAddDownloadedBook(file, "${entry.title}.${acq.format.lowercase()}")
                                                        file.delete()
                                                        statusMessage = "✓ Imported '${entry.title}' (${acq.format}) into library!"
                                                    }
                                                    .onFailure { statusMessage = "Download failed: ${it.message}" }
                                            }
                                        }) {
                                            Text("Get ${acq.format}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun EndpointRow(label: String, url: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(url, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Default.ContentCopy, "Copy $label", modifier = Modifier.size(18.dp))
        }
    }
}
