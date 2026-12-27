package app.offm

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.*
import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

class PlayerModel(app: Application) : AndroidViewModel(app) {
    private val database = Library.open(app)
    val options = Options.open(app)
    val playlists = PlaylistImport(app, database, viewModelScope)
    private val memory = PlaybackMemory(app)
    private val tracks = database.tracks()
    private val importer = Importer(app, tracks)
    val messages = Channel<String>(Channel.BUFFERED)
    var library by mutableStateOf(emptyList<Track>())
        private set
    var importing by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var index by mutableIntStateOf(0)
        private set
    var position by mutableLongStateOf(0L)
        private set

    var queue by mutableStateOf(emptyList<Track>())
        private set
    var shuffled by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var canSkipBack by mutableStateOf(false)
        private set
    var canSkipForward by mutableStateOf(false)
        private set

    private val connection = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()
    private var controller: MediaController? = null

    private var queueIndices = emptyMap<String, Int>()
    // Shuffle changes display order, while seekTo always takes the timeline index.
    private var timelineIndices = emptyMap<String, Int>()
    var foreground = false
        set(value) {
            field = value
            controller?.let(::syncProgress)
        }
    private var progressJob: Job? = null
    private var knownTracks = emptyMap<String, Track>()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            update(player, events.containsAny(
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED
            ))
        }

        override fun onPlayerError(error: PlaybackException) {
            messages.trySend("Не удалось воспроизвести файл. Проверьте его в коллекции.")
        }
    }

    init {
        connection.addListener({
            if (viewModelScope.isActive && !connection.isCancelled) {
                try {
                    connect(app, connection.get())
                } catch (e: java.util.concurrent.ExecutionException) {
                    messages.trySend("Не удалось подключиться к плееру")
                }
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun connect(app: Application, player: MediaController) {
        controller = player
        player.addListener(listener)
        update(player)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                app.recoverCollection(tracks, tracks.observe().first())
            }
            tracks.observe().conflate().collect { changed ->
                // Batch Room emissions during multi-file imports instead of rebuilding the timeline per file.
                val list = if (importing) {
                    while (importing) delay(100)
                    tracks.observe().first()
                } else changed
                if (list == library && player.mediaItemCount > 0) return@collect
                val lookup = withContext(Dispatchers.Default) { list.associateBy { it.id } }
                val valid = lookup.keys
                val sameMembers = knownTracks.keys == valid
                knownTracks = lookup
                if (sameMembers && player.mediaItemCount > 0) {
                    library = list
                    queue = queue.mapNotNull { lookup[it.id] }
                    update(player, false)
                    return@collect
                }
                for (i in player.mediaItemCount - 1 downTo 0) {
                    if (player.getMediaItemAt(i).mediaId !in valid) player.removeMediaItem(i)
                }
                val known = (0 until player.mediaItemCount).mapTo(hashSetOf()) {
                    player.getMediaItemAt(it).mediaId
                }
                library = list
                if (inWave && list.isEmpty()) stopWave()
                if (list.isNotEmpty() && player.mediaItemCount == 0) {
                    player.pause()
                    memory.restore(player, list.map(::item))
                    inWave = memory.wave
                } else if (!memory.playlistOnly || inWave) {
                    val additions = list.filterNot { it.id in known }.map(::item)
                    if (additions.isNotEmpty()) player.addMediaItems(additions)
                }
                update(player)
            }
        }
    }

    private fun syncProgress(player: Player) {
        if (!foreground || !player.isPlaying) {
            progressJob?.cancel()
            progressJob = null
            return
        }
        if (progressJob?.isActive == true) return
        progressJob = viewModelScope.launch {
            while (isActive) {
                position = player.currentPosition
                delay(250L)
            }
        }
    }

    private fun update(player: Player, refreshQueue: Boolean = true) {
        shuffled = player.shuffleModeEnabled
        repeatMode = player.repeatMode
        canSkipBack = player.hasPreviousMediaItem()
        canSkipForward = player.hasNextMediaItem()
        if (refreshQueue) {
            val byId = knownTracks
            val indices = HashMap<String, Int>(library.size)
            val timeline = player.currentTimeline
            val positions = if (shuffled) HashMap<String, Int>(library.size) else indices
            queue = buildList {
                var i = timeline.getFirstWindowIndex(shuffled)
                while (i != C.INDEX_UNSET) {
                    byId[player.getMediaItemAt(i).mediaId]?.let {
                        indices[it.id] = size
                        add(it)
                        if (shuffled) positions[it.id] = i
                    }
                    i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffled)
                }
            }
            queueIndices = indices
            timelineIndices = positions
        }
        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        index = queueIndices[player.currentMediaItem?.mediaId] ?: 0
        position = player.currentPosition
        syncProgress(player)
    }

    fun importFiles(files: List<Uri>) {
        if (importing || files.isEmpty()) return
        importing = true
        viewModelScope.launch {
            var added = 0
            var failed = 0
            try {
                withContext(Dispatchers.IO) {
                    for (uri in files) {
                        ensureActive()
                        try {
                            if (importer.add(uri)) added++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed++
                        }
                    }
                }
                val duplicates = files.size - added - failed
                messages.send("Добавлено: $added · Повторов: $duplicates · Ошибок: $failed")
            } finally {
                importing = false
            }
        }
    }

    var inWave by mutableStateOf(memory.wave)
        private set
    var waveScreen by mutableStateOf(false)

    private var waveJob: Job? = null

    fun startWave() {
        val player = controller ?: return
        if (library.isEmpty()) return
        val last = player.currentMediaItem?.mediaId.takeIf { player.isPlaying || inWave }
        val snapshot = library
        waveJob?.cancel()
        waveJob = viewModelScope.launch {
            val ranked = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                LocalWave.rank(snapshot.filter { app.audio(it.id).isFile }, last)
            }
            if (ranked.isEmpty()) {
                messages.trySend("В коллекции нет доступных файлов")
                return@launch
            }
            if (library !== snapshot) {
                messages.trySend("Коллекция изменилась. Запустите волну ещё раз.")
                return@launch
            }
            memory.beginWave(player)
            inWave = true
            player.shuffleModeEnabled = false
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.setMediaItems(ranked.map(::item), 0, 0)
            player.prepare()
            player.play()
        }
    }

    fun stopWave() {
        waveJob?.cancel()
        val player = controller ?: return
        if (!inWave) return
        inWave = false
        memory.endWave(player, library.map(::item))
    }

    fun saveWave(track: Track) {
        viewModelScope.launch { tracks.toggleWaveSaved(track.id) }
    }

    fun shuffle() {
        if (inWave) return
        controller?.shuffleModeEnabled = !shuffled
    }

    fun cycleRepeat() {
        if (inWave) return
        controller?.repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun skip(forward: Boolean) {
        val player = controller ?: return
        if (forward) player.seekToNextMediaItem() else player.seekToPreviousMediaItem()
    }

    fun moveUp(i: Int) {
        if (!shuffled && i in 1..queue.lastIndex) controller?.moveMediaItem(i, i - 1)
    }

    private fun item(track: Track) = getApplication<Application>().playbackItem(track)

    fun playPlaylist(list: MatchedPlaylist, first: Track) {
        val player = controller ?: return
        val start = list.playable.indexOfFirst { it.id == first.id }
        if (start < 0) return
        stopWave()
        memory.playlistOnly = true
        player.shuffleModeEnabled = false
        player.setMediaItems(list.playable.map(::item), start, 0)
        player.prepare()
        player.play()
    }

    fun favorite(track: Track) {
        viewModelScope.launch { tracks.toggleFavorite(track.id) }
    }

    fun moveInLibrary(track: Track, offset: Int) {
        val from = library.indexOfFirst { it.id == track.id }
        val to = from + offset
        if (from < 0 || to !in library.indices) return
        val other = library[to]
        viewModelScope.launch {
            tracks.swap(track, other)
            val player = controller ?: return@launch
            if (!memory.playlistOnly && maxOf(from, to) < player.mediaItemCount &&
                player.getMediaItemAt(from).mediaId == track.id &&
                player.getMediaItemAt(to).mediaId == other.id) {
                player.moveMediaItem(from, to)
            }
        }
    }

    fun remove(track: Track, original: Uri?) {
        if (importing) return
        importing = true
        viewModelScope.launch {
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    getApplication<Application>().removeTrack(tracks, track, original)
                }
                messages.send("Удалено: " + track.title)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send((e as? IllegalArgumentException)?.message
                    ?: "Не удалось удалить файл. Проверьте доступ к нему.")
            } finally {
                importing = false
            }
        }
    }

    fun playLibrary(track: Track, visible: List<Track> = library) {
        val player = controller ?: return
        stopWave()
        val scoped = visible !== library
        if (memory.playlistOnly || scoped) {
            memory.playlistOnly = scoped
            player.setMediaItems(visible.map(::item), visible.indexOf(track).coerceAtLeast(0), 0)
            player.prepare()
            player.play()
        } else select(track)
    }

    fun select(track: Track) {
        waveJob?.cancel()
        val player = controller ?: return
        val cached = timelineIndices[track.id]
        val i = if (cached != null && cached < player.mediaItemCount &&
            player.getMediaItemAt(cached).mediaId == track.id) cached else {
            // A controller update can still be in flight after a queue replacement.
            (0 until player.mediaItemCount).firstOrNull {
                player.getMediaItemAt(it).mediaId == track.id
            } ?: return
        }
        player.seekTo(i, 0)
        player.prepare()
        player.play()
    }

    fun toggle() {
        val player = controller ?: return
        if (playing) player.pause()
        else if (player.playbackState == Player.STATE_ENDED) queue.firstOrNull()?.let(::select)
        else {
            player.prepare()
            player.play()
        }
    }

    fun seek(ms: Long) {
        controller?.seekTo(ms)
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        MediaController.releaseFuture(connection)
    }
}
