package app.offm

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CollectionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val earlier = Track("a", "Ёлка", "Группа", 12000, 10, true, 3, 250, 1)
    private val later = Track("b", "Апрель", "Яна", 12000, 20, false, 1, 200, 2)

    @Test
    fun filtersAndSortsWithoutChangingLibrary() {
        val songs = listOf(earlier, later)
        val titles = TrackIndex(songs, LibrarySort.TITLE)
        assertEquals(listOf(earlier), titles.search(" ГРУП  елк ", false))
        assertEquals(listOf(earlier), titles.search("", true))
        assertTrue(titles.search("Яна", true).isEmpty())
        assertEquals(later, TrackIndex(songs, LibrarySort.DATE).search("", false).first())
        assertEquals(later, titles.search("", false).first())
        assertEquals(earlier, TrackIndex(songs, LibrarySort.ARTIST).search("", false).first())
        assertEquals(earlier, TrackIndex(songs.reversed(), LibrarySort.PLAYS).search("", false).first())
    }

    @Test
    fun manualOrderFavoriteAndRemovalStayConsistent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, Library::class.java).build()
        val dao = db.tracks()
        val track = earlier.copy(id = UUID.randomUUID().toString())
        val file = context.audio(track.id)
        try {
            file.writeText("audio collection test")
            dao.insert(track)
            dao.insert(later)
            dao.swap(track, later)
            dao.toggleFavorite(track.id)
            withContext(Dispatchers.IO) { dao.countListen(track.id) }
            val items = dao.observe().first()
            assertEquals(later.id, items[0].id)
            assertFalse(items[1].favorite)
            assertEquals(4L, items[1].plays)
            assertEquals(3L, dao.nextOrder())
            context.removeTrack(dao, track, null)
            assertFalse(file.exists())
            assertEquals(later.id, dao.observe().first().single().id)
        } finally {
            db.close()
            file.delete()
        }
    }
}
