package app.offm

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsSheet(model: PlayerModel, dismiss: () -> Unit) {
    val options = model.options
    val current = options.value
    var notice by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<Tuning, String?>?>(null) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun file(uri: Uri?, export: Boolean) {
        if (uri == null) return
        scope.launch {
            busy = true
            try {
                if (export) {
                    withContext(Dispatchers.IO) { options.export(uri) }
                    notice = "Настройки сохранены в файл."
                } else pending = withContext(Dispatchers.IO) { options.restore(uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = if (export) "Не удалось записать копию." else "Ошибка чтения. Выберите копию настроек Offm."
            } finally { busy = false }
        }
    }
    val write = rememberLauncherForActivityResult(CreateDocument("application/json")) { file(it, true) }
    val read = rememberLauncherForActivityResult(OpenDocument()) { file(it, false) }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Настройки", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    TextButton(onClick = dismiss) { Text("Готово") }
                }
            }
            item {
                OptionSection("Эквалайзер", current.eq, {
                    options.change(current.copy(eq = it))
                }) {
                    if (options.eqError) Text("Устройство не предоставило эквалайзер для этой аудиосессии.",
                        color = MaterialTheme.colorScheme.error)
                    StepSlider("Бас", current.bass, -10..10, "дБ") { options.change(current.copy(bass = it)) }
                    StepSlider("Середина", current.mid, -10..10, "дБ") { options.change(current.copy(mid = it)) }
                    StepSlider("Верх", current.high, -10..10, "дБ") { options.change(current.copy(high = it)) }
                    TextButton(onClick = { options.change(current.copy(bass = 0, mid = 0, high = 0)) }) { Text("Сбросить уровни") }
                }
            }
            item {
                OptionSection("Плавные переходы", current.fade > 0, {
                    options.fadeError = false
                    options.change(current.copy(fade = if (it) 3 else 0))
                }) {
                    StepSlider("Перекрытие", current.fade, 1..8, "с") { options.change(current.copy(fade = it)) }
                    if (options.fadeError) Text("Второй декодер недоступен. Применён обычный переход.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                val deadline = options.until
                OptionSection("Таймер сна", deadline > 0, { options.timer(if (it) 15 else 0) }) {
                    var left by remember(deadline) { mutableLongStateOf(deadline - SystemClock.elapsedRealtime()) }
                    LaunchedEffect(deadline) {
                        while (isActive) {
                            left = deadline - SystemClock.elapsedRealtime()
                            delay(1000)
                        }
                    }
                    Text("До паузы · " + (left.coerceAtLeast(0) / 60000) + ":" + ((left.coerceAtLeast(0) / 1000) % 60).toString().padStart(2, '0'), color = Gold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (m in listOf(1, 15, 30, 60)) TextButton(onClick = { options.timer(m) }) {
                            Text("$m мин")
                        }
                    }
                }
            }
            item {
                OptionSection("Цветовая схема", current.palette != 0, {
                    options.change(current.copy(palette = if (it) 1 else 0))
                }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf("Лёд", "Мята", "Роза").forEachIndexed { index, name ->
                            FilterChip(current.palette == index + 1,
                                { options.change(current.copy(palette = index + 1)) }, { Text(name) })
                        }
                    }
                }
            }
            item {
                OptionSection("Размер обложек", current.size != 100, {
                    options.change(current.copy(size = if (it) 85 else 100))
                }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (n in listOf(70, 85, 115)) FilterChip(current.size == n,
                            { options.change(current.copy(size = n)) }, { Text("$n %") })
                    }
                }
            }
            item {
                OptionSection("Копия настроек", current.backup, {
                    notice = ""
                    options.change(current.copy(backup = it))
                }) {
                    Text("В файл попадут звук, оформление и сортировка. Запущенный таймер, история и аудиофайлы останутся на устройстве.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        TextButton(enabled = !busy, onClick = { write.launch("Offm-settings.json") }) { Text("Сохранить") }
                        TextButton(enabled = !busy, onClick = { read.launch(arrayOf("*/*")) }) { Text("Загрузить") }
                    }
                    if (notice.isNotBlank()) Text(notice, color = Gold)
                }
            }
        }
        pending?.let { profile ->
            AlertDialog(onDismissRequest = { pending = null }, title = { Text("Заменить настройки?") },
                text = { Text("Применить звук, оформление и сортировку из выбранной копии?") },
                confirmButton = { TextButton(onClick = {
                    options.applyBackup(profile)
                    pending = null
                    notice = "Настройки восстановлены."
                }) { Text("Применить") } },
                dismissButton = { TextButton(onClick = { pending = null }) { Text("Отмена") } })
        }
    }
}

@Composable
private fun OptionSection(label: String, enabled: Boolean, set: (Boolean) -> Unit, body: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().frosted(20).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(enabled, set)
        }
        if (enabled) body()
    }
}

@Composable
private fun StepSlider(label: String, value: Int, range: IntRange, unit: String, commit: (Int) -> Unit) {
    var drag by remember(value) { mutableStateOf(value.toFloat()) }
    Text("$label · ${drag.roundToInt()} $unit", color = Gold)
    Slider(drag, { drag = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = range.last - range.first - 1, onValueChangeFinished = { commit(drag.roundToInt()) })
}
