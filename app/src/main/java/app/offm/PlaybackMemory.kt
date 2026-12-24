package app.offm

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController

class PlaybackMemory(context: Context) : Player.Listener {
    private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    // IDs remain stable across imports and activity recreation.
    var playlistOnly: Boolean
        get() = prefs.getBoolean("playlistOnly", false)
        set(value) { prefs.edit().putBoolean("playlistOnly", value).apply() }

    fun restore(player: MediaController, items: List<MediaItem>) {
        val byId = items.associateBy { it.mediaId }.toMutableMap()
        val saved = prefs.getString("queue", null).orEmpty().split(',')
        val ordered = saved.mapNotNull { byId.remove(it) }
        if (ordered.isEmpty()) playlistOnly = false
        val queue = if (playlistOnly) ordered else ordered + byId.values
        val index = queue.indexOfFirst { it.mediaId == prefs.getString("track", null) }
        val position = if (index >= 0) prefs.getLong("position", 0L) else 0L
        player.setMediaItems(queue, index.coerceAtLeast(0), position)
        player.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
        player.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
        player.prepare()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            val ids = (0 until player.mediaItemCount).joinToString(",") {
                player.getMediaItemAt(it).mediaId
            }
            prefs.edit().putString("queue", ids).apply()
        }
        save(player)
    }

    fun save(player: Player) {
        val track = player.currentMediaItem ?: return
        val position = if (player.playbackState == Player.STATE_ENDED) 0L else player.currentPosition
        prefs.edit()
            .putString("track", track.mediaId)
            .putLong("position", position.coerceAtLeast(0L))
            .putInt("repeat", player.repeatMode)
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .apply()
    }
}
