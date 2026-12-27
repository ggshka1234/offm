package app.offm

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var session: MediaSession

    private var released = false
    private lateinit var waveListener: WaveListener
    private val memory by lazy { PlaybackMemory(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val errors = object : Player.Listener {
        private var failures = 0

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val player = session.player
            failures++
            val id = player.currentMediaItem?.mediaId
            handler.post {
                if (released || player.playerError == null || player.currentMediaItem?.mediaId != id) return@post
                if (player.playWhenReady && failures < player.mediaItemCount &&
                    player.hasNextMediaItem() && player.repeatMode != Player.REPEAT_MODE_ONE) {
                    player.seekToNextMediaItem()
                    player.prepare()
                } else player.pause()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failures = 0
        }
    }

    private val listens = ListenCounter { id ->
        val db = Library.open(this)
        db.queryExecutor.execute { db.tracks().countListen(id) }
    }
    private var ticks = 0
    private val checkpoint = object : Runnable {
        override fun run() {
            if (!session.player.isPlaying) return
            listens.sample(session.player)
            if (++ticks % 5 == 0) memory.save(session.player)
            handler.postDelayed(this, 1000)
        }
    }

    // Some devices report jack removal without sending AUDIO_BECOMING_NOISY.
    private val wiredHeadset = object : BroadcastReceiver() {
        private var connected = false

        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != AudioManager.ACTION_HEADSET_PLUG) return
            val state = intent.getIntExtra("state", -1)
            if (connected && state == 0) session.player.pause()
            connected = state == 1
        }
    }

    private lateinit var effects: AudioOptions

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // A media button can restart the service without ever creating MainActivity.
    private val controls = object : MediaSession.Callback {
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            val job = serviceScope.launch {
                try {
                    val items = withContext(Dispatchers.IO) {
                        val tracks = Library.open(this@PlaybackService).tracks().observe().first()
                        tracks.filter { audio(it.id).isFile }.map { playbackItem(it) }
                    }
                    val player = mediaSession.player
                    if (items.isEmpty() || player.mediaItemCount > 0) {
                        result.setException(IllegalStateException("No pending playback to restore"))
                    } else {
                        result.set(memory.resumeQueue(player, items))
                    }
                } catch (e: CancellationException) {
                    result.cancel(false)
                    throw e
                } catch (e: Exception) {
                    result.setException(e)
                }
            }
            result.addListener(
                { if (result.isCancelled) job.cancel() },
                androidx.core.content.ContextCompat.getMainExecutor(this@PlaybackService)
            )
            return result
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val openPlayer = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player)
            .setCallback(controls)
            .setSessionActivity(openPlayer)
            .build()
        registerReceiver(wiredHeadset, IntentFilter(AudioManager.ACTION_HEADSET_PLUG))
        effects = AudioOptions(this, player)
        player.addListener(errors)
        player.addListener(memory)
        waveListener = WaveListener(player, memory, Library.open(this), handler)
        player.addListener(waveListener)
        player.addListener(listens)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handler.removeCallbacks(checkpoint)
                if (isPlaying) handler.postDelayed(checkpoint, 1000)
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        released = true
        serviceScope.cancel()
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(wiredHeadset)
        memory.save(session.player)
        waveListener.detach()
        session.player.removeListener(waveListener)
        session.player.removeListener(errors)
        session.player.removeListener(listens)
        session.player.removeListener(memory)
        effects.close()
        session.player.release()
        session.release()
        super.onDestroy()
    }
}
