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
    val added: Long,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    @ColumnInfo(defaultValue = "0") val plays: Long = 0,
    @ColumnInfo(defaultValue = "0") val bytes: Long = 0,
    @ColumnInfo(defaultValue = "0") val manualOrder: Long = 0,
    @ColumnInfo(defaultValue = "0") val skips: Long = 0,
    @ColumnInfo(defaultValue = "0") val lastHeard: Long = 0,
    @ColumnInfo(defaultValue = "0") val waveSaved: Boolean = false
)

@Dao
interface Tracks {
    @Query("SELECT * FROM Track ORDER BY manualOrder, added, rowid")
    fun observe(): Flow<List<Track>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(track: Track): Long

    @Query("SELECT COALESCE(MAX(manualOrder), 0) + 1 FROM Track")
    suspend fun nextOrder(): Long

    @Query("UPDATE Track SET favorite = NOT favorite WHERE id = :id")
    suspend fun toggleFavorite(id: String)

    @Query("UPDATE Track SET waveSaved = NOT waveSaved WHERE id = :id")
    suspend fun toggleWaveSaved(id: String)

    @Query("UPDATE Track SET skips = MIN(20, skips + 1) WHERE id = :id AND :position < MIN(duration / 2, 30000)")
    fun skipInWave(id: String, position: Long)

    @Query("SELECT * FROM Track")
    fun forWave(): List<Track>

    @Query("UPDATE Track SET plays = plays + 1, skips = MAX(0, skips - 1), lastHeard = CAST(strftime('%s','now') AS INTEGER) * 1000 WHERE id = :id")
    fun countListen(id: String)

    @Query("UPDATE Track SET bytes = :size WHERE id = :id")
    suspend fun setSize(id: String, size: Long)

    @Query("UPDATE Track SET manualOrder = :rank WHERE id = :id")
    suspend fun rank(id: String, rank: Long)

    @Transaction
    suspend fun swap(first: Track, second: Track) {
        rank(first.id, second.manualOrder)
        rank(second.id, first.manualOrder)
    }

    @Query("DELETE FROM Track WHERE id = :id")
    suspend fun remove(id: String): Int
}

@Database(entities = [Track::class, Playlist::class], version = 4, exportSchema = false)
abstract class Library : RoomDatabase() {
    abstract fun tracks(): Tracks
    abstract fun playlists(): Playlists

    companion object {
        @Volatile private var shared: Library? = null

        fun open(context: Context): Library = shared ?: synchronized(this) {
            shared ?: Room.databaseBuilder(context.applicationContext, Library::class.java, "library.db")
                .addMigrations(addPlaylists, collectionMigration, waveMigration)
                .build().also { shared = it }
        }
    }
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
            val track = metadata(temp, uri, id).copy(
                bytes = temp.length(), manualOrder = tracks.nextOrder()
            )
            if (!temp.renameTo(local)) throw IOException()
            try {
                return kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    tracks.insert(track) != -1L
                }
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
