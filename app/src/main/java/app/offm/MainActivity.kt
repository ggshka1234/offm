package app.offm

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.media3.common.Player
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val model by viewModels<PlayerModel>()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveList(intent)
    }

    private fun receiveList(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type !in setOf(
                "text/plain", "text/csv", "text/tab-separated-values", "application/csv"
            )) return
        val imports = model.playlists
        @Suppress("DEPRECATION")
        val file = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        if (file != null && file.scheme == "content" &&
            intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
            imports.open()
            imports.fromFile(file)
            return
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return
        imports.open(text = text)
        if (text.isNotBlank() && playlistLink(text) == null) imports.fromText()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receiveList(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color(0xFF101214), surface = Color(0xFF1D2124),
                primary = Color(0xFFBBF686), onPrimary = Color(0xFF142109)
            )) { CollectionScreen(model) }
        }
    }
}

@Composable
private fun CollectionScreen(model: PlayerModel) {
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments(), model::importFiles)
    var showQueue by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        for (message in model.messages) snack.showSnackbar(message)
    }
    Scaffold(snackbarHost = { SnackbarHost(snack) }, bottomBar = {
        model.queue.getOrNull(model.index)?.let { Controls(it, model) }
    }) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 20.dp)) {
            if (model.playlists.visible) {
                PlaylistScreen(model)
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (showQueue) "Очередь · ${model.queue.size}" else "Коллекция",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                if (model.queue.isNotEmpty()) {
                    TextButton(onClick = { showQueue = !showQueue }) {
                        Text(if (showQueue) "Коллекция" else "Очередь")
                    }
                }
                if (!showQueue) FilledTonalButton(onClick = { picker.launch(arrayOf("audio/*")) },
                    enabled = !model.importing) {
                    Icon(Icons.Default.Add, null)
                    Text("Импорт")
                }
            }
            if (!showQueue) {
                TextButton(onClick = {
                    model.playlists.rescan()
                    model.playlists.visible = true
                }) { Text("Плейлисты · Яндекс Музыка") }
            }
            if (model.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (model.library.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Выберите аудиофайлы для прослушивания офлайн",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val visible = if (showQueue) model.queue else model.library
                LazyColumn(state = key(showQueue) { androidx.compose.foundation.lazy.rememberLazyListState() }) {
                    itemsIndexed(visible, key = { _, track -> track.id }) { i, track ->
                        Row(Modifier.fillMaxWidth().clickable { if (showQueue) model.select(track) else model.playLibrary(track) }.padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Cover(track, 48)
                            Labels(track, model.queue.getOrNull(model.index)?.id == track.id, Modifier.weight(1f))
                            if (showQueue && !model.shuffled && i > 0) {
                                IconButton(onClick = { model.moveUp(i) }) {
                                    Icon(Icons.Default.KeyboardArrowUp, "Поднять в очереди")
                                }
                            }
                            Text(time(track.duration), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Labels(track: Track, selected: Boolean, modifier: Modifier) {
    Column(modifier.padding(horizontal = 12.dp)) {
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Cover(track: Track, size: Int) {
    val file = LocalContext.current.audio(track.id)
    val cover = produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, track.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val reader = MediaMetadataRetriever()
                val bytes = try {
                    reader.setDataSource(file.path)
                    reader.embeddedPicture
                } finally {
                    reader.release()
                } ?: return@runCatching null
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                options.inJustDecodeBounds = false
                options.inSampleSize = 1
                while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 512) {
                    options.inSampleSize *= 2
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF303638)),
        contentAlignment = Alignment.Center) {
        val bitmap = cover.value
        if (bitmap == null) Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
        else Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

private fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
private fun Controls(track: Track, model: PlayerModel) {
    var drag by remember(track.id) { mutableStateOf<Float?>(null) }
    val ms = drag ?: model.position.toFloat()
    Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Column(Modifier.navigationBarsPadding().padding(20.dp, 16.dp, 20.dp, 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(track, 56)
                Labels(track, true, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val repeat = when (model.repeatMode) {
                    Player.REPEAT_MODE_ONE -> "Повтор трека"
                    Player.REPEAT_MODE_ALL -> "Повтор всех"
                    else -> "Без повтора"
                }
                TextButton(onClick = model::shuffle) {
                    Text(if (model.shuffled) "Вперемешку ✓" else "Перемешать")
                }
                TextButton(onClick = model::cycleRepeat) { Text(repeat) }
            }
            Slider(value = ms.coerceIn(0f, track.duration.toFloat()), onValueChange = { drag = it },
                valueRange = 0f..track.duration.toFloat(), onValueChangeFinished = {
                    drag?.let { model.seek(it.toLong()) }
                    drag = null
                })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(time(ms.toLong()), style = MaterialTheme.typography.bodySmall)
                Skip(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий", model.canSkipBack) {
                    model.skip(false)
                }
                FilledIconButton(onClick = model::toggle, modifier = Modifier.size(56.dp)) {
                    if (model.playing) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.semantics { contentDescription = "Пауза" }) {
                            repeat(2) { Box(Modifier.size(5.dp, 18.dp).background(LocalContentColor.current)) }
                        }
                    } else Icon(Icons.Default.PlayArrow, "Воспроизвести", Modifier.size(32.dp))
                }
                Skip(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий", model.canSkipForward) {
                    model.skip(true)
                }
                Text(time(track.duration), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Skip(icon: ImageVector, label: String, enabled: Boolean, action: () -> Unit) {
    IconButton(onClick = action, enabled = enabled) { Icon(icon, label, Modifier.size(32.dp)) }
}
