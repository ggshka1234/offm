package app.offm

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun space(bytes: Long): String = when {
    bytes < 1024 -> "$bytes Б"
    bytes < 1024 * 1024 -> "%.1f КБ".format(bytes / 1024.0)
    bytes < 1024 * 1024 * 1024 -> "%.1f МБ".format(bytes / 1048576.0)
    else -> "%.2f ГБ".format(bytes / 1073741824.0)
}

@Composable
fun StorageLabel(tracks: List<Track>) {
    val total = remember(tracks) { tracks.sumOf { it.bytes } }
    Text("${tracks.size} ${trackWord(tracks.size)}   ·   ${space(total)}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun CollectionPanel(model: PlayerModel) {
    var search by rememberSaveable { mutableStateOf("") }
    var favorites by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("collection", 0) }
    var sort by rememberSaveable {
        mutableStateOf(LibrarySort.entries.find { it.name == prefs.getString("sort", null) }
            ?: LibrarySort.MANUAL)
    }
    LaunchedEffect(model.options.restoredSort) {
        model.options.restoredSort?.let { sort = LibrarySort.valueOf(it); model.options.restoredSort = null }
    }
    LaunchedEffect(sort) { prefs.edit().putString("sort", sort.name).apply() }
    var sorting by remember { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val manual = sort == LibrarySort.MANUAL && search.isBlank() && !favorites
    val all = model.library
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 350
    var index by remember { mutableStateOf<TrackIndex?>(null) }
    LaunchedEffect(all, sort) {
        index = withContext(Dispatchers.Default) { TrackIndex(all, sort) }
    }
    val filtered by produceState(emptyList<Track>(), index, search, favorites, manual) {
        if (!manual) {
            val current = index
            val query = search
            val liked = favorites
            if (current != null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                current.search(query, liked)
            }
        }
    }
    val visible = if (manual) all else filtered
    val scroll = rememberLazyListState()
    LaunchedEffect(search, favorites, sort) { scroll.scrollToItem(0) }
    BackHandler(enabled = search.isNotEmpty() || favorites) {
        if (search.isNotEmpty()) search = "" else favorites = false
    }
    LibrarySearch(search, { search = it }) { focus.clearFocus() }
    if (!WindowInsets.isImeVisible) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).frosted(24).padding(3.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            LibraryTab("Треки", !favorites) { favorites = false }
            LibraryTab("Избранное", favorites) { favorites = true }
            LibraryTab("Плейлисты", false) {
                focus.clearFocus()
                model.playlists.rescan()
                model.playlists.visible = true
            }
        }
        Box(Modifier.padding(start = 4.dp)) {
            IconButton(onClick = { sorting = true }) {
                SortGlyph(sort != LibrarySort.MANUAL, sort.label)
            }
            DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                for (choice in LibrarySort.entries) {
                    DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                        sort = choice
                        sorting = false
                    })
                }
            }
        }
    }
    if (visible.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(when {
                all.isEmpty() -> "Нажмите «+», чтобы добавить аудиофайлы"
                search.isNotEmpty() -> "Совпадений нет"
                else -> "Нажмите на сердце рядом с треком"
            }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        LazyColumn(state = scroll, contentPadding = PaddingValues(vertical = 4.dp)) {
            itemsIndexed(visible, key = { _, track -> track.id }) { i, track ->
                val current = model.queue.getOrNull(model.index)?.id == track.id
                var menu by remember { mutableStateOf(false) }
                val highlight = if (current) Gold.copy(alpha = .085f) else Color.Transparent
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(highlight).clickable {
                    focus.clearFocus()
                    model.playLibrary(track, visible)
                }.padding(start = 7.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Cover(track, 50)
                    Labels(track, current, Modifier.weight(1f))
                    if (!narrow || sort == LibrarySort.PLAYS) Text(if (sort == LibrarySort.PLAYS) "×${track.plays}" else time(track.duration),
                        style = MaterialTheme.typography.bodySmall, color = if (current) Gold else Muted)
                    IconButton(onClick = { model.favorite(track) }) {
                        Icon(if (track.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (track.favorite) "Убрать из избранного" else "В избранное",
                            tint = if (track.favorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия", tint = Muted, modifier = Modifier.size(20.dp)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            Text("${space(track.bytes)}  ·  Прослушиваний: ${track.plays}",
                                Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodySmall)
                            if (manual) {
                                DropdownMenuItem(text = { Text("Поднять выше") }, enabled = i > 0,
                                    onClick = { menu = false; model.moveInLibrary(track, -1) })
                                DropdownMenuItem(text = { Text("Опустить ниже") }, enabled = i < all.lastIndex,
                                    onClick = { menu = false; model.moveInLibrary(track, 1) })
                            } else {
                                DropdownMenuItem(text = { Text("Перейти к ручному порядку") }, onClick = {
                                    menu = false
                                    search = ""
                                    favorites = false
                                    sort = LibrarySort.MANUAL
                                })
                            }
                            DropdownMenuItem(enabled = !model.importing, text = {
                                Text("Удалить…", color = MaterialTheme.colorScheme.error)
                            }, onClick = { menu = false; removing = track.id })
                        }
                    }
                }
            }
        }
    }
    all.firstOrNull { it.id == removing }?.let { track ->
        DeleteTrack(track, onCancel = { removing = null }, onDelete = { original ->
            removing = null
            model.remove(track, original)
        })
    }
}

@Composable
private fun DeleteTrack(track: Track, onCancel: () -> Unit, onDelete: (Uri?) -> Unit) {
    var original by rememberSaveable(track.id) { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { original = it }
    val context = LocalContext.current
    var name by remember(original) { mutableStateOf<String?>(null) }
    LaunchedEffect(original) {
        val uri = original ?: return@LaunchedEffect
        name = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull() ?: uri.lastPathSegment
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Удалить с устройства?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium)
                Text(track.artist)
                Text("Копия Offm (${space(track.bytes)}) исчезнет из коллекции и очереди.")
                if (original == null) {
                    Text("Исходный файл сохранится.")
                    TextButton(onClick = { picker.launch(arrayOf("audio/*")) }) {
                        Text("Выбрать исходник для удаления")
                    }
                } else {
                    Text("Также будет удалён выбранный файл: ${name.orEmpty()}. Это действие необратимо.",
                        color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { original = null }) { Text("Оставить исходник") }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onDelete(original) }, enabled = original == null || name != null,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError)) {
                Text(if (original == null) "Удалить копию" else "Удалить оба файла")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Отмена") } }
    )
}
