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
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calibre.android.core.convert.EbookConverter
import com.calibre.android.data.model.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConvertScreen(
    book: Book,
    formatFileProvider: (Book, String) -> File?,
    coverFile: File?,
    cacheDir: File,
    onBack: () -> Unit,
    onConverted: suspend (String, File) -> Unit
) {
    val scope = rememberCoroutineScope()
    val availableInputs = book.formats.map { it.format.uppercase() }.ifEmpty { listOf("EPUB") }
    var inputFormat by remember { mutableStateOf(availableInputs.first()) }
    var outputFormat by remember {
        mutableStateOf(EbookConverter.SUPPORTED_OUTPUT_FORMATS.firstOrNull { it != inputFormat } ?: "EPUB")
    }
    var titleOverride by remember { mutableStateOf(book.title) }
    var authorOverride by remember { mutableStateOf(book.authorsDisplay) }
    var fontSizePx by remember { mutableIntStateOf(16) }
    var lineHeight by remember { mutableFloatStateOf(1.6f) }
    var marginPercent by remember { mutableIntStateOf(5) }
    var justify by remember { mutableStateOf(true) }
    var smartQuotes by remember { mutableStateOf(true) }
    var embedCover by remember { mutableStateOf(true) }
    var profile by remember { mutableStateOf(EbookConverter.OutputProfile.TABLET) }

    var isConverting by remember { mutableStateOf(false) }
    var conversionLog by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Convert Book") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Text("Input Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                availableInputs.forEach { fmt ->
                    FilterChip(selected = inputFormat == fmt, onClick = { inputFormat = fmt }, label = { Text(fmt) })
                }
            }

            Text("Output Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EbookConverter.SUPPORTED_OUTPUT_FORMATS.forEach { fmt ->
                    FilterChip(selected = outputFormat == fmt, onClick = { outputFormat = fmt }, label = { Text(fmt) })
                }
            }

            Text("Output Device Profile", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EbookConverter.OutputProfile.entries.forEach { p ->
                    FilterChip(selected = profile == p, onClick = { profile = p }, label = { Text(p.label) })
                }
            }

            OutlinedTextField(titleOverride, { titleOverride = it }, label = { Text("Title Override") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(authorOverride, { authorOverride = it }, label = { Text("Author Override") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

            Text("Base Font Size: ${fontSizePx}px", style = MaterialTheme.typography.labelMedium)
            Slider(fontSizePx.toFloat(), { fontSizePx = it.toInt() }, valueRange = 11f..26f)

            Text("Line Height: ${String.format("%.2f", lineHeight)}", style = MaterialTheme.typography.labelMedium)
            Slider(lineHeight, { lineHeight = it }, valueRange = 1.2f..2.1f)

            Text("Page Margins: $marginPercent%", style = MaterialTheme.typography.labelMedium)
            Slider(marginPercent.toFloat(), { marginPercent = it.toInt() }, valueRange = 0f..14f)

            SwitchRow("Justify Text", justify) { justify = it }
            SwitchRow("Smart Quotes & Typography", smartQuotes) { smartQuotes = it }
            SwitchRow("Embed Cover Image", embedCover) { embedCover = it }

            Button(
                onClick = {
                    val srcFile = formatFileProvider(book, inputFormat)
                    if (srcFile == null || !srcFile.exists()) {
                        errorMsg = "Source file ($inputFormat) not found."
                        return@Button
                    }
                    isConverting = true
                    errorMsg = null
                    conversionLog = "Starting ebook-convert pipeline...\n"
                    scope.launch {
                        runCatching {
                            val outFile = File(cacheDir, "converted_${book.id}_${System.currentTimeMillis()}.${outputFormat.lowercase()}")
                            val result = withContext(Dispatchers.IO) {
                                EbookConverter.convert(
                                    book = book,
                                    sourceFile = srcFile,
                                    sourceFormat = inputFormat,
                                    coverFile = coverFile,
                                    outputFile = outFile,
                                    options = EbookConverter.ConversionOptions(
                                        outputFormat = outputFormat,
                                        titleOverride = titleOverride,
                                        authorOverride = authorOverride,
                                        fontSizePx = fontSizePx,
                                        lineHeight = lineHeight,
                                        marginPercent = marginPercent,
                                        justifyText = justify,
                                        smartQuotes = smartQuotes,
                                        embedCover = embedCover,
                                        profile = profile
                                    )
                                )
                            }
                            onConverted(outputFormat, result.outputFile)
                            result.outputFile.delete()
                            result
                        }.onSuccess { res ->
                            conversionLog = res.log + "\n✓ Saved $outputFormat to your Calibre library!"
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Conversion failed"
                            conversionLog += "ERROR: ${err.message}\n"
                        }
                        isConverting = false
                    }
                },
                enabled = !isConverting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isConverting) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Transform, null)
                Spacer(Modifier.width(8.dp))
                Text("Convert $inputFormat → $outputFormat")
            }

            errorMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            if (conversionLog.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                    Text(
                        conversionLog,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
