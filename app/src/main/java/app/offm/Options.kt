package app.offm

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import org.json.JSONObject

internal object Palette {
    val colors = listOf(Color(0xFFFFDB65), Color(0xFFA8DEFF), Color(0xFFB6F4BC), Color(0xFFFFADBF))
    var background by mutableStateOf(Color(0xFF131417))
    var accent by mutableStateOf(colors.first())
    var size by mutableIntStateOf(100)
}

data class Tuning(
    val eq: Boolean = false,
    val bass: Int = 0, val mid: Int = 0, val high: Int = 0,
    val fade: Int = 0, val palette: Int = 0, val size: Int = 100,
    val backup: Boolean = false
) {
    fun json() = JSONObject().put("offm", 1).put("eq", eq)
        .put("bass", bass).put("mid", mid).put("high", high)
        .put("fade", fade).put("palette", palette).put("size", size).put("backup", backup)

    companion object {
        fun parse(source: String): Tuning {
            val json = JSONObject(source)
            require(json.getInt("offm") == 1)
            val value = Tuning(json.getBoolean("eq"), json.getInt("bass"), json.getInt("mid"),
                json.getInt("high"), json.getInt("fade"), json.getInt("palette"), json.getInt("size"),
                json.getBoolean("backup"))
            require(value.palette in Palette.colors.indices && value.size in listOf(70, 85, 100, 115)
                && value.fade in 0..8 && listOf(value.bass, value.mid, value.high).all { it in -10..10 })
            return value
        }
    }
}

class Options private constructor(app: Context) {
    companion object {
        @Volatile private var shared: Options? = null
        fun open(context: Context) = shared ?: synchronized(this) {
            shared ?: Options(context.applicationContext).also { shared = it }
        }
    }
    private val resolver = app.contentResolver
    private val collection = app.getSharedPreferences("collection", Context.MODE_PRIVATE)
    val prefs = app.getSharedPreferences("audio_options", Context.MODE_PRIVATE)
    var restoredSort by mutableStateOf<String?>(null)
    var value by mutableStateOf(read())
        private set
    var eqError by mutableStateOf(false)
    var fadeError by mutableStateOf(false)
    var until by mutableLongStateOf(0L)

    init { style(value) }

    fun read() = runCatching { Tuning.parse(prefs.getString("profile", null) ?: return Tuning()) }
        .getOrDefault(Tuning())

    fun style(tuning: Tuning) {
        Palette.accent = Palette.colors[tuning.palette]
        Palette.size = tuning.size
        Palette.background = when (tuning.palette) {
            1 -> Color(0xFF0C1521)
            2 -> Color(0xFF0E1916)
            3 -> Color(0xFF1E1119)
            else -> Color(0xFF131417)
        }
    }

    fun change(tuning: Tuning) {
        prefs.edit().putString("profile", tuning.json().toString()).apply()
        value = tuning
        style(tuning)
    }

    fun timer(minutes: Int) {
        until = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
        if (minutes > 0) prefs.edit().putLong("until", until).apply()
        else prefs.edit().remove("until").apply()
    }

    // Only preferences, never credentials, media, playback history or a running timer.
    fun export(uri: Uri) {
        check(value.backup)
        val sort = collection.getString("sort", null)
        val data = value.json().put("sort", sort).toString(2)
        checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(data) }
    }

    fun restore(uri: Uri): Pair<Tuning, String?> {
        check(value.backup)
        val source = checkNotNull(resolver.openInputStream(uri)).bufferedReader().use {
            val buf = CharArray(16385)
            var length = 0
            while (length < buf.size) {
                val n = it.read(buf, length, buf.size - length)
                if (n < 0) break
                length += n
            }
            require(length in 1 until buf.size)
            String(buf, 0, length)
        }
        val sort = JSONObject(source).optString("sort").takeIf { id -> LibrarySort.entries.any { it.name == id } }
        return Tuning.parse(source) to sort
    }

    fun applyBackup(data: Pair<Tuning, String?>) {
        data.second?.let { collection.edit().putString("sort", it).apply() }
        restoredSort = data.second
        change(data.first)
    }
}
