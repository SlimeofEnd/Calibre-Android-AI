package com.calibre.android.core.plugins

import com.calibre.android.data.model.Book
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Calibre Android Plugin System (`calibre-customize`).
 * Mirrors desktop Calibre's plugin architecture categories and ships working built-in Android
 * plugins plus an importer/inspector for standard Calibre `.zip` plugin packages and
 * `calibre-android.json` native Android plugin manifests.
 */
enum class PluginCategory(val label: String) {
    METADATA_SOURCE("Metadata Sources"),
    CONVERSION_INPUT("Input Formats"),
    CONVERSION_OUTPUT("Output Formats"),
    FILE_TYPE("File Type"),
    INTERFACE_ACTION("Library Actions / Tools"),
    STORE("Store / OPDS"),
    NEWS_RECIPE("News Recipes"),
    VIEWER_EXTENSION("Viewer Extensions")
}

enum class CompatibilityStatus(val label: String) {
    NATIVE_ANDROID("Native Android"),
    RECIPE_DATA_COMPATIBLE("Data / Recipe Compatible"),
    DESKTOP_PYTHON_QT_ONLY("Desktop Python/Qt Only")
}

data class CalibrePlugin(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val version: String,
    val category: PluginCategory,
    val compatibility: CompatibilityStatus,
    val enabled: Boolean = true,
    val isBuiltin: Boolean = true,
    val zipPath: String? = null,
    val importName: String? = null,
    val minCalibreVersion: String = "5.0.0",
    val supportedPlatforms: List<String> = listOf("android", "linux", "windows", "osx"),
    val configJson: String = "{}",
    val canRunOnLibrary: Boolean = false,
    val compatibilityNote: String = ""
)

data class PluginExecutionResult(
    val pluginName: String,
    val success: Boolean,
    val message: String,
    val details: List<String> = emptyList()
)

