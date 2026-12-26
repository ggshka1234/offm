package app.offm

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val model by viewModels<PlayerModel>()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveList(intent)
    }

    private fun receiveList(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type !in setOf(
                "text/plain", "text/csv", "text/tab-separated-values", "application/csv"
            )) return
        val imports = model.playlists
        @Suppress("DEPRECATION")
        val file = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        if (file != null && file.scheme == "content" &&
            intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
            imports.open()
            imports.fromFile(file)
            return
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return
        imports.open(text = text)
        if (text.isNotBlank() && playlistLink(text) == null) imports.fromText()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) dropCachedCovers()
    }

    override fun onStart() {
        super.onStart()
        model.foreground = true
    }

    override fun onStop() {
        model.foreground = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        if (savedInstanceState == null) receiveList(intent)
        setContent { OffmScreen(model) }
    }
}
