package app.offm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.IOException

data class Draft(
    val name: String = "",
    val source: String? = null,
    val text: String = "",
    val target: String? = null,
    val preview: MatchedPlaylist? = null,
    val duplicates: Int = 0,
    val error: String? = null
)

class PlaylistImport(
    private val context: Context,
    private val db: Library,
    private val scope: CoroutineScope
) {
    var visible by mutableStateOf(false)
    var selected by mutableStateOf<String?>(null)
    var draft by mutableStateOf<Draft?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private val refresh = MutableStateFlow(0)
    private val dao = db.playlists()
    val lists = combine(db.tracks().observe(), dao.observe(), refresh) { tracks, playlists, _ ->
        matchPlaylists(context, tracks, playlists)
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.WhileSubscribed(3000, replayExpirationMillis = 0), emptyList())

    fun rescan() {
        refresh.value++
    }

    fun open(target: Playlist? = null, text: String = "") {
        if (busy) return
        visible = true
        draft = Draft(target?.name ?: "", target = target?.id, text = text)
    }

    fun edit(value: Draft?) {
        if (!busy) draft = value
    }

    fun fromFile(uri: Uri) {
        val form = draft ?: return
        if (uri.scheme != "content") {
            edit(form.copy(error = "Выберите локальный документ"))
            return
        }
        runImport(form) {
            val resolver = context.contentResolver
            val name = if (form.name.isNotBlank()) form.name else {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    ?.substringBeforeLast('.') ?: "Мой плейлист"
            }
            val raw = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val buffer = CharArray(8192)
                buildString {
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        require(length + count <= 4_000_000) { "Файл слишком большой" }
                        append(buffer, 0, count)
                    }
                }
            } ?: throw IOException()
            preview(form.copy(name = name, source = uri.toString(), text = ""), raw)
        }
    }

    fun refresh(playlist: Playlist) {
        open(playlist)
        playlist.source?.let { fromFile(Uri.parse(it)) }
    }

    fun fromText() {
        val form = draft ?: return
        runImport(form) { preview(form.copy(source = null), form.text) }
    }

    private suspend fun preview(form: Draft, raw: String): Draft {
        val parsed = parsePlaylist(raw)
        val snapshot = Playlist("", form.name, form.source, parsed.encode())
        val matches = matchPlaylists(context, db.tracks().observe().first(), listOf(snapshot)).single()
        return form.copy(preview = matches, duplicates = parsed.duplicates, error = null)
    }

    fun save() {
        val form = draft ?: return
        val preview = form.preview ?: return
        val name = form.name.trim()
        if (name.isBlank()) return
        val id = form.target ?: normalized(name)
        runImport(form) {
            val uri = form.source?.let(Uri::parse)
            val persistent = uri?.let {
                try {
                    context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    it.toString()
                } catch (_: SecurityException) {
                    null
                }
            }
            dao.save(preview.playlist.copy(id = id, name = name, source = persistent))
            null
        }
    }

    private fun runImport(form: Draft, action: suspend () -> Draft?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                draft = withContext(Dispatchers.IO) { action() }
                if (draft == null) {
                    selected = form.target ?: normalized(form.name)
                    rescan()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = if (e is IllegalArgumentException) e.message else null
                draft = form.copy(error = reason ?: "Не удалось прочитать или сохранить список. Выберите файл заново.")
            } finally {
                busy = false
            }
        }
    }
}
