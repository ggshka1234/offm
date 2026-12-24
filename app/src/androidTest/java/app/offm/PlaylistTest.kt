package app.offm

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun acceptsYandexShareTextWithoutTrackingParameters() {
        val link = "https://music.yandex.ru/playlists/abc-123"
        assertEquals(link, playlistLink("Слушайте плейлист $link?utm_source=share"))
        assertNull(playlistLink("https://music.yandex.ru.example.org/playlists/abc"))
        assertNull(playlistLink("Исполнитель — Трек"))
    }

    @Test
    fun soundiizKeepsOrderAndDropsOnlyRepeatedPairs() {
        val csv = "\uFEFFtitle,artist,album,isrc,platform,trackId,duration,addedDate,addedBy,url\r\n" +
            "\"A, B\",\"Автор\",,,Yandex Music,1,,,,\r\n" +
            "\"Альбом \"\"Я\"\"\",Кто-то,,,Yandex Music,2,,,,\r\n" +
            "\"a,   b\",АВТОР,,,Yandex Music,1,,,,\r\n" +
            "\"A, B\",Другой,,,Yandex Music,3,,,,"
        val parsed = parsePlaylist(csv)
        assertEquals(1, parsed.duplicates)
        assertEquals(listOf(Song("Автор", "A, B"), Song("Кто-то", "Альбом \"Я\""),
            Song("Другой", "A, B")), parsed.songs)
    }

    @Test
    fun textAndRussianColumnsMatch() {
        val text = parsePlaylist("Артист — Трек-1\nДругой - Песня")
        assertEquals(text, parsePlaylist("Исполнитель;Название\nАртист;Трек-1\nДругой;Песня"))
        assertEquals(text, parsePlaylist("Артист\tТрек-1\nДругой\tПесня"))
    }

    @Test
    fun rejectsPartialListsAndBareLinks() {
        for (invalid in listOf("", "https://music.yandex.ru/playlists/test", "artist,title",
            "A - B\nнеполная строка", "artist,title\nA,\"B")) {
            assertTrue(runCatching { parsePlaylist(invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun replaceAndRematchWithoutDuplicatingAudio() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, Library::class.java).build()
        val track = Track(java.util.UUID.randomUUID().toString(), "Всё", "Группа", 1000, 0)
        val file = context.audio(track.id)
        try {
            val dao = db.playlists()
            val original = Playlist("mix", "Mix", null, parsePlaylist("Группа — Все\nА — Б").encode())
            dao.save(original)
            dao.save(original)
            assertEquals(1, dao.observe().first().size)
            val library = listOf(track)
            fun match() = matchPlaylists(context, library, listOf(original)).single()
            assertTrue(match().playable.isEmpty())
            file.writeText("test fixture for file presence")
            assertEquals(track, match().rows.first().local)
            assertNull(match().rows.last().local)
            dao.save(original.copy(entries = parsePlaylist("А — Б\nГруппа — Все").encode()))
            assertEquals(listOf("Б", "Все"), dao.observe().first().single().songs().map { it.title })
            assertTrue(file.exists())
        } finally {
            file.delete()
            db.close()
        }
    }
}
