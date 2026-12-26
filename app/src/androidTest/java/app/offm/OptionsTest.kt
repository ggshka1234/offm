package app.offm

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OptionsTest {
    @Test
    fun roundtripAndDisabledDefaults() {
        val profile = Tuning(true, -10, 2, 10, 3, 2, 115, true)
        val serialized = profile.json().toString()
        assertEquals(profile, Tuning.parse(serialized))
        assertFalse(serialized.contains("until"))
        assertFalse(serialized.contains("track"))
        val defaults = Tuning()
        assertFalse(defaults.eq || defaults.backup)
        assertEquals(0, defaults.fade)
        assertEquals(100, defaults.size)
        assertEquals(0, defaults.palette)
    }

    @Test
    fun rejectInvalidBeforeApplying() {
        for (invalid in listOf("{}", Tuning().json().put("offm", 2).toString(),
            Tuning().json().put("size", 0).toString(), Tuning().json().put("bass", 200).toString(),
            Tuning().json().put("fade", -1).toString())) {
            assertTrue(runCatching { Tuning.parse(invalid) }.isFailure)
        }
    }
}
