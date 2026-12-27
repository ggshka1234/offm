package app.offm

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession

internal fun Context.playbackItem(track: Track): MediaItem =
    MediaItem.Builder()
        .setMediaId(track.id)
        .setUri(Uri.fromFile(audio(track.id)))
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .build())
        .build()

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackMemory(context: Context) : Player.Listener {
    private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    // Frequent position checkpoints must not rewrite a large queue every second.
    private val checkpoint = context.getSharedPreferences("transport", Context.MODE_PRIVATE)

    // IDs remain stable across imports and activity recreation.
    var playlistOnly: Boolean
        get() = prefs.getBoolean("playlistOnly", false)
        set(value) { prefs.edit().putBoolean("playlistOnly", value).apply() }

    val wave get() = prefs.contains("beforeWave")

    fun beginWave(player: MediaController) {
        if (wave) return
        val ids = (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId }
        prefs.edit().putString("beforeWave", ids)
            .putString("beforeId", player.currentMediaItem?.mediaId)
            .putLong("beforePosition", player.currentPosition.coerceAtLeast(0))
            .putInt("beforeRepeat", player.repeatMode)
            .putBoolean("beforeShuffle", player.shuffleModeEnabled)
            .putBoolean("beforeScoped", playlistOnly)
            .putBoolean("playlistOnly", true).apply()
    }

    fun endWave(player: MediaController, items: List<MediaItem>) {
        if (!wave) return
        player.pause()
        val byId = items.associateBy { it.mediaId }.toMutableMap()
        val previous = prefs.getString("beforeWave", "").orEmpty().split(',').mapNotNull { byId.remove(it) }
        val scoped = prefs.getBoolean("beforeScoped", false) && previous.isNotEmpty()
        val queue = if (scoped) previous else previous + byId.values
        val i = queue.indexOfFirst { it.mediaId == prefs.getString("beforeId", null) }
        prefs.edit().remove("beforeWave").putBoolean("playlistOnly", scoped).apply()
        player.repeatMode = prefs.getInt("beforeRepeat", Player.REPEAT_MODE_OFF)
        player.shuffleModeEnabled = prefs.getBoolean("beforeShuffle", false)
        if (queue.isEmpty()) player.clearMediaItems() else {
            player.setMediaItems(queue, i.coerceAtLeast(0), if (i < 0) 0L else prefs.getLong("beforePosition", 0))
            player.prepare()
        }
    }

    fun restore(player: MediaController, items: List<MediaItem>) {
        val saved = resumeQueue(player, items)
        player.setMediaItems(saved.mediaItems, saved.startIndex, saved.startPositionMs)
        player.prepare()
    }

    fun resumeQueue(player: Player, items: List<MediaItem>): MediaSession.MediaItemsWithStartPosition {
        val byId = items.associateBy { it.mediaId }.toMutableMap()
        val saved = prefs.getString("queue", null).orEmpty().split(',')
        val ordered = saved.mapNotNull { byId.remove(it) }
        if (ordered.isEmpty()) {
            prefs.edit().remove("beforeWave").apply()
            playlistOnly = false
        }
        val queue = if (playlistOnly) ordered else ordered + byId.values
        val savedState = if (checkpoint.contains("track")) checkpoint else prefs
        val index = queue.indexOfFirst { it.mediaId == savedState.getString("track", null) }
        val position = if (index >= 0) savedState.getLong("position", 0L) else 0L
        player.repeatMode = savedState.getInt("repeat", Player.REPEAT_MODE_OFF)
        player.shuffleModeEnabled = savedState.getBoolean("shuffle", false)
        return MediaSession.MediaItemsWithStartPosition(queue, index.coerceAtLeast(0), position)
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
        checkpoint.edit()
            .putString("track", track.mediaId)
            .putLong("position", position.coerceAtLeast(0L))
            .putInt("repeat", player.repeatMode)
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .apply()
    }
}