object BuiltinPlugins {
    val ALL: List<CalibrePlugin> = listOf(
        CalibrePlugin(
            id = "builtin.meta.openlibrary",
            name = "OpenLibrary Metadata Source",
            description = "Fetches book metadata, ISBNs, subjects, ratings, and cover art from openlibrary.org.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.METADATA_SOURCE,
            compatibility = CompatibilityStatus.NATIVE_ANDROID,
            canRunOnLibrary = false
        ),
        CalibrePlugin(
            id = "builtin.meta.googlebooks",
            name = "Google Books Metadata Source",
            description = "Fetches descriptions, publishers, publication dates, categories, and thumbnails from Google Books API.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.METADATA_SOURCE,
            compatibility = CompatibilityStatus.NATIVE_ANDROID,
            canRunOnLibrary = false
        ),
        CalibrePlugin(
            id = "builtin.input.mobi",
            name = "MOBI / AZW / AZW3 Input",
            description = "Pure-Kotlin PalmDOC LZ77 decompressor with MOBI & EXTH header metadata and cover extraction.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.CONVERSION_INPUT,
            compatibility = CompatibilityStatus.NATIVE_ANDROID
        ),
        CalibrePlugin(
            id = "builtin.input.comicinfo",
            name = "CBZ & ComicInfo.xml Reader",
            description = "Extracts comic book metadata from ComicInfo.xml and cover pages from CBZ archives.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.CONVERSION_INPUT,
            compatibility = CompatibilityStatus.NATIVE_ANDROID
        ),
        CalibrePlugin(
            id = "builtin.output.epub3",
            name = "EPUB 3 Output Engine",
            description = "Generates standards-compliant EPUB 3/2 archives with NAV/NCX TOC, CSS, and embedded covers.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.CONVERSION_OUTPUT,
            compatibility = CompatibilityStatus.NATIVE_ANDROID
        ),
        CalibrePlugin(
            id = "builtin.output.pdf",
            name = "PDF Output Engine",
            description = "Paginates e-books to PDF using Android's native PdfDocument engine with device profiles.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.CONVERSION_OUTPUT,
            compatibility = CompatibilityStatus.NATIVE_ANDROID
        ),
        CalibrePlugin(
            id = "builtin.tool.title_normalizer",
            name = "Title & Author Case Normalizer",
            description = "Normalizes ALL-CAPS or lowercase book titles to proper Title Case across your library.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.INTERFACE_ACTION,
            compatibility = CompatibilityStatus.NATIVE_ANDROID,
            canRunOnLibrary = true
        ),
        CalibrePlugin(
            id = "builtin.tool.auto_tagger",
            name = "Auto-Tag Classifier",
            description = "Automatically suggests and applies genre/format tags based on title, description, and file format.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.FILE_TYPE,
            compatibility = CompatibilityStatus.NATIVE_ANDROID,
            canRunOnLibrary = true
        ),
        CalibrePlugin(
            id = "builtin.tool.reading_stats",
            name = "Reading Stats Analyzer",
            description = "Reports library completion progress, format breakdown, untagged books, and books missing covers.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.INTERFACE_ACTION,
            compatibility = CompatibilityStatus.NATIVE_ANDROID,
            canRunOnLibrary = true
        ),
        CalibrePlugin(
            id = "builtin.tool.smart_punctuation",
            name = "Smart Typography & Punctuation",
            description = "Converts straight quotes, double hyphens, and ellipses to typographic equivalents during conversion.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.VIEWER_EXTENSION,
            compatibility = CompatibilityStatus.NATIVE_ANDROID,
            canRunOnLibrary = false
        ),
        CalibrePlugin(
            id = "builtin.store.opds_presets",
            name = "OPDS Public Stores Connector",
            description = "Preconfigured connectors for Standard Ebooks, Project Gutenberg, and Feedbooks OPDS catalogs.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.STORE,
            compatibility = CompatibilityStatus.NATIVE_ANDROID
        ),
        CalibrePlugin(
            id = "builtin.news.rss_engine",
            name = "RSS / Atom News Recipe Engine",
            description = "Compiles built-in and custom RSS/Atom feeds into EPUB periodicals stored in your library.",
            author = "Calibre Android",
            version = "1.0.0",
            category = PluginCategory.NEWS_RECIPE,
            compatibility = CompatibilityStatus.NATIVE_ANDROID
        )
    )
}

/**
 * Inspects standard desktop Calibre `.zip` plugin archives as well as native `calibre-android.json`
 * Android plugin bundles.
 */
object CalibreZipPluginInspector {

