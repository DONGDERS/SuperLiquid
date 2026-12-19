package io.github.liuran001.mmliquidglass.ui.screen.colorpalette

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal data class WallpaperCropTransform(
    val turns: Int = 0,
    val zoom: Float = 1f,
    val offset: Offset = Offset.Zero,
) {
    private fun oriented(bitmap: Bitmap) = if (turns % 2 == 0) {
        Size(bitmap.width.toFloat(), bitmap.height.toFloat())
    } else Size(bitmap.height.toFloat(), bitmap.width.toFloat())

    private fun scale(bitmap: Bitmap, frame: Size): Float {
        val image = oriented(bitmap)
        return maxOf(frame.width / image.width, frame.height / image.height) * zoom
    }

    fun clamp(bitmap: Bitmap, frame: Size): WallpaperCropTransform {
        val source = oriented(bitmap)
        val scale = scale(bitmap, frame)
        val horizontal = ((source.width * scale - frame.width) / 2f).coerceAtLeast(0f)
        val vertical = ((source.height * scale - frame.height) / 2f).coerceAtLeast(0f)
        return copy(offset = Offset(offset.x.coerceIn(-horizontal, horizontal), offset.y.coerceIn(-vertical, vertical)))
    }

    fun matrix(bitmap: Bitmap, frame: Size, outputScale: Float = 1f): Matrix {
        val scale = scale(bitmap, frame)
        return Matrix().apply {
            setTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
            postScale(scale, scale)
            postRotate(turns * 90f)
            postTranslate(frame.width / 2f + offset.x, frame.height / 2f + offset.y)
            postScale(outputScale, outputScale)
        }
    }

    fun render(bitmap: Bitmap, frame: Size): Bitmap {
        val factor = minOf(2560f / maxOf(frame.width, frame.height), 1f / scale(bitmap, frame))
        val output = Bitmap.createBitmap(
            (frame.width * factor).roundToInt().coerceAtLeast(1),
            (frame.height * factor).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        android.graphics.Canvas(output).drawBitmap(
            bitmap, matrix(bitmap, frame, factor), Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return output
    }
}

internal class WallpaperCropState {
    var frame by mutableStateOf(Size.Zero)
        private set
    var transform by mutableStateOf(WallpaperCropTransform())
        private set

    fun resize(size: Size) {
        if (size != frame) {
            frame = size
            recenter()
        }
    }

    fun recenter(turns: Int = transform.turns) {
        transform = WallpaperCropTransform(turns = turns)
    }

    fun drag(bitmap: Bitmap, centroid: Offset, pan: Offset, factor: Float) {
        if (frame.isEmpty() || !factor.isFinite()) return
        val nextZoom = (transform.zoom * factor).coerceIn(1f, 8f)
        val pivot = centroid - Offset(frame.width / 2f, frame.height / 2f)
        val nextOffset = pivot + pan + (transform.offset - pivot) * (nextZoom / transform.zoom)
        transform = transform.copy(zoom = nextZoom, offset = nextOffset).clamp(bitmap, frame)
    }
}

@Composable
internal fun WallpaperCropViewport(
    bitmap: Bitmap,
    aspect: Float,
    crop: WallpaperCropState,
    enabled: Boolean,
    radius: Dp,
    modifier: Modifier,
) {
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, maxHeight * aspect)
        Canvas(
            Modifier.size(width, width / aspect)
                .clip(RoundedCornerShape(radius))
                .background(Color.Black)
                .onSizeChanged { crop.resize(Size(it.width.toFloat(), it.height.toFloat())) }
                .pointerInput(bitmap, enabled) {
                    if (enabled) detectTransformGestures { centroid, pan, zoom, _ ->
                        crop.drag(bitmap, centroid, pan, zoom)
                    }
                },
        ) {
            if (!size.isEmpty()) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(bitmap, crop.transform.matrix(bitmap, size), paint)
                }
                drawCropGuides()
            }
        }
    }
}

private fun DrawScope.drawCropGuides() {
    val grid = Color.White.copy(alpha = 0.22f)
    for (third in listOf(1f / 3f, 2f / 3f)) {
        val vertical = size.width * third
        val horizontal = size.height * third
        drawLine(grid, Offset(vertical, 0f), Offset(vertical, size.height), 0.8.dp.toPx())
        drawLine(grid, Offset(0f, horizontal), Offset(size.width, horizontal), 0.8.dp.toPx())
    }
    val inset = 1.dp.toPx()
    drawRect(Color.White.copy(alpha = 0.24f), style = Stroke(inset))
    val length = minOf(size.width, size.height) * 0.09f
    for (horizontal in listOf(inset, size.width - inset)) {
        for (vertical in listOf(inset, size.height - inset)) {
            val origin = Offset(horizontal, vertical)
            val right = Offset(if (horizontal == inset) length else -length, 0f)
            val down = Offset(0f, if (vertical == inset) length else -length)
            for (end in listOf(origin + right, origin + down)) {
                drawLine(Color.Black.copy(alpha = 0.35f), origin, end, 4.5.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, origin, end, 3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
