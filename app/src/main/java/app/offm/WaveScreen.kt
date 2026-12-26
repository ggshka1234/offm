package app.offm

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun WaveButton(model: PlayerModel) {
    TextButton(onClick = { model.waveScreen = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Text(if (model.inWave) "Волна •" else "Волна", fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SaveWaveButton(model: PlayerModel, track: Track) {
    IconButton(onClick = { model.saveWave(track) }, modifier = Modifier.semantics {
        selected = track.waveSaved
    }) {
        Icon(if (track.waveSaved) Icons.Default.Check else Icons.Default.Add,
            if (track.waveSaved) "Убрать из сохранённых рекомендаций" else "Сохранить из волны",
            tint = if (track.waveSaved) Gold else Ivory)
    }
}

@Composable
internal fun WaveScreen(model: PlayerModel) {
    val current = model.queue.getOrNull(model.index)
    val saved = remember(model.library) { model.library.filter { it.waveSaved } }
    fun back() { model.waveScreen = false }
    BackHandler(onBack = ::back)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = ::back, modifier = Modifier.frosted(24)) {
            Icon(Icons.Default.KeyboardArrowDown, "Вернуться в коллекцию")
        }
        Text("Моя волна", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold)
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().frosted(24).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Локальная волна · Офлайн", color = Gold, fontWeight = FontWeight.SemiBold)
                Text("Только ваши файлы. На выбор влияют лайки, прослушивания и ранние пропуски в волне.",
                    color = Muted, style = MaterialTheme.typography.bodyMedium)
                if (model.inWave && current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cover(current, 48)
                        Labels(current, true, Modifier.weight(1f))
                        IconButton(onClick = { model.skip(true) }, enabled = model.queue.size > 1) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Пропустить рекомендацию")
                        }
                        SaveWaveButton(model, current)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = model::stopWave) { Text("Выйти из волны") }
                        FilledTonalButton(onClick = model::startWave) { Text("Новая волна") }
                    }
                } else if (model.library.isEmpty()) {
                    Text("Сначала добавьте аудиофайлы в коллекцию.")
                } else {
                    Button(onClick = model::startWave, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.PlayArrow, null)
                        Text("Включить волну")
                    }
                }
            }
        }
        item {
            Text("Сохранено из волны · ${saved.size}", fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            if (saved.isEmpty()) Text("Нажмите «+» у рекомендации, чтобы сохранить её здесь.",
                color = Muted, modifier = Modifier.padding(top = 6.dp))
        }
        items(saved, key = { it.id }) { track ->
            Row(Modifier.fillMaxWidth().clickable { model.playLibrary(track, saved) }
                .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(track, 46)
                Labels(track, track.id == current?.id, Modifier.weight(1f))
                SaveWaveButton(model, track)
            }
        }
    }
}
