package app.offm

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WaveTest {
    private val a = Track("a", "Первый", "Артист", 60000, 0)
    private val b = a.copy(id = "b", title = "Второй", artist = "Другой")

    @Test
    fun coversAllIdsAndAvoidsImmediateRepeat() {
        assertTrue(LocalWave.rank(emptyList(), null).isEmpty())
        assertEquals(listOf(a), LocalWave.rank(listOf(a), a.id))
        val ranked = LocalWave.rank(listOf(a, b, a), a.id)
        assertEquals(listOf(b, a), ranked)
    }

    @Test
    fun feedbackIsLocalAndEarlySkipsDecay() = kotlinx.coroutines.runBlocking {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val db = androidx.room.Room.inMemoryDatabaseBuilder(app, Library::class.java).build()
        try {
            val dao = db.tracks()
            dao.insert(a)
            dao.toggleWaveSaved(a.id)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dao.skipInWave(a.id, 1000)
                dao.skipInWave(a.id, 40000)
                val skipped = dao.forWave().single()
                assertEquals(1L, skipped.skips)
                assertTrue(skipped.waveSaved)
                assertFalse(skipped.favorite)
                dao.countListen(a.id)
                val heard = dao.forWave().single()
                assertTrue(heard.lastHeard > 0)
                assertEquals(0L, heard.skips)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun preferencesAffectRanking() {
        val now = 1_800_000_000_000L
        fun first(candidate: Track) = (0 until 400).count {
            LocalWave.rank(listOf(candidate, b), null, now, Random(it)).first().id == a.id
        }
        val baseline = first(a)
        assertTrue(first(a.copy(favorite = true)) > baseline)
        assertTrue(first(a.copy(waveSaved = true)) > baseline)
        assertTrue(first(a.copy(skips = 3)) < baseline)
        assertTrue(first(a.copy(plays = 5)) > baseline)
        assertTrue(first(a.copy(plays = 5, lastHeard = now)) < baseline)
    }
}
