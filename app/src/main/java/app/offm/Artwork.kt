package app.offm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal data class Artwork(val image: ImageBitmap, val tint: Color, val frost: ImageBitmap?)

private class BitmapCache(kb: Int) : LruCache<String, Artwork>(kb) {
    override fun sizeOf(key: String, value: Artwork): Int =
        (value.image.width * value.image.height * 4 / 1024) + 10
}

private val thumbs = BitmapCache(2048)
private val albums = BitmapCache(4096)

internal fun dropCachedCovers() {
    // Composables still holding a visible frame own it until disposal; never recycle it here.
    thumbs.evictAll()
    albums.evictAll()
}
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val coverIO = Dispatchers.IO.limitedParallelism(2)

@Composable
internal fun artwork(track: Track, large: Boolean = true): Artwork? {
    val context = LocalContext.current
    val cache = if (large) albums else thumbs
    return key(track.id, large) {
        produceState(cache.get(track.id)) {
            if (value == null) value = withContext(coverIO) {
                cache.get(track.id) ?: readArtwork(context.audio(track.id), track.id, large).also {
                    cache.put(track.id, it)
                }
            }
        }.value
    }
}

private fun readArtwork(file: File, id: String, large: Boolean): Artwork {
    val limit = if (large) 720 else 128
    val bitmap = runCatching {
        val reader = MediaMetadataRetriever()
        val data = try {
            reader.setDataSource(file.path)
            reader.embeddedPicture
        } finally {
            reader.release()
        } ?: return@runCatching null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        val side = maxOf(options.outHeight, options.outWidth)
        if (side <= 0) return@runCatching null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (side / options.inSampleSize > limit) options.inSampleSize *= 2
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }.getOrNull() ?: recordSleeve(id, if (large) 640 else 112)
    if (!large) return Artwork(bitmap.asImageBitmap(), Gold, null)

    // Downsample once, then low-pass the small texture instead of blurring the screen per frame.
    val tiny = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
    var pixels = IntArray(1024)
    tiny.getPixels(pixels, 0, 32, 0, 0, 32, 32)
    val hsv = FloatArray(3)
    var best = 0f
    var tone = Gold
    for (pixel in pixels) {
        android.graphics.Color.colorToHSV(pixel, hsv)
        val score = hsv[1] * hsv[2] * android.graphics.Color.alpha(pixel) / 255f
        if (score > maxOf(best, .12f)) {
            best = score
            tone = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], .52f, 1f)))
        }
    }
    repeat(4) {
        val source = pixels
        pixels = IntArray(source.size) { i ->
            var r = 0; var g = 0; var b = 0; var n = 0
            for (y in maxOf(0, i / 32 - 3)..minOf(31, i / 32 + 3)) {
                for (x in maxOf(0, i % 32 - 3)..minOf(31, i % 32 + 3)) {
                    val pixel = source[y * 32 + x]
                    r += (pixel shr 16) and 255
                    g += (pixel shr 8) and 255
                    b += pixel and 255
                    n++
                }
            }
            android.graphics.Color.rgb(r / n, g / n, b / n)
        }
    }
    val frost = Bitmap.createBitmap(pixels, 32, 32, Bitmap.Config.ARGB_8888)
    return Artwork(bitmap.asImageBitmap(), lerp(Gold, tone, .76f), frost.asImageBitmap())
}

// Draw an original record sleeve for untagged files. A track keeps its colour on every screen.
private fun recordSleeve(id: String, size: Int): Bitmap {
    val colors = intArrayOf(0xFFE6A541.toInt(), 0xFFE47757.toInt(), 0xFF719CD8.toInt(),
        0xFF5EBDB3.toInt(), 0xFFBA89C8.toInt(), 0xFFDF708C.toInt())
    val seed = id.hashCode() and Int.MAX_VALUE
    val ink = colors[seed % colors.size]
    val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    canvas.scale(size / 512f, size / 512f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 445f, 550f, ink, 0xFF22232B.toInt(), Shader.TileMode.CLAMP)
    canvas.drawPaint(paint)
    val x = 170f + seed % 200
    val y = 248f + (seed / 10) % 115
    paint.shader = LinearGradient(60f, 260f, 440f, 320f,
        intArrayOf(0xFF13151B.toInt(), 0xFF49474B.toInt(), 0xFF17171A.toInt(), 0xFF090A10.toInt()),
        null, Shader.TileMode.CLAMP)
    canvas.drawCircle(x, y, 250f, paint)
    paint.shader = null
    paint.style = Paint.Style.STROKE
    paint.color = 0x24FFFFFF
    paint.strokeWidth = 2f
    for (i in 1..14) canvas.drawCircle(x, y, 90f + 11 * i, paint)
    paint.style = Paint.Style.FILL
    paint.color = ink
    canvas.drawCircle(x, y, 84f, paint)
    paint.color = 0xFF141418.toInt()
    canvas.drawCircle(x, y, 14f, paint)
    return image
}

@Composable
internal fun Cover(track: Track, size: Int) {
    val art = artwork(track, large = false)
    val side = size * Palette.size / 100f
    val shape = RoundedCornerShape((side * .26f).dp)
    Box(Modifier.size(side.dp).clip(shape).background(Color(0xFF2C2D31))) {
        art?.let { Image(it.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
