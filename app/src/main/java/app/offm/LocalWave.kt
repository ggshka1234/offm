package app.offm

import androidx.media3.common.Player
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.os.Handler
import kotlin.math.ln
import kotlin.random.Random

val waveMigration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (field in listOf("skips", "lastHeard", "waveSaved")) {
            db.execSQL("ALTER TABLE Track ADD COLUMN $field INTEGER NOT NULL DEFAULT 0")
        }
    }
}

object LocalWave {
    // Listen history boosts related artists but gives recently heard songs a rest.
    fun rank(library: List<Track>, previous: String?, now: Long = System.currentTimeMillis(),
             random: Random = Random.Default): List<Track> {
        val artists = mutableMapOf<String, Double>()
        val keys = library.associate { it.id to normalized(it.artist) }
        for (track in library) {
            val artist = keys.getValue(track.id)
            if (artist.isBlank() || artist.startsWith("неизвестный")) continue
            val affinity = (if (track.favorite) 2.0 else 0.0) +
                ln(1.0 + track.plays) - track.skips.coerceAtMost(4) * .65
            artists[artist] = (artists[artist] ?: 0.0) + affinity
        }
        // Weighted draw without replacement. Never compare random numbers in a comparator.
        val weighted = library.distinctBy { it.id }.map { track ->
            val days = (now - track.lastHeard).coerceAtLeast(0) / 86_400_000.0
            val recent = if (track.lastHeard == 0L) 1.0 else (.12 + days / 7).coerceAtMost(1.0)
            val signal = 1.0 + (if (track.favorite) 5.0 else 0.0) +
                (if (track.waveSaved) 2.0 else 0.0) + ln(1.0 + track.plays) +
                (if (track.plays == 0L) 1.0 else 0.0) +
                (artists[keys.getValue(track.id)] ?: 0.0).coerceIn(-.7, 3.0)
            val weight = signal * recent / (1.0 + track.skips * 3.0)
            track to -ln(1.0 - random.nextDouble()) / weight
        }
        return weighted.sortedBy { it.second }.map { it.first }.toMutableList().apply {
            if (size > 1 && first().id == previous) add(removeAt(0))
        }
    }
}

// Re-evaluate the next suggestion without replacing the playing item or losing its position.
class WaveListener(
    private val player: Player,
    private val memory: PlaybackMemory,
    private val db: Library,
    private val main: Handler
) : Player.Listener {
    private var revision = 0
    fun detach() { revision++ }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (!memory.wave || reason != Player.DISCONTINUITY_REASON_SEEK ||
            oldPosition.mediaItemIndex == newPosition.mediaItemIndex || !player.playWhenReady) return
        val old = oldPosition.mediaItem ?: return
        db.queryExecutor.execute { db.tracks().skipInWave(old.mediaId, oldPosition.positionMs) }
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        revision++
        if (!memory.wave || mediaItem == null || player.mediaItemCount < 3) return
        val ticket = revision
        val current = mediaItem.mediaId
        db.queryExecutor.execute {
            val order = LocalWave.rank(db.tracks().forWave(), current)
            main.post {
                if (ticket != revision || !memory.wave || player.currentMediaItem?.mediaId != current) return@post
                val count = player.mediaItemCount
                val next = (player.currentMediaItemIndex + 1) % count
                val available = (next until count).associateBy { player.getMediaItemAt(it).mediaId }
                val choice = order.firstNotNullOfOrNull { available[it.id] } ?: return@post
                if (choice != next) player.moveMediaItem(choice, next)
            }
        }
    }
}
