package app.offm

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlin.math.min

private fun Modifier.swipe(up: Boolean, change: () -> Unit) = pointerInput(up) {
    var distance = 0f
    detectVerticalDragGestures(
        onDragStart = { distance = 0f },
        onDragEnd = { if (distance > 42.dp.toPx()) change() }
    ) { _, delta -> distance += if (up) -delta else delta }
}

@Composable
internal fun MiniPlayer(model: PlayerModel, track: Track, art: Artwork?, expand: () -> Unit) {
    Box(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 9.dp)
        .fillMaxWidth().frosted(25, dense = true).swipe(true, expand)
        .clickable(onClickLabel = "Открыть плеер", onClick = expand)) {
        val accent = art?.tint ?: Gold
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            listOf(accent.copy(alpha = .14f), Color.Transparent, Gold.copy(alpha = .04f))
        )))
        Row(Modifier.fillMaxWidth().padding(11.dp, 10.dp, 8.dp, 13.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Cover(track, 46)
            Labels(track, false, Modifier.weight(1f))
            PlayButton(model, false)
            SkipButton(model, true, mini = true)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
            Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                val ratio = (model.position.toFloat() / track.duration.coerceAtLeast(1)).coerceIn(0f, 1f)
                drawLine(Color(0x36FFFFFF), Offset.Zero, Offset(size.width, 0f), size.height, StrokeCap.Round)
                drawLine(Gold, Offset.Zero, Offset(size.width * ratio, 0f), size.height, StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun NowPlaying(
    model: PlayerModel, track: Track, artwork: Artwork?, close: () -> Unit, openQueue: () -> Unit
) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        Backdrop(artwork, true)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().swipe(false, close).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close, modifier = Modifier.frosted(24)) {
                    Icon(Icons.Default.KeyboardArrowDown, "Свернуть плеер", Modifier.size(28.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(if (model.inWave) "Моя волна" else "Сейчас играет",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("${model.index + 1} из ${model.queue.size}",
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                IconButton(onClick = openQueue, modifier = Modifier.frosted(24)) {
                    Icon(Icons.AutoMirrored.Filled.List, "Очередь")
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth > maxHeight * 1.18f && maxWidth >= 448.dp
                if (wide) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                        Sleeve(artwork, track, close, Modifier.weight(.86f))
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1.14f).verticalScroll(rememberScrollState())) {
                            Transport(model, track, close, compact = true)
                        }
                    }
                } else {
                    val compact = maxHeight < 515.dp
                    val height = maxHeight
                    val width = maxWidth
                    val scroll = rememberScrollState()
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = height),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                        // Leave enough height for playback controls even on a short portrait display.
                        val available = (height - if (compact) 235.dp else 266.dp).coerceAtLeast(104.dp)
                        val side = minOf(width, available, 500.dp,
                            height * .58f * maxOf(1f, Palette.size / 100f))
                        // With overflow the whole sleeve and title must scroll with the controls.
                        val dismiss = if (scroll.maxValue == 0) close else null
                        Sleeve(artwork, track, dismiss, Modifier.size(side.coerceAtLeast(128.dp)))
                        Transport(model, track, dismiss, compact)
                    }
                }
            }
        }
    }
}

