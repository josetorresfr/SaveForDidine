package com.savefordidine.app.ui

import android.graphics.ImageDecoder
import android.media.ThumbnailUtils
import android.util.LruCache
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.savefordidine.app.head
import com.savefordidine.app.isVideo
import com.savefordidine.app.typeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Small pictures already decoded, up to an eighth of the memory. */
private val decoded = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Null when the file is neither an image nor a video, or cannot be read. A video not sent yet gives one of its pictures. */
private suspend fun decode(file: File, shortSide: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val video = isVideo(file.inputStream().use { typeOf(head(it)) })
        if (video) return@runCatching ThumbnailUtils.createVideoThumbnail(file, android.util.Size(640, 640), null).asImageBitmap()
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.setTargetSampleSize(max(1, min(info.size.width, info.size.height) / shortSide))
        }.asImageBitmap()
    }.getOrNull()
}

/** The picture of an item, or the first letter of its site. [file] gives the file, and may have to fetch it. */
@Composable
fun Picture(key: String, letter: String, modifier: Modifier = Modifier, file: suspend () -> File?) {
    val image by produceState(decoded[key], key) {
        if (value == null) value = file()?.let { decode(it, 300) }?.also { decoded.put(key, it) }
    }
    val look = LocalLook.current
    Box(modifier.background(look.select.copy(alpha = 0.3f)), Alignment.Center) {
        when (val found = image) {
            null -> Text(letter, color = look.ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            else -> Image(found, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Android's own player: a touch shows its buttons. [onError] when the phone cannot read this video. */
@Composable
fun VideoPlayer(file: File, description: String, onError: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier, Alignment.Center) {
        AndroidView(
            { context ->
                VideoView(context).apply {
                    contentDescription = description
                    setMediaController(MediaController(context).also { it.setAnchorView(this) })
                    setOnErrorListener { _, _, _ ->
                        onError()
                        true
                    }
                    setVideoPath(file.path)
                    start()
                }
            },
            onRelease = { it.stopPlayback() },
        )
    }
}

private const val MAX_ZOOM = 8f

private fun PointerInputScope.area() = Size(size.width.toFloat(), size.height.toFloat())

/** An image as large as the screen. Two fingers or a double tap to zoom, one finger to move around. */
@Composable
fun ZoomImage(file: File, description: String, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, file) { value = decode(file, 2000) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    fun move(area: Size, by: Float, center: Offset, pan: Offset) {
        val new = (zoom * by).coerceIn(1f, MAX_ZOOM)
        val from = center - Offset(area.width / 2, area.height / 2)
        val moved = (shift - from) * (new / zoom) + from + pan
        val limit = Offset(area.width * (new - 1) / 2, area.height * (new - 1) / 2)
        zoom = new
        shift = Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y))
    }
    Box(
        modifier.clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { move(area(), if (zoom > 1f) 0f else 3f, it, Offset.Zero) })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val center = event.calculateCentroid()
                        if ((event.changes.size > 1 || zoom > 1f) && center != Offset.Unspecified) {
                            move(area(), event.calculateZoom(), center, event.calculatePan())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        image?.let {
            Image(
                it,
                description,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = shift.x
                    translationY = shift.y
                },
                contentScale = ContentScale.Fit,
            )
        }
    }
}