    fun inspect(zipFile: File): CalibrePlugin {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            val entryNames = entries.map { it.name }

            // 1. Check for native Calibre Android manifest
            val androidManifestEntry = entries.firstOrNull {
                it.name.equals("calibre-android.json", ignoreCase = true) ||
                    it.name.endsWith("/calibre-android.json", ignoreCase = true)
            }
            if (androidManifestEntry != null) {
                val json = zip.getInputStream(androidManifestEntry).bufferedReader(Charsets.UTF_8).readText()
                val obj = JsonParser.parseString(json).asJsonObject
                val catStr = obj.get("category")?.asString.orEmpty()
                val cat = runCatching { PluginCategory.valueOf(catStr.uppercase(Locale.ROOT)) }
                    .getOrDefault(PluginCategory.INTERFACE_ACTION)
                return CalibrePlugin(
                    id = "ext.${obj.get("id")?.asString ?: zipFile.nameWithoutExtension}",
                    name = obj.get("name")?.asString ?: zipFile.nameWithoutExtension,
                    description = obj.get("description")?.asString ?: "Calibre Android plugin package",
                    author = obj.get("author")?.asString ?: "Community",
                    version = obj.get("version")?.asString ?: "1.0.0",
                    category = cat,
                    compatibility = CompatibilityStatus.NATIVE_ANDROID,
                    enabled = true,
                    isBuiltin = false,
                    zipPath = zipFile.absolutePath,
                    compatibilityNote = "Valid calibre-android.json plugin manifest detected."
                )
            }

            // 2. Check for desktop Calibre plugin (`plugin-import-name-*.txt` + `__init__.py`)
            val importMarker = entries.firstOrNull {
                it.name.substringAfterLast('/').startsWith("plugin-import-name-") &&
                    it.name.endsWith(".txt")
            }
            val importName = importMarker?.name?.substringAfterLast('/')
                ?.removePrefix("plugin-import-name-")
                ?.removeSuffix(".txt")

            val initEntry = entries.firstOrNull {
                it.name.equals("__init__.py", ignoreCase = true) ||
                    it.name.endsWith("/__init__.py", ignoreCase = true)
            }
            val initSource = initEntry?.let { zip.getInputStream(it).bufferedReader(Charsets.UTF_8).readText() }.orEmpty()

            // 3. Check for .recipe file
            val recipeEntry = entries.firstOrNull { it.name.endsWith(".recipe", ignoreCase = true) }
            if (recipeEntry != null) {
                val recipeSrc = zip.getInputStream(recipeEntry).bufferedReader(Charsets.UTF_8).readText()
                val title = extractPyString(recipeSrc, "title") ?: zipFile.nameWithoutExtension
                val desc = extractPyString(recipeSrc, "description") ?: "Imported Calibre news recipe."
                return CalibrePlugin(
                    id = "recipe.${zipFile.nameWithoutExtension.lowercase(Locale.ROOT)}",
                    name = title,
                    description = desc,
                    author = extractPyString(recipeSrc, "author") ?: "Recipe Author",
                    version = "1.0.0",
                    category = PluginCategory.NEWS_RECIPE,
                    compatibility = CompatibilityStatus.RECIPE_DATA_COMPATIBLE,
                    enabled = true,
                    isBuiltin = false,
                    zipPath = zipFile.absolutePath,
                    compatibilityNote = "Contains Calibre .recipe feed definition. RSS/Atom feeds can be added in News tab."
                )
            }

            val name = extractPyString(initSource, "name") ?: importName ?: zipFile.nameWithoutExtension
            val description = extractPyString(initSource, "description")
                ?: "Desktop Calibre plugin archive (${entries.size} files)."
            val author = extractPyString(initSource, "author") ?: "Unknown"
            val version = extractPyTupleVersion(initSource, "version") ?: "1.0.0"
            val minCalibre = extractPyTupleVersion(initSource, "minimum_calibre_version") ?: "5.0.0"
            val category = detectCategory(initSource)
            val usesQtOrNative = initSource.contains("PyQt") || initSource.contains("qt.core") ||
                entryNames.any { it.endsWith(".so") || it.endsWith(".dll") || it.endsWith(".pyd") }

            val compat = if (usesQtOrNative || initEntry != null) {
                CompatibilityStatus.DESKTOP_PYTHON_QT_ONLY
            } else {
                CompatibilityStatus.RECIPE_DATA_COMPATIBLE
            }

            val note = when (compat) {
                CompatibilityStatus.DESKTOP_PYTHON_QT_ONLY ->
                    "Desktop Calibre Python/Qt plugin detected (${importName ?: name}). Metadata imported & inspected, " +
                        "but Android does not include desktop CPython/Qt6 runtime to execute desktop UI plugin code directly."
                else -> "Archive inspected (${entries.size} files)."
            }

            return CalibrePlugin(
                id = "calibre.${(importName ?: name).lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_")}",
                name = name,
                description = description,
                author = author,
                version = version,
                category = category,
                compatibility = compat,
                enabled = compat != CompatibilityStatus.DESKTOP_PYTHON_QT_ONLY,
                isBuiltin = false,
                zipPath = zipFile.absolutePath,
                importName = importName,
                minCalibreVersion = minCalibre,
                compatibilityNote = note
            )
        }
    }

    private fun extractPyString(src: String, field: String): String? {
        val m = Regex("""^\s*$field\s*=\s*(?:_\(\s*)?['"]([^'"]+)['"]""", RegexOption.MULTILINE).find(src)
        return m?.groupValues?.get(1)?.trim()?.ifEmpty { null }
    }

    private fun extractPyTupleVersion(src: String, field: String): String? {
        val m = Regex("""^\s*$field\s*=\s*\(\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*(\d+)\s*)?\)""", RegexOption.MULTILINE).find(src)
            ?: return null
        val major = m.groupValues[1]
        val minor = m.groupValues[2]
        val patch = m.groupValues[3].ifBlank { "0" }
        return "$major.$minor.$patch"
    }

    private fun detectCategory(src: String): PluginCategory = when {
        src.contains("MetadataSource") || src.contains("Source(") -> PluginCategory.METADATA_SOURCE
        src.contains("InterfaceActionBase") -> PluginCategory.INTERFACE_ACTION
        src.contains("InputFormatPlugin") -> PluginCategory.CONVERSION_INPUT
        src.contains("OutputFormatPlugin") -> PluginCategory.CONVERSION_OUTPUT
        src.contains("FileTypePlugin") -> PluginCategory.FILE_TYPE
        src.contains("StoreBase") -> PluginCategory.STORE
        else -> PluginCategory.INTERFACE_ACTION
    }
}

