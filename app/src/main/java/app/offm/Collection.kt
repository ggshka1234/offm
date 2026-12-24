package app.offm

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.Collator
import java.util.Locale
import kotlin.math.min

val collectionMigration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (column in listOf("favorite", "plays", "bytes", "manualOrder")) {
            db.execSQL("ALTER TABLE Track ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
        }
        // v2 ordered by time of import and then insertion order.
        db.execSQL("UPDATE Track SET manualOrder = rowid")
    }
}

enum class LibrarySort(val label: String) {
    MANUAL("Мой порядок"), DATE("Сначала новые"), TITLE("По названию"),
    ARTIST("По исполнителю"), PLAYS("Чаще слушаю")
}

// Sort once per library revision and cache searchable forms between keystrokes.
class TrackIndex(input: List<Track>, order: LibrarySort) {
    private val tracks: List<Track>
    init {
        val alphabet = Collator.getInstance(Locale("ru")).apply { strength = Collator.SECONDARY }
        tracks = when (order) {
            LibrarySort.MANUAL -> input
            LibrarySort.DATE -> input.sortedByDescending { it.added }
            LibrarySort.PLAYS -> input.sortedByDescending { it.plays }
            LibrarySort.TITLE -> input.sortedWith(compareBy(alphabet) { it.title })
            LibrarySort.ARTIST -> input.sortedWith(compareBy<Track, String>(alphabet) { it.artist }
                .thenBy(alphabet) { it.title })
        }
    }

    private val labels by lazy { tracks.map { normalized(it.title + " " + it.artist) } }

    fun search(query: String, favorites: Boolean): List<Track> {
        val words = normalized(query).split(' ').filter(String::isNotBlank)
        if (!favorites && words.isEmpty()) return tracks
        return tracks.filterIndexed { i, track ->
            (!favorites || track.favorite) && words.all { it in labels[i] }
        }
    }
}

class ListenCounter(private val count: (String) -> Unit) : Player.Listener {
    private var started: Long? = null
    private var elapsed = 0L
    private var counted = false

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        started = null
        elapsed = 0
        counted = false
    }

    override fun onEvents(player: Player, events: Player.Events) {
        sample(player)
    }

    // Only wall time spent playing counts: seeking and time on pause do not count.
    fun sample(player: Player) {
        if (counted) return
        val now = SystemClock.elapsedRealtime()
        started?.let { elapsed += now - it }
        started = if (player.isPlaying) now else null
        val id = player.currentMediaItem?.mediaId ?: return
        val threshold = if (player.duration > 0) min(30_000L, player.duration / 2) else 30_000L
        if (elapsed >= threshold.coerceAtLeast(1)) {
            counted = true
            count(id)
        }
    }
}

private fun Context.staged(id: String) = File(filesDir, "$id.removing")

suspend fun Context.recoverCollection(tracks: Tracks, library: List<Track>) {
    val known = library.mapTo(hashSetOf()) { it.id }
    for (file in filesDir.listFiles().orEmpty()) {
        if (file.extension != "removing") continue
        val id = file.nameWithoutExtension
        if (id in known && !audio(id).exists()) file.renameTo(audio(id))
        else file.delete()
    }
    for (track in library) {
        if (track.bytes == 0L) tracks.setSize(track.id, audio(track.id).length())
    }
}

// The system picker grants access to one document. Verify its contents before deleting it.
private fun Context.removeOriginal(uri: Uri, id: String) {
    require(uri.scheme == "content" && DocumentsContract.isDocumentUri(this, uri)) {
        "Выберите исходный файл через системное окно"
    }
    val digest = MessageDigest.getInstance("SHA-256")
    val stream = contentResolver.openInputStream(uri) ?: throw IOException()
    stream.use {
        val buffer = ByteArray(32768)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it) }
    require(hash == id) { "Выбран другой файл. Трек остался в коллекции." }
    if (!DocumentsContract.deleteDocument(contentResolver, uri)) throw IOException()
}

suspend fun Context.removeTrack(tracks: Tracks, track: Track, original: Uri?) {
    val local = audio(track.id)
    val pending = staged(track.id)
    if (local.exists() && !local.renameTo(pending)) throw IOException()
    try {
        if (original != null) removeOriginal(original, track.id)
        check(tracks.remove(track.id) == 1)
    } catch (e: Exception) {
        if (pending.exists()) pending.renameTo(local)
        throw e
    }
    if (pending.exists() && !pending.delete()) throw IOException("Не удалось освободить место")
}