@Composable
private fun Sleeve(art: Artwork?, track: Track, close: (() -> Unit)?, modifier: Modifier) {
    val frame = modifier.aspectRatio(1f)
    Box(if (close == null) frame else frame.swipe(false, close), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(26.dp)
        Box(Modifier.fillMaxSize((Palette.size / 100f).coerceAtMost(1f))
            .clip(shape).background(Color(0xFF28292C)).border(1.dp, Color(0x34FFFFFF), shape)) {
            if (art != null) {
                Crossfade(art, animationSpec = tween(180), label = "Обложка") { frame ->
                    Image(frame.image, "Обложка · " + track.title, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                }
            }
        }
    }
}

@Composable
private fun Transport(model: PlayerModel, track: Track, close: (() -> Unit)?, compact: Boolean) {
    Column(Modifier.widthIn(max = 490.dp).fillMaxWidth().padding(vertical = if (compact) 6.dp else 12.dp)) {
        val title = Modifier.fillMaxWidth().padding(start = 4.dp)
        Row(if (close == null) title else title.swipe(false, close),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, fontWeight = FontWeight.Bold, fontSize = if (compact) 22.sp else 27.sp,
                    lineHeight = 31.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Gold, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { model.favorite(track) }, modifier = Modifier.frosted(24)) {
                Icon(if (track.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    if (track.favorite) "Убрать из избранного" else "В избранное",
                    tint = if (track.favorite) Gold else Ivory)
            }
        }
        Timeline(model, track)
        Row(Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 12.dp).frosted(42)
            .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            if (model.inWave) SaveWaveButton(model, track) else ModeIcon(model, false)
            SkipButton(model, false)
            PlayButton(model, true)
            SkipButton(model, true)
            if (model.inWave) TextButton(onClick = model::stopWave) { Text("Выйти") }
            else ModeIcon(model, true)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Timeline(model: PlayerModel, track: Track) {
    var drag by remember(track.id, model.index) { mutableStateOf<Float?>(null) }
    val total = track.duration.coerceAtLeast(1L).toFloat()
    val ms = (drag ?: model.position.toFloat()).coerceIn(0f, total)
    Slider(value = ms, onValueChange = { drag = it }, valueRange = 0f..total,
        modifier = Modifier.semantics { contentDescription = "Перемотка" },
        onValueChangeFinished = {
            drag?.let { model.seek(it.toLong()) }
            drag = null
        },
        thumb = { Box(Modifier.size(13.dp).background(Gold, CircleShape)) },
        track = { state ->
            Canvas(Modifier.height(5.dp).fillMaxWidth()) {
                val end = size.width * state.value / total
                drawRoundRect(Color(0x43FFFFFF), cornerRadius = CornerRadius(size.height))
                drawRoundRect(Gold, size = Size(end, size.height), cornerRadius = CornerRadius(size.height))
            }
        })
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(time(ms.toLong()), style = MaterialTheme.typography.labelMedium, color = Muted)
        Text(time(track.duration), style = MaterialTheme.typography.labelMedium, color = Muted)
    }
}

@Composable
private fun PlayButton(model: PlayerModel, large: Boolean) {
    val pause = model.playing
    IconButton(onClick = model::toggle, modifier = Modifier.size(if (large) 68.dp else 48.dp)
        .semantics { contentDescription = if (pause) "Пауза" else "Воспроизвести" }) {
        Box(Modifier.size(if (large) 68.dp else 40.dp).background(Gold, CircleShape),
            contentAlignment = Alignment.Center) {
            if (pause) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(2) { Box(Modifier.size(if (large) 6.dp else 4.dp,
                        if (large) 24.dp else 16.dp).background(Graphite, RoundedCornerShape(2.dp))) }
                }
            } else Icon(Icons.Default.PlayArrow, null, Modifier.size(if (large) 42.dp else 28.dp), tint = Graphite)
        }
    }
}

@Composable
private fun SkipButton(model: PlayerModel, next: Boolean, mini: Boolean = false) {
    val enabled = if (next) model.canSkipForward else model.canSkipBack
    IconButton(enabled = enabled, onClick = { model.skip(next) }, modifier = Modifier.semantics {
        contentDescription = if (next) "Следующий" else "Предыдущий"
    }) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(if (mini) 19.dp else 25.dp)) {
            val u = size.width / 24
            fun x(v: Float) = if (next) u * v else u * (24 - v)
            val path = Path().apply {
                moveTo(x(4f), 4f*u)
                lineTo(x(16f), 12f*u)
                lineTo(x(4f), 20f*u)
                close()
            }
            drawPath(path, color)
            drawLine(color, Offset(x(19f), 5f*u), Offset(x(19f), 19f*u), 3f*u, StrokeCap.Round)
        }
    }
}

@Composable
private fun ModeIcon(model: PlayerModel, repeat: Boolean) {
    val one = repeat && model.repeatMode == Player.REPEAT_MODE_ONE
    val enabled = if (repeat) model.repeatMode != Player.REPEAT_MODE_OFF else model.shuffled
    val label = when {
        !repeat -> "Перемешать"
        one -> "Повтор трека"
        enabled -> "Повтор всех"
        else -> "Без повтора"
    }
    IconButton(onClick = { if (repeat) model.cycleRepeat() else model.shuffle() },
        modifier = Modifier.semantics { contentDescription = label; selected = enabled }) {
        val tint = if (enabled) Gold else Muted
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(22.dp)) {
                val u = size.width / 24f
                fun line(vararg points: Int) {
                    val path = Path().apply {
                        moveTo(points[0]*u, points[1]*u)
                        for (i in 2 until points.size step 2) lineTo(points[i]*u, points[i+1]*u)
                    }
                    drawPath(path, tint, style = Stroke(2*u, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                if (repeat) {
                    line(3,12,3,9,6,6,21,6)
                    line(18,3,21,6,18,9)
                    line(21,12,21,15,18,18,3,18)
                    line(6,15,3,18,6,21)
                } else {
                    line(2,6,6,6,16,18,22,18)
                    line(2,18,6,18,9,14)
                    line(15,9,17,6,22,6)
                    line(19,3,22,6,19,9)
                    line(19,15,22,18,19,21)
                }
            }
            if (one) Text("1", color = Gold, fontWeight = FontWeight.Bold, fontSize = 9.sp, lineHeight = 10.sp)
        }
    }
}
