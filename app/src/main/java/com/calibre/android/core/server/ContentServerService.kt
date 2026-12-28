package com.calibre.android.core.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.calibre.android.CalibreApp
import com.calibre.android.MainActivity
import com.calibre.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ContentServerService : Service() {

    private var server: CalibreContentServer? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServer()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val port = intent?.getIntExtra(EXTRA_PORT, 8080) ?: 8080
                val user = intent?.getStringExtra(EXTRA_USER).orEmpty()
                val pass = intent?.getStringExtra(EXTRA_PASS).orEmpty()
                startServer(port, user, pass)
            }
        }
        return START_STICKY
    }

    private fun startServer(port: Int, user: String, pass: String) {
        stopServer()
        createChannel()
        val app = application as CalibreApp
        val repo = app.libraryRepository

        val logoBytes = runCatching { assets.open("calibre_logo.png").use { it.readBytes() } }.getOrNull()
        val instance = CalibreContentServer(
            port = port,
            booksProvider = { repo.books.value },
            coverFileProvider = { repo.getBookCoverFile(it) },
            formatFileProvider = { book, fmt -> repo.getBookFormatFile(book, fmt) },
            logoBytesProvider = { logoBytes },
            username = user,
            password = pass
        )
        runCatching {
            instance.start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            server = instance
            val ip = CalibreContentServer.getLocalIpAddress()
            val url = "http://$ip:$port"
            _state.value = ServerStatus(isRunning = true, port = port, url = url, opdsUrl = "$url/opds")
            startForeground(NOTIF_ID, buildNotification(url))
        }.onFailure { err ->
            _state.value = ServerStatus(isRunning = false, port = port, error = err.message ?: "Failed to start")
            stopSelf()
        }
    }

    private fun stopServer() {
        server?.stop()
        server = null
        _state.value = ServerStatus(isRunning = false, port = _state.value.port)
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.content_server_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.content_server_channel_desc)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(url: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, ContentServerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Calibre Content Server Running")
            .setContentText("$url  (OPDS: $url/opds)")
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    data class ServerStatus(
        val isRunning: Boolean = false,
        val port: Int = 8080,
        val url: String = "",
        val opdsUrl: String = "",
        val error: String? = null
    )

    companion object {
        const val ACTION_START = "com.calibre.android.START_SERVER"
        const val ACTION_STOP = "com.calibre.android.STOP_SERVER"
        const val EXTRA_PORT = "port"
        const val EXTRA_USER = "user"
        const val EXTRA_PASS = "pass"
        private const val CHANNEL_ID = "calibre_content_server"
        private const val NOTIF_ID = 4201

        private val _state = MutableStateFlow(ServerStatus())
        val state: StateFlow<ServerStatus> = _state.asStateFlow()

        fun start(context: Context, port: Int, user: String = "", pass: String = "") {
            val intent = Intent(context, ContentServerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_USER, user)
                putExtra(EXTRA_PASS, pass)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ContentServerService::class.java).apply { action = ACTION_STOP })
        }
    }
}
