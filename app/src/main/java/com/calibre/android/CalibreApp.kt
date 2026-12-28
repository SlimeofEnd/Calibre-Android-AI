package com.calibre.android

import android.app.Application
import com.calibre.android.core.plugins.PluginManager
import com.calibre.android.data.repository.LibraryRepository
import java.io.File

class CalibreApp : Application() {
    lateinit var libraryRepository: LibraryRepository
        private set

    lateinit var pluginManager: PluginManager
        private set

    override fun onCreate() {
        super.onCreate()
        libraryRepository = LibraryRepository(this)
        pluginManager = PluginManager(File(filesDir, "plugins/registry.json"))
    }
}
