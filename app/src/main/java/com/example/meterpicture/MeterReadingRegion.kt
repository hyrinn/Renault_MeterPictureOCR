package com.example.meterpicture

import android.graphics.RectF
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import kotlin.math.floor
import kotlin.math.ceil
import android.util.Rational
import androidx.camera.core.ViewPort
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.text.Text

internal const val METER_PREVIEW_ASPECT = 4f / 3f

internal fun meterViewPort(rotation: Int): ViewPort = ViewPort.Builder(Rational(4, 3), rotation)
    .setScaleType(ViewPort.FILL_CENTER)
    .build()

private fun readingRegion(width: Float, height: Float) =
    RectF(width * 0.12f, height * 0.34f, width * 0.88f, height * 0.66f)

internal fun Text.textInMeterRegion(
    width: Int,
    height: Int,
    mapToFrame: (RectF) -> Unit = {}
): String {
    val liveRegion = RectF(width * 0.05f, height * 0.20f, width * 0.95f, height * 0.80f)
    return textBlocks.flatMap { it.lines }.mapNotNull { line ->
        line.elements.mapNotNull { element ->
            val box = element.boundingBox?.let(::RectF) ?: return@mapNotNull null
            mapToFrame(box)
            element.text.takeIf { liveRegion.intersects(box.left, box.top, box.right, box.bottom) }
        }.joinToString(" ").takeIf(String::isNotBlank)
    }.joinToString("\n")
}

internal fun decodeOrientedMeterPhoto(file: File, maxDimension: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val orientation = runCatching {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
    }
    if (matrix.isIdentity) return bitmap
    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (rotated !== bitmap) bitmap.recycle()
    return rotated
}

internal fun cropToMeterGuide(photo: File): Bitmap {
    val oriented = decodeOrientedMeterPhoto(photo, maxDimension = 2_560)
        ?: throw java.io.IOException("촬영 시각 사진을 읽지 못했습니다.")
    val region = RectF(
        oriented.width * 0.05f,
        oriented.height * 0.15f,
        oriented.width * 0.95f,
        oriented.height * 0.85f
    )
    val left = floor(region.left).toInt().coerceIn(0, oriented.width - 1)
    val top = floor(region.top).toInt().coerceIn(0, oriented.height - 1)
    val right = ceil(region.right).toInt().coerceIn(left + 1, oriented.width)
    val bottom = ceil(region.bottom).toInt().coerceIn(top + 1, oriented.height)
    val crop = try {
        Bitmap.createBitmap(oriented, left, top, right - left, bottom - top)
    } catch (e: RuntimeException) {
        oriented.recycle()
        throw e
    }
    if (crop !== oriented) oriented.recycle()
    return crop
}

@Composable
internal fun MeterRegionGuide(detected: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val box = readingRegion(size.width, size.height)
        val shade = Color.Black.copy(alpha = 0.32f)
        drawRect(shade, size = Size(size.width, box.top))
        drawRect(shade, Offset(0f, box.bottom), Size(size.width, size.height - box.bottom))
        drawRect(shade, Offset(0f, box.top), Size(box.left, box.height()))
        drawRect(shade, Offset(box.right, box.top), Size(size.width - box.right, box.height()))
        drawRoundRect(
            color = if (detected) Color(0xFF56E9AF) else Color.White,
            topLeft = Offset(box.left, box.top),
            size = Size(box.width(), box.height()),
            cornerRadius = CornerRadius(10.dp.toPx()),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
