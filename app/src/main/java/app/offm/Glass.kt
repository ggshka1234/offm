package app.offm

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal val Gold: Color get() = Palette.accent
internal val Graphite: Color get() = Palette.background
internal val Ivory = Color(0xFFFAF9F4)
internal val Muted = Color(0xFFB8B8BB)
private val theme get() = darkColorScheme(
    background = Graphite, surface = Color(0xFF222327), primary = Gold, onPrimary = Graphite,
    onSurface = Ivory, onBackground = Ivory, onSurfaceVariant = Muted, secondary = Gold,
    secondaryContainer = Color(0xFF44402E), onSecondaryContainer = Gold,
    outline = Color(0xFF85858A), outlineVariant = Color(0xFF404145),
    surfaceContainer = Color(0xFF28292D), surfaceContainerHigh = Color(0xFF303135),
    inverseSurface = Color(0xFF353639), inverseOnSurface = Ivory, inversePrimary = Gold
)

internal fun Modifier.frosted(radius: Int = 14, dense: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return clip(shape).background(if (dense) Color(0xEA28292C) else Color(0x582D2E32))
        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .085f),
            Color.White.copy(alpha = .018f), Color.White.copy(alpha = .04f))))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x45FFFFFF), Color(0x0FFFFFFF),
            Color(0x1FFFFFFF))), shape)
}

@Composable
internal fun Backdrop(art: Artwork?, full: Boolean) {
    val tint = art?.tint ?: Gold
    Box(Modifier.fillMaxSize().background(Graphite)) {
        art?.frost?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                alpha = if (full) .28f else .10f, filterQuality = FilterQuality.Low)
        }
        Box(Modifier.matchParentSize().drawWithCache {
            val glow = Brush.radialGradient(
                listOf(tint.copy(alpha = if (full) .30f else .13f), Color.Transparent),
                center = Offset(size.width * .87f, size.height * if (full) .29f else .01f),
                radius = size.minDimension * 1.1f
            )
            val graphite = Brush.verticalGradient(listOf(Color.Transparent, Graphite.copy(alpha = .6f),
                Graphite.copy(alpha = .96f)), startY = size.height * .18f)
            onDrawBehind {
                drawRect(glow)
                drawRect(graphite)
            }
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OffmScreen(model: PlayerModel) {
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments(), model::importFiles)
    var queue by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val track = model.queue.getOrNull(model.index)
    val cover = track?.let { artwork(it) }
    val snack = remember { SnackbarHostState() }
    val focus = LocalFocusManager.current
    LaunchedEffect(model) {
        for (message in model.messages) snack.showSnackbar(message)
    }
    LaunchedEffect(model.playlists.visible) { if (model.playlists.visible) model.waveScreen = false }
    LaunchedEffect(track == null, model.playlists.visible) {
        if (track == null || model.playlists.visible) {
            expanded = false
            queue = false
        }
    }
    val app = LocalContext.current
    val landscape = LocalConfiguration.current.screenHeightDp < 450
    val reduced = remember {
        app.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
    }
    var settings by rememberSaveable { mutableStateOf(false) }
    MaterialTheme(colorScheme = theme, shapes = Shapes(
        medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(30.dp)
    )) {
        Surface(Modifier.fillMaxSize(), color = Graphite, contentColor = Ivory) {
            if (settings) OptionsSheet(model) { settings = false }
            Backdrop(cover, false)
            Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snack) },
                bottomBar = {
                    if (track != null && !WindowInsets.isImeVisible) MiniPlayer(model, track, cover) {
                        focus.clearFocus()
                        expanded = true
                    }
                }) { padding ->
                Column(Modifier.padding(padding).padding(horizontal = 18.dp)) {
                    if (model.waveScreen) {
                        WaveScreen(model)
                    } else if (model.playlists.visible) {
                        PlaylistScreen(model)
                    } else if (queue) {
                        QueuePanel(model) { queue = false }
                    } else {
                        Row(Modifier.fillMaxWidth().padding(vertical = if (landscape) 3.dp else 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Коллекция", fontSize = if (landscape || LocalConfiguration.current.screenWidthDp < 395) 23.sp else 31.sp, lineHeight = 38.sp,
                                    fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, maxLines = 1)
                                if (!landscape) StorageLabel(model.library)
                            }
                            if (landscape) StorageLabel(model.library)
                            WaveButton(model)
                            IconButton(onClick = { settings = true }) {
                                Icon(Icons.Default.Settings, "Настройки", tint = Muted)
                            }
                            IconButton(onClick = { picker.launch(arrayOf("audio/*")) },
                                enabled = !model.importing, modifier = Modifier.frosted(24)) {
                                Icon(Icons.Default.Add, "Импорт аудио", tint = Gold, modifier = Modifier.size(26.dp))
                            }
                        }
                        if (model.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        CollectionPanel(model)
                    }
                }
            }
            AnimatedVisibility(visible = expanded && track != null,
                enter = fadeIn(tween(190)) + slideInVertically(tween(290)) { if (reduced) it / 12 else it / 2 },
                exit = fadeOut(tween(170)) + slideOutVertically(tween(220)) { if (reduced) it / 12 else it / 3 }
            ) {
                if (track != null) {
                    BackHandler { expanded = false }
                    NowPlaying(model, track, cover, close = { expanded = false },
                        openQueue = {
                            model.waveScreen = false
                            model.playlists.visible = false
                            queue = true
                            expanded = false
                        })
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(model: PlayerModel, back: () -> Unit) {
    BackHandler(onBack = back)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back, modifier = Modifier.frosted(24)) {
            Icon(Icons.Default.KeyboardArrowDown, "Вернуться в коллекцию")
        }
        Text("Очередь · ${model.queue.size}", Modifier.padding(start = 16.dp),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
    LazyColumn {
        itemsIndexed(model.queue, key = { _, track -> track.id }) { i, track ->
            Row(Modifier.fillMaxWidth().clickable { model.select(track) }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(track, 50)
                Labels(track, model.index == i, Modifier.weight(1f))
                if (!model.shuffled && i > 0) {
                    IconButton(onClick = { model.moveUp(i) }) {
                        Icon(Icons.Default.KeyboardArrowUp, "Поднять в очереди")
                    }
                }
                Text(time(track.duration), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun Labels(track: Track, selected: Boolean, modifier: Modifier) {
    Column(modifier.padding(horizontal = 12.dp)) {
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold, color = if (selected) Gold else Ivory)
        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

internal fun time(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:" + (seconds % 60).toString().padStart(2, '0')
}
