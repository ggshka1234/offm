package app.offm

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer

@androidx.media3.common.util.UnstableApi
class AudioOptions(private val context: Context, private val player: ExoPlayer) :
    Player.Listener, SharedPreferences.OnSharedPreferenceChangeListener {
    private val handler = Handler(Looper.getMainLooper())
    private val options = Options.open(context)
    private var tuning = options.value
    private var eq: Equalizer? = null
    private var preview: ExoPlayer? = null
    private var previewEq: Equalizer? = null
    private var windowMs = 0L
    private val timeout = object : Runnable {
        override fun run() {
            if (options.until == 0L) return
            val remaining = options.until - SystemClock.elapsedRealtime()
            if (remaining > 0) handler.postDelayed(this, remaining)
            else {
                player.pause()
                options.timer(0)
            }
        }
    }

    init {
        options.prefs.registerOnSharedPreferenceChangeListener(this)
        player.addListener(this)
        applyProfile()
        timeout.run()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        when (key) {
            "profile" -> applyProfile()
            "until" -> {
                handler.removeCallbacks(timeout)
                timeout.run()
            }
        }
    }

    private fun applyProfile() {
        val old = tuning
        tuning = options.read()
        if (old.fade != tuning.fade) {
            cancelMix()
            schedule()
        }
        applyEq()
    }

    private fun equalizer(id: Int, effect: Equalizer?): Equalizer? {
        if (!tuning.eq || id <= 0) {
            effect?.release()
            return null
        }
        val value = effect ?: Equalizer(0, id)
        try {
            val range = value.bandLevelRange
            for (i in 0 until value.numberOfBands.toInt()) {
                val band = i.toShort()
                val hz = value.getCenterFreq(band) / 1000
                val gain = when {
                    hz < 400 -> tuning.bass
                    hz < 3000 -> tuning.mid
                    else -> tuning.high
                }
                value.setBandLevel(band, (gain * 100).coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            }
            value.enabled = true
            check(value.enabled)
            return value
        } catch (e: RuntimeException) {
            if (effect == null) value.release()
            throw e
        }
    }

    private fun applyEq() {
        options.eqError = false
        try {
            eq = equalizer(player.audioSessionId, eq)
            preview?.let { previewEq = equalizer(it.audioSessionId, previewEq) }
        } catch (_: RuntimeException) {
            options.eqError = true
            eq?.release()
            previewEq?.release()
            eq = null
            previewEq = null
        }
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        eq?.release()
        eq = null
        applyEq()
    }

    private fun cancelMix() {
        handler.removeCallbacks(tick)
        previewEq?.release()
        previewEq = null
        preview?.release()
        preview = null
        player.volume = 1f
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_TIMELINE_CHANGED,
            Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
            val overlap = preview
            val resume = if (overlap != null && events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) &&
                player.currentMediaItem?.mediaId == overlap.currentMediaItem?.mediaId &&
                player.currentPosition < 100) overlap.currentPosition else 0L
            cancelMix()
            if (resume > 0) player.seekTo(resume)
            schedule()
        }
    }

    private fun schedule() {
        if (!player.isPlaying || tuning.fade == 0 || !player.hasNextMediaItem() ||
            player.duration <= 0 || player.repeatMode == Player.REPEAT_MODE_ONE) return
        windowMs = minOf(tuning.fade * 1000L, player.duration / 2)
        val delay = player.duration - player.currentPosition - windowMs - 800
        handler.postDelayed(tick, delay.coerceAtLeast(0))
    }

    // Only the session player takes audio focus. The secondary decoder exists for the overlap only.
    private val tick = object : Runnable {
        override fun run() {
            if (!player.isPlaying || !player.hasNextMediaItem()) {
                cancelMix()
                return
            }
            val left = player.duration - player.currentPosition
            if (left > windowMs + 900) {
                schedule()
                return
            }
            val next = player.getMediaItemAt(player.nextMediaItemIndex)
            if (next.localConfiguration?.uri?.scheme != "file") return
            val other = preview ?: ExoPlayer.Builder(context)
                .setAudioAttributes(AudioAttributes.DEFAULT, false)
                .build().also { second ->
                    preview = second
                    second.volume = 0f
                    second.addListener(object : Player.Listener {
                        override fun onAudioSessionIdChanged(audioSessionId: Int) {
                            if (preview === second && tuning.eq) applyEq()
                        }
                        override fun onPlayerError(error: PlaybackException) {
                            handler.post {
                                if (preview === second) {
                                    options.fadeError = true
                                    cancelMix()
                                }
                            }
                        }
                    })
                    second.setMediaItem(next)
                    second.prepare()
                }
            val span = if (other.duration > 0) minOf(windowMs, other.duration / 2) else windowMs
            if (left <= span && span > 0 && other.playbackState == Player.STATE_READY) {
                val fraction = (1f - left.toFloat() / span).coerceIn(0f, 1f)
                other.volume = fraction
                if (!other.playWhenReady) other.play()
                player.volume = 1f - fraction
            }
            handler.postDelayed(this, 50)
        }
    }

    fun close() {
        options.prefs.unregisterOnSharedPreferenceChangeListener(this)
        handler.removeCallbacksAndMessages(null)
        player.removeListener(this)
        cancelMix()
        eq?.release()
        eq = null
        options.timer(0)
    }
}
