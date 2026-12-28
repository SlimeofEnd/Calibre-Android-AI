# Calibre Android

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/calibre_logo.png" alt="Calibre Android Logo" width="140"/>
</p>

**Calibre Android** is a native Android (Kotlin + Jetpack Compose + Material 3) companion and standalone port inspired by and compatible with [`kovidgoyal/calibre`](https://github.com/kovidgoyal/calibre). It uses the **original Calibre logo** and a **desktop-Calibre-compatible SQLite `metadata.db` schema (v28, `application_id = 0x63616c69`)** plus `metadata.opf` XML sidecars.

> **Honest Platform Note:** Desktop Calibre relies on Python 3, Qt 6 / QtWebEngine, and native C/C++ desktop libraries. On Android, Calibre Android re-implements all core Calibre components natively in Kotlin/Android SDK and transparently flags desktop PyQt/C-extension `.zip` plugins when inspected on-device.

---

## Components Included

| Desktop Calibre Component | Calibre Android Implementation | Key Features |
|---|---|---|
| **Library Manager** (`metadata.db`, `calibredb`) | `CalibreDatabaseHelper`, `LibraryRepository`, `LibraryScreen` | Desktop-compatible SQLite schema v28, grid & list views, Calibre search syntax (`author:`, `title:`, `tag:`, `series:`, `format:`, `rating:>=4`, `-tag:`), virtual filter chips, custom columns, multi-format storage, sorting, `ACTION_VIEW` file imports |
| **Metadata Editor & Fetcher** (`metadata.opf`) | `OpfMetadataParser`, `BookMetadataExtractor`, `MetadataFetcher`, `EditMetadataScreen` | Extract embedded metadata & covers from EPUB, MOBI/AZW/AZW3, FB2, CBZ (`ComicInfo.xml`), HTML, MD, PDF, TXT; read/write Calibre `metadata.opf`; fetch online metadata & covers from **OpenLibrary** and **Google Books** |
| **E-book Viewer** (`ebook-viewer`) | `BookContentProvider`, `ReaderScreen` | Read EPUB, MOBI/AZW/AZW3/KF8 (PalmDOC LZ77 decompression), FB2, HTML, Markdown, TXT, CBZ comics, and PDF (native Android `PdfRenderer`); Light/Sepia/Dark/AMOLED themes, serif/sans-serif toggle, font size/spacing/margins, TOC drawer, bookmarks & notes, in-chapter search, persisted reading progress |
| **E-book Converter** (`ebook-convert`) | `EbookConverter`, `EpubBuilder`, `MobiParser`, `ConvertScreen` | Input: `EPUB`, `MOBI`, `AZW`, `AZW3`, `FB2`, `HTML`, `MD`, `TXT`, `CBZ`. Output: `EPUB` (valid EPUB 3/2 ZIP with uncompressed `mimetype` first), `HTML`, `TXT`, `MD`, `FB2`, `PDF` (Android `PdfDocument`); device profiles, smart quotes, justify, margins, cover embedding, live conversion log |
| **E-book Editor** (`ebook-edit`) | `EpubEditorEngine`, `EditorScreen` | Inspect/edit internal XHTML, CSS, OPF, NCX, XML files; live HTML preview; XML/HTML/CSS beautifier; **Check Book** EPUB validator (mimetype, `container.xml`, OPF manifest/spine, XML errors); clean repackaging |
| **Content Server & OPDS** (`calibre-server`) | `CalibreContentServer`, `ContentServerService`, `OpdsClient`, `ServerScreen` | Built-in foreground HTTP server (NanoHTTPD, configurable port & optional Basic Auth): responsive Web UI with Calibre logo, `/get/cover/<id>`, `/get/<format>/<id>`, JSON API (`/ajax/books`, `/ajax/book/<id>`), and **OPDS 1.2 Atom XML** (`/opds`). Also includes an **OPDS client** to browse desktop Calibre servers, Standard Ebooks, Project Gutenberg, and Feedbooks |
| **Fetch News** (`fetch-ebook-news`) | `NewsRecipeEngine`, `NewsScreen` | Built-in recipes (BBC World News, Hacker News, Ars Technica, NPR, ScienceDaily, The Verge) + custom RSS/Atom feeds; compiles articles directly into EPUB periodicals in your library |
| **Plugin System** (`calibre-customize`) | `PluginManager`, `BuiltinPlugins`, `CalibreZipPluginInspector`, `PluginsScreen` | 12 built-in native Android plugins across all Calibre plugin categories (Metadata Sources, Input/Output Formats, File Type, Interface Actions, Store/OPDS, News Recipes, Viewer Extensions). Import `.zip` plugin packages: native `calibre-android.json` plugins activate immediately; desktop Calibre `.zip` archives (`plugin-import-name-*.txt` / `__init__.py`) and `.recipe` files are parsed & inspected with accurate compatibility badges |
| **Polish, Catalogs & Maintenance** (`ebook-polish`) | `LibraryTools`, `ToolsScreen` | Check Library integrity, Find Duplicates (title/author & ISBN), Polish EPUBs (embed metadata & cover), Generate Catalogs (`CSV`, `JSON`, `HTML`, `EPUB`), Full Library Backup ZIP (`metadata.db` + books), Custom Columns manager, Dark Theme toggle |

---

## Project Structure

```text
app/src/main/java/com/calibre/android/
├── CalibreApp.kt
├── MainActivity.kt
├── data/
│   ├── model/CalibreModels.kt
│   ├── db/CalibreSchema.kt
│   ├── db/CalibreDatabaseHelper.kt
│   └── repository/LibraryRepository.kt
├── core/
│   ├── metadata/ (OpfMetadataParser, BookMetadataExtractor, MetadataFetcher, SearchQueryParser)
│   ├── viewer/ (BookContentProvider)
│   ├── convert/ (EbookConverter, EpubBuilder, MobiParser)
│   ├── editor/ (EpubEditorEngine)
│   ├── server/ (CalibreContentServer, ContentServerService, OpdsClient)
│   ├── news/ (NewsRecipeEngine)
│   ├── plugins/ (PluginSystem)
│   └── tools/ (LibraryTools)
└── ui/
    ├── theme/Theme.kt
    ├── components/CommonComponents.kt
    └── screens/ (Library, BookDetail, EditMetadata, Reader, Convert, Editor, News, Server, Plugins, Tools)
```

---

## Building & Testing

Prerequisites: **JDK 21**, **Android SDK (API 35)**, **Gradle 8.8**.

```bash
# Run unit tests (SQLite schema v28, OPF, EPUB lifecycle, MOBI LZ77, converter,
# news RSS/Atom parser, live HTTP Content Server + OPDS, plugins, library tools)
gradle testDebugUnitTest

# Build installable debug APK
gradle assembleDebug
```

The built APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Every push to `main` also triggers [`.github/workflows/android.yml`](.github/workflows/android.yml), which runs the unit test suite and uploads the debug APK artifact.

---

## Verification

Verified with:
- `gradle assembleDebug testDebugUnitTest`: **BUILD SUCCESSFUL** (`app-debug.apk`, 18 MB, `com.calibre.android`, label `Calibre Android`, `minSdkVersion 26`, `targetSdkVersion 35`, APK Signature Scheme v2 verified).
- **10/10 JUnit unit tests passed** (`CalibreAndroidCoreTest`: 0 failures, 0 errors, 0 skipped), including live NanoHTTPD Content Server + OPDS XML round-trip and SQLite schema v28 validation via `sqlite-jdbc`.
- `aapt2 dump badging` & APK archive inspection confirmed adaptive + legacy + monochrome launcher icons and in-app/server logo assets.

---

## Attribution & License

Inspired by and compatible with [`kovidgoyal/calibre`](https://github.com/kovidgoyal/calibre) by Kovid Goyal (GNU GPLv3). Original Calibre logo (`favicon-512.png` / `calibre.svg`) and SQLite `metadata.db` schema design are attributed in [`NOTICE`](NOTICE).