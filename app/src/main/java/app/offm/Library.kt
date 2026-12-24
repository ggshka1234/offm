package app.offm

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest

@Entity
data class Track(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val duration: Long,
    val added: Long
)

@Dao
interface Tracks {
    @Query("SELECT * FROM Track ORDER BY added, rowid")
    fun observe(): Flow<List<Track>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(track: Track): Long
}

@Database(entities = [Track::class, Playlist::class], version = 2, exportSchema = false)
abstract class Library : RoomDatabase() {
    abstract fun tracks(): Tracks
    abstract fun playlists(): Playlists
}

fun Context.audio(id: String) = File(filesDir, "$id.audio")

class Importer(private val context: Context, private val tracks: Tracks) {
    private val resolver = context.contentResolver

    suspend fun add(uri: Uri): Boolean {
        val temp = File.createTempFile("import", ".tmp", context.filesDir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            val source = resolver.openInputStream(uri) ?: throw IOException()
            DigestInputStream(source, hash).use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
            val id = hash.digest().joinToString("") { "%02x".format(it) }
            val local = context.audio(id)
            if (local.exists()) return false
            val track = metadata(temp, uri, id)
            if (!temp.renameTo(local)) throw IOException()
            try {
                return tracks.insert(track) != -1L
            } catch (error: Exception) {
                local.delete()
                throw error
            }
        } finally {
            temp.delete()
        }
    }

    private fun metadata(file: File, uri: Uri, id: String): Track {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(file.path)
            fun tag(key: Int) = reader.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            require(tag(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
            val duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(duration > 0)
            val title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Без названия"
            val artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: "Неизвестный исполнитель"
            return Track(id, title, artist, duration, System.currentTimeMillis())
        } finally {
            reader.release()
        }
    }
}
