package app.offm

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun PlaylistScreen(model: PlayerModel) {
    val imports = model.playlists
    val lists by imports.lists.collectAsState()
    val current = lists.find { it.playlist.id == imports.selected }
    val audio = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
        model::importFiles
    )
    fun back() {
        if (imports.selected != null) imports.selected = null
        else imports.visible = false
    }
    BackHandler { back() }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = ::back, modifier = Modifier.frosted(24)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, if (current == null) "Коллекция" else "Назад")
        }
        Spacer(Modifier.weight(1f))
        if (current == null) {
            FilledTonalButton(onClick = { imports.open() }) {
                Icon(Icons.Default.Add, null)
                Text("Плейлист")
            }
        } else {
            TextButton(onClick = { imports.open(current.playlist) }) { Text("Заменить") }
            TextButton(onClick = { imports.refresh(current.playlist) }) { Text("Обновить") }
        }
    }
    if (model.importing || imports.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (current == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Плейлисты", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            if (lists.isNotEmpty()) TextButton(onClick = {
                imports.rescan()
                model.messages.trySend("Обновляем совпадения с локальными файлами")
            }) { Text("Сверить файлы") }
        }
        if (lists.isEmpty()) {
            Text("Импортируйте список из Яндекс Музыки или вставьте названия треков.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(lists, key = { _, list -> list.playlist.id }) { _, list ->
                Row(Modifier.fillMaxWidth().frosted(22).clickable { imports.selected = list.playlist.id }
                    .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val art = list.playable.firstOrNull()
                    if (art != null) Cover(art, 64)
                    else Box(Modifier.size(64.dp).frosted(16), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.List, null, tint = Gold)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(list.playlist.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("На устройстве: ${list.playable.size} из ${list.rows.size}",
                            style = MaterialTheme.typography.bodySmall, color = Gold)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Открыть", tint = Muted)
                }
            }
        }
    } else {
        Text(current.playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.headlineSmall)
        Text("Доступно офлайн: ${current.playable.size} из ${current.rows.size}",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Button(enabled = current.playable.isNotEmpty(), onClick = {
                current.playable.firstOrNull()?.let { model.playPlaylist(current, it) }
            }) {
                Icon(Icons.Default.PlayArrow, null)
                Text("Слушать")
            }
            TextButton(enabled = !model.importing, onClick = { audio.launch(arrayOf("audio/*")) }) {
                Text("+ Аудиофайлы")
            }
        }
        LazyColumn(state = key(current.playlist.id) { androidx.compose.foundation.lazy.rememberLazyListState() }) {
            itemsIndexed(current.rows) { i, row ->
                Row(Modifier.fillMaxWidth().clickable(enabled = row.local != null) {
                    row.local?.let { model.playPlaylist(current, it) }
                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((i + 1).toString(), Modifier.widthIn(min = 32.dp), style = MaterialTheme.typography.labelMedium)
                    row.local?.let {
                        Cover(it, 44)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(row.song.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(row.song.artist, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (row.local == null) Text("Нет файла", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
                    else Icon(Icons.Default.PlayArrow, "Слушать", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    imports.draft?.let { PlaylistDialog(imports, it, lists) }
}

@Composable
private fun PlaylistDialog(imports: PlaylistImport, form: Draft, lists: List<MatchedPlaylist>) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(OpenDocument()) { it?.let(imports::fromFile) }
    val preview = form.preview
    val link = remember(form.text) { playlistLink(form.text) }
    val busy = imports.busy
    val exists = lists.any { it.playlist.id == normalized(form.name) }
    val replacing = form.target != null || exists
    AlertDialog(
        onDismissRequest = { imports.edit(null) },
        title = { Text(if (form.target == null) "Импорт плейлиста" else "Обновление") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(form.name, { if (it.length <= 100) imports.edit(form.copy(name = it, error = null)) },
                    label = { Text("Название плейлиста") }, singleLine = true,
                    enabled = !busy && form.target == null)
                if (preview == null) {
                    Text("Яндекс Музыка", fontWeight = FontWeight.Bold)
                    if (link == null) {
                        Text("Поделитесь открытым плейлистом из Яндекс Музыки с Offm или вставьте его ссылку ниже.",
                            style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Бесплатный перенос через YMusicExport", fontWeight = FontWeight.SemiBold)
                        Text("Вставьте ссылку на свой открытый плейлист на стороннем сайте и нажмите «Получить список». Скопируйте результат и вернитесь в Offm.",
                            style = MaterialTheme.typography.bodySmall)
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        FilledTonalButton(onClick = {
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Плейлист", link))
                            val page = Uri.parse("https://ymusicexport.com/ru")
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, page))
                            } catch (_: android.content.ActivityNotFoundException) {
                                imports.edit(form.copy(error = "Ссылка скопирована. Откройте ymusicexport.com в браузере."))
                            }
                        }) { Text("Скопировать ссылку и открыть сайт") }
                        TextButton(onClick = {
                            val value = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                            if (value.isBlank() || playlistLink(value) != null) {
                                imports.edit(form.copy(error = "Скопируйте готовый список треков или выберите TXT."))
                            } else {
                                imports.edit(form.copy(text = value, error = null))
                                imports.fromText()
                            }
                        }, enabled = !busy) { Text("Вставить готовый список") }
                    }
                    FilledTonalButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy) {
                        Text("Выбрать CSV или TXT")
                    }
                    OutlinedTextField(form.text, { imports.edit(form.copy(text = it, error = null)) },
                        label = { Text("Ссылка или список треков") }, enabled = !busy,
                        placeholder = { Text("Исполнитель — Название") }, minLines = 2, maxLines = 5)
                    Text("TXT в UTF-8: исполнитель — название, по одному треку на строку.",
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Треков: ${preview.rows.size} · Повторов: ${form.duplicates}")
                    Text("На устройстве: ${preview.playable.size} · Нет файла: ${preview.rows.count { it.local == null }}")
                    preview.rows.take(3).forEachIndexed { i, row ->
                        Text("${i+1}. ${row.song.artist} — ${row.song.title}", maxLines = 2,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    if (replacing) Text("Список с этим именем будет заменён. Аудиофайлы сохранятся.")
                }
                form.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (preview != null) TextButton(onClick = imports::save, enabled = !busy && form.name.isNotBlank()) {
                Text(if (replacing) "Обновить" else "Сохранить")
            } else TextButton(onClick = imports::fromText, enabled = !busy && link == null && form.text.isNotBlank()) {
                Text("Проверить")
            }
        },
        dismissButton = { TextButton(onClick = { imports.edit(null) }, enabled = !busy) { Text("Отмена") } }
    )
}
