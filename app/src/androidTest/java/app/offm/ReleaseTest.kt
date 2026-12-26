package app.offm

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReleaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test
    fun largePlaylistAndQueue() {
        val n = 10000
        val started = SystemClock.elapsedRealtime()
        val csv = buildString {
            appendLine("title,artist")
            repeat(n) { appendLine("Запись $it,Исполнитель ${it % 100}") }
            appendLine("Запись 0,Исполнитель 0")
        }
        val parsed = parsePlaylist(csv)
        assertEquals(1, parsed.duplicates)
        val playlist = Playlist("large", "Тест", null, parsed.encode())
        val db = Room.inMemoryDatabaseBuilder(app, Library::class.java).build()
        try {
            runBlocking {
                db.playlists().save(playlist)
                val restored = db.playlists().observe().first().single().songs()
                assertEquals(n, restored.size)
                assertEquals(parsed.songs, restored)
            }
        } finally { db.close() }
        val parsedAt = SystemClock.elapsedRealtime()
        val tracks = List(n) { i -> Track(i.toString(), "Запись $i", "Исполнитель ${i%100}", 90000, i.toLong()) }
        val index = TrackIndex(tracks, LibrarySort.ARTIST)
        assertEquals(100, index.search("исполнитель 3 ", false).count { it.artist == "Исполнитель 3" })
        val indexed = SystemClock.elapsedRealtime()
        repeat(30) { assertTrue(index.search("запись 9999", false).single().id == "9999") }
        val searched = SystemClock.elapsedRealtime()
        assertEquals(n, LocalWave.rank(tracks, "42").distinctBy { it.id }.size)
        val media = tracks.map { MediaItem.Builder().setMediaId(it.id)
            .setUri(android.net.Uri.fromFile(app.audio(it.id))).build() }
        val loaded = SystemClock.elapsedRealtime()
        instrumentation.runOnMainSync {
            val player = ExoPlayer.Builder(app).build()
            try {
                player.setMediaItems(media)
                assertEquals(n, player.mediaItemCount)
                player.seekTo(n - 1, 0)
                assertEquals("9999", player.currentMediaItem?.mediaId)
                player.moveMediaItem(n - 1, 0)
                assertEquals("9999", player.getMediaItemAt(0).mediaId)
                player.removeMediaItem(0)
                assertEquals(n - 1, player.mediaItemCount)
                player.clearMediaItems()
            } finally { player.release() }
        }
        Log.i("OffmQA", "n=$n csvRoomMs=${parsedAt - started} indexMs=${indexed - parsedAt} " +
            "search30Ms=${searched - indexed} queueMs=${SystemClock.elapsedRealtime()-loaded} pss=${Debug.getPss()}")
    }
}
