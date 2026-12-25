package app.offm

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp

internal fun trackWord(count: Int) = when {
    count % 100 in 11..14 -> "треков"
    count % 10 == 1 -> "трек"
    count % 10 in 2..4 -> "трека"
    else -> "треков"
}

@Composable
internal fun LibrarySearch(search: String, edit: (String) -> Unit, done: () -> Unit) {
    BasicTextField(
        value = search, onValueChange = edit, singleLine = true,
        modifier = Modifier.fillMaxWidth().frosted(24).semantics { contentDescription = "Поиск" },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ivory),
        cursorBrush = SolidColor(Gold),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { done() }),
        decorationBox = { input ->
            Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = Muted, modifier = Modifier.size(21.dp))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (search.isEmpty()) Text("Название или исполнитель", color = Muted, fontSize = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (search.isNotEmpty()) IconButton(onClick = { edit("") }) {
                    Icon(Icons.Default.Clear, "Очистить поиск", tint = Muted)
                }
            }
        }
    )
}

@Composable
internal fun LibraryTab(label: String, active: Boolean, action: () -> Unit) {
    val tight = LocalConfiguration.current.screenWidthDp < 350 || LocalDensity.current.fontScale > 1.05f
    Box(Modifier.clip(CircleShape).background(if (active) Gold else Color.Transparent)
        .semantics { selected = active }.clickable(onClick = action)
        .heightIn(min = 42.dp).padding(horizontal = if (tight) 5.dp else 10.dp), contentAlignment = Alignment.Center) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
            color = if (active) Graphite else Ivory, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SortGlyph(on: Boolean, label: String) {
    Canvas(Modifier.size(22.dp).semantics { contentDescription = "Сортировка: $label" }) {
        val tint = if (on) Gold else Ivory
        for (i in 0..2) {
            val y = size.height * (.24f + .26f*i)
            drawLine(tint, Offset(size.width * .08f, y), Offset(size.width * (.92f - .24f*i), y),
                2.dp.toPx(), StrokeCap.Round)
        }
    }
}
