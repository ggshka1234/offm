package app.offm

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import java.text.Normalizer
import java.util.Locale

// A playlist is an ordered snapshot. Replacing it never changes the audio library.
@Entity
data class Playlist(
    @PrimaryKey val id: String,
    val name: String,
    val source: String?,
    val entries: String
) {
    fun songs(): List<Song> {
        val array = JSONArray(entries)
        return List(array.length()) { i ->
            val row = array.getJSONArray(i)
            Song(row.getString(0), row.getString(1))
        }
    }
}

@Dao
interface Playlists {
    @Query("SELECT * FROM Playlist ORDER BY rowid DESC")
    fun observe(): Flow<List<Playlist>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(playlist: Playlist)
}

val addPlaylists = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS Playlist (
            id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL,
            source TEXT, entries TEXT NOT NULL)""")
    }
}

private val spaces = Regex("[\\s\\p{Z}]+")
fun normalized(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).replace('ё', 'е').replace('—', '-').replace('–', '-')
    .replace(spaces, " ").trim()

data class Song(val artist: String, val title: String) {
    fun key() = normalized(artist) to normalized(title)
}

data class MatchedSong(val song: Song, val local: Track?)
data class MatchedPlaylist(val playlist: Playlist, val rows: List<MatchedSong>) {
    val playable = rows.mapNotNull { it.local }.distinctBy { it.id }
}

fun matchPlaylists(context: Context, library: List<Track>, playlists: List<Playlist>): List<MatchedPlaylist> {
    if (playlists.isEmpty()) return emptyList()
    val local = mutableMapOf<Pair<String, String>, Track>()
    for (track in library) {
        if (!context.audio(track.id).isFile) continue
        val fromName = if (track.artist == "Неизвестный исполнитель") parseLine(track.title) else null
        val song = fromName ?: Song(track.artist, track.title)
        local.putIfAbsent(song.key(), track)
    }
    return playlists.map { playlist ->
        MatchedPlaylist(playlist, playlist.songs().map { MatchedSong(it, local[it.key()]) })
    }
}

data class ParsedList(val songs: List<Song>, val duplicates: Int) {
    fun encode(): String {
        val rows = JSONArray()
        for (song in songs) rows.put(JSONArray().put(song.artist).put(song.title))
        val encoded = rows.toString()
        // Keep the entire snapshot below the SQLite cursor window on older Android.
        require(encoded.toByteArray().size <= 1_500_000) {
            "Слишком много данных. Разделите плейлист на несколько списков."
        }
        return encoded
    }
}

private val separator = Regex("\\s+[-–—]\\s+|\\t+")

private fun parseLine(line: String): Song? {
    val parts = separator.split(line, limit = 2)
    if (parts.size != 2) return null
    return Song(parts[0].trim(), parts[1].trim())
}

private fun csvRow(line: String, delimiter: Char): List<String> {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i++]
        when {
            c == '"' && quoted && line.getOrNull(i) == '"' -> {
                field.append(c)
                i++
            }
            c == '"' -> quoted = !quoted
            c == delimiter && !quoted -> {
                fields.add(field.toString().trim())
                field.clear()
            }
            else -> field.append(c)
        }
    }
    require(!quoted) { "В CSV есть незакрытая кавычка" }
    return fields + field.toString().trim()
}

private val yandexList = Regex(
    """(?i)https?://music\.yandex\.(?:ru|com|by|kz|uz)/(?:playlists/[\w.-]+|users/[^/\s]+/playlists/\d+|iframe/playlist/[^/\s]+/\d+)"""
)

// Only the public playlist path can be copied. Drop query parameters and sharing tokens.
fun playlistLink(text: String): String? = yandexList.find(text)?.value

fun parsePlaylist(text: String): ParsedList {
    require(text.length <= 4_000_000 && '\u0000' !in text && '\uFFFD' !in text) {
        "Нужен текст в UTF-8 размером до 4 МБ"
    }
    val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith('#') }.take(20001).toList()
    require(lines.isNotEmpty() && lines.size <= 20000) { "Выберите список от 1 до 20 000 строк" }
    val first = lines.first()
    require(!first.startsWith("http", true) && !first.contains("music.yandex.")) {
        "Ссылка Яндекс Музыки не содержит списка треков. Выберите экспорт CSV или вставьте список."
    }
    val titles = setOf("title", "track", "track name", "track title", "song name", "название", "трек", "название трека")
    val artists = setOf("artist", "artists", "artist name", "artist name(s)", "artist(s)", "исполнитель", "исполнители", "артист")
    val delimiter = if (parseLine(first) != null && '\t' !in first && ',' !in first && ';' !in first) null else listOf(',', ';', '\t').firstOrNull { d ->
        val header = csvRow(first, d).map(::normalized)
        header.any { it in titles } && header.any { it in artists }
    }
    val header = delimiter?.let { csvRow(first, it).map(::normalized) }.orEmpty()
    val artistColumn = header.indexOfFirst { it in artists }
    val titleColumn = header.indexOfFirst { it in titles }
    val unique = linkedMapOf<Pair<String, String>, Song>()
    val start = if (delimiter == null) 0 else 1
    for (i in start until lines.size) {
        val line = lines[i]
        val song = if (delimiter == null) parseLine(line) else {
            val fields = csvRow(line, delimiter)
            Song(fields.getOrNull(artistColumn).orEmpty(), fields.getOrNull(titleColumn).orEmpty())
        }
        require(song != null && song.title.isNotBlank() && song.artist.isNotBlank() &&
            song.title.length <= 1024 && song.artist.length <= 1024) {
            "Проверьте запись №${i + 1}. Нужны исполнитель и название."
        }
        unique.putIfAbsent(song.key(), song)
    }
    require(unique.isNotEmpty()) { "В списке нет треков" }
    return ParsedList(unique.values.toList(), lines.size - start - unique.size)
}
