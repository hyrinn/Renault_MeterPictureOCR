package com.example.meterpicture

import android.graphics.RectF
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
import com.google.mlkit.vision.common.InputImage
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
    val region = readingRegion(width.toFloat(), height.toFloat())
    return textBlocks.flatMap { it.lines }.mapNotNull { line ->
        line.elements.mapNotNull { element ->
            val box = element.boundingBox?.let(::RectF) ?: return@mapNotNull null
            mapToFrame(box)
            element.text.takeIf { region.contains(box) }
        }.joinToString(" ").takeIf(String::isNotBlank)
    }.joinToString("\n")
}

internal fun Text.textInMeterPhoto(image: InputImage): String {
    val rotationSwapsAxes = image.rotationDegrees == 90 || image.rotationDegrees == 270
    return if (rotationSwapsAxes) textInMeterRegion(image.height, image.width)
    else textInMeterRegion(image.width, image.height)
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
