package app.offm

import android.content.ContextWrapper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.FlagSet
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ResumeTest {
    @Test
    fun mediaButtonRestoresOnlySavedPlaylistAndPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val isolated = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("test-resume-$name", mode)
        }
        fun item(id: String) = MediaItem.Builder().setMediaId(id).setUri("file:///$id").build()

        instrumentation.runOnMainSync {
            val player = ExoPlayer.Builder(app).build()
            try {
                val memory = PlaybackMemory(isolated)
                memory.playlistOnly = true

                player.setMediaItems(listOf(item("b"), item("lost"), item("a")), 2, 4200L)
                player.repeatMode = Player.REPEAT_MODE_ALL
                player.shuffleModeEnabled = true
                memory.onEvents(player, Player.Events(FlagSet.Builder().add(Player.EVENT_TIMELINE_CHANGED).build()))
                player.clearMediaItems()
                player.repeatMode = Player.REPEAT_MODE_OFF
                player.shuffleModeEnabled = false

                val restored = PlaybackMemory(isolated).resumeQueue(
                    player, listOf(item("a"), item("new"), item("b"))
                )
                assertEquals(listOf("b", "a"), restored.mediaItems.map { it.mediaId })
                assertEquals(1, restored.startIndex)
                assertEquals(4200L, restored.startPositionMs)
                assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
                assertEquals(true, player.shuffleModeEnabled)
            } finally {
                player.release()
            }
        }
    }
}