class PluginManager(
    private val storageFile: File
) {
    private val gson = Gson()
    private val plugins = mutableListOf<CalibrePlugin>()

    init {
        load()
    }

    fun getAll(): List<CalibrePlugin> = plugins.toList()

    fun isEnabled(pluginId: String): Boolean = plugins.firstOrNull { it.id == pluginId }?.enabled ?: true

    fun togglePlugin(pluginId: String, enabled: Boolean) {
        val idx = plugins.indexOfFirst { it.id == pluginId }
        if (idx >= 0) {
            plugins[idx] = plugins[idx].copy(enabled = enabled)
            save()
        }
    }

    fun updateConfig(pluginId: String, configJson: String) {
        val idx = plugins.indexOfFirst { it.id == pluginId }
        if (idx >= 0) {
            plugins[idx] = plugins[idx].copy(configJson = configJson)
            save()
        }
    }

    fun installZipPlugin(zipFile: File): CalibrePlugin {
        val inspected = CalibreZipPluginInspector.inspect(zipFile)
        val existingIdx = plugins.indexOfFirst { it.id == inspected.id }
        if (existingIdx >= 0) {
            plugins[existingIdx] = inspected
        } else {
            plugins.add(inspected)
        }
        save()
        return inspected
    }

    fun removePlugin(pluginId: String) {
        val p = plugins.firstOrNull { it.id == pluginId } ?: return
        if (p.isBuiltin) return
        p.zipPath?.let { File(it).delete() }
        plugins.removeAll { it.id == pluginId }
        save()
    }

    fun runLibraryPlugin(
        pluginId: String,
        books: List<Book>,
        onBookUpdated: (Book) -> Unit
    ): PluginExecutionResult {
        val plugin = plugins.firstOrNull { it.id == pluginId }
            ?: return PluginExecutionResult("Unknown", false, "Plugin not found")

        return when (pluginId) {
            "builtin.tool.title_normalizer" -> {
                var changed = 0
                val details = mutableListOf<String>()
                books.forEach { b ->
                    val letters = b.title.filter { it.isLetter() }
                    val isAllCaps = letters.isNotEmpty() && letters.all { it.isUpperCase() }
                    val isAllLower = letters.isNotEmpty() && letters.all { it.isLowerCase() }
                    if (isAllCaps || isAllLower) {
                        val fixed = toTitleCase(b.title)
                        if (fixed != b.title) {
                            onBookUpdated(b.copy(title = fixed))
                            details.add("${b.title} → $fixed")
                            changed++
                        }
                    }
                }
                PluginExecutionResult(
                    plugin.name, true,
                    if (changed == 0) "All ${books.size} book titles already look properly cased."
                    else "Normalized $changed title(s).",
                    details
                )
            }
            "builtin.tool.auto_tagger" -> {
                var tagged = 0
                val details = mutableListOf<String>()
                books.forEach { b ->
                    val newTags = b.tags.toMutableList()
                    val text = "${b.title} ${b.comments}".lowercase(Locale.ROOT)
                    val rules = mapOf(
                        "Science Fiction" to listOf("sci-fi", "space", "galaxy", "starship", "cyberpunk", "dune", "robot"),
                        "Fantasy" to listOf("dragon", "magic", "wizard", "kingdom", "quest", "elf"),
                        "Technology" to listOf("programming", "software", "computer", "python", "kotlin", "android", "ai", "algorithm"),
                        "History" to listOf("history", "century", "empire", "war", "ancient"),
                        "Biography" to listOf("biography", "memoir", "autobiography"),
                        "Guide" to listOf("guide", "manual", "handbook", "tutorial", "quick start"),
                        "Comic" to listOf("comic", "manga", "graphic novel")
                    )
                    rules.forEach { (tag, keywords) ->
                        if (keywords.any { text.contains(it) } && newTags.none { it.equals(tag, true) }) {
                            newTags.add(tag)
                        }
                    }
                    if (b.formats.any { it.format.equals("CBZ", true) } && newTags.none { it.equals("Comic", true) }) {
                        newTags.add("Comic")
                    }
                    if (newTags.size > b.tags.size) {
                        onBookUpdated(b.copy(tags = newTags))
                        val added = newTags.filterNot { it in b.tags }
                        details.add("${b.title}: +${added.joinToString(", ")}")
                        tagged++
                    }
                }
                PluginExecutionResult(
                    plugin.name, true,
                    if (tagged == 0) "No new tags needed for ${books.size} book(s)."
                    else "Added tags to $tagged book(s).",
                    details
                )
            }
            "builtin.tool.reading_stats" -> {
                val missingCover = books.count { !it.hasCover }
                val untagged = books.count { it.tags.isEmpty() }
                val started = books.count { it.readingProgress > 0.01f && it.readingProgress < 0.98f }
                val finished = books.count { it.readingProgress >= 0.98f }
                val totalBytes = books.sumOf { b -> b.formats.sumOf { it.uncompressedSize } }
                val details = listOf(
                    "Total books: ${books.size}",
                    "In progress: $started | Finished: $finished",
                    "Missing covers: $missingCover",
                    "Untagged books: $untagged",
                    "Total storage: ${formatSize(totalBytes)}"
                )
                PluginExecutionResult(plugin.name, true, "Analyzed ${books.size} book(s).", details)
            }
            else -> PluginExecutionResult(
                plugin.name,
                plugin.compatibility != CompatibilityStatus.DESKTOP_PYTHON_QT_ONLY,
                plugin.compatibilityNote.ifBlank { "${plugin.name} is active and runs automatically during its workflow." }
            )
        }
    }

    private fun load() {
        plugins.clear()
        val stored: List<CalibrePlugin> = if (storageFile.exists()) {
            runCatching {
                val type = object : TypeToken<List<CalibrePlugin>>() {}.type
                gson.fromJson<List<CalibrePlugin>>(storageFile.readText(Charsets.UTF_8), type) ?: emptyList()
            }.getOrDefault(emptyList())
        } else emptyList()

        val storedById = stored.associateBy { it.id }
        BuiltinPlugins.ALL.forEach { builtin ->
            val saved = storedById[builtin.id]
            plugins.add(
                if (saved != null) builtin.copy(enabled = saved.enabled, configJson = saved.configJson)
                else builtin
            )
        }
        stored.filter { !it.isBuiltin }.forEach { plugins.add(it) }
    }

    private fun save() {
        storageFile.parentFile?.mkdirs()
        storageFile.writeText(gson.toJson(plugins), Charsets.UTF_8)
    }

    private fun toTitleCase(input: String): String {
        val small = setOf("a", "an", "and", "as", "at", "but", "by", "for", "in", "of", "on", "or", "the", "to")
        return input.lowercase(Locale.ROOT).split(Regex("\\s+")).mapIndexed { idx, word ->
            if (idx > 0 && word in small) word
            else word.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }.joinToString(" ")
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
