package com.example.meterpicture

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal data class MeterPhotoReading(val value: String, val rawText: String, val reviewReason: String?)

private val digitGroups = Regex("""[0-9]+(?:[.,][0-9]+)*""")
private val meterFormat = Regex("""[0-9]+(?:[.,][0-9]+)?""")
private val callbackExecutor = Executor { it.run() }

internal data class MeterOcrPass(val rawText: String, val verifiedValues: Set<String>)

// Initial threshold. Calibrate against labelled photos from the deployment site.
private const val MIN_SYMBOL_CONFIDENCE = 0.80f

internal fun isVerifiedMeterValue(value: String, symbols: List<Pair<String, Float>>): Boolean =
    meterFormat.matches(value) &&
        value.count(Char::isDigit) == 7 &&
        symbols.size == value.length &&
        symbols.zip(value.toList()).all { (symbol, expected) ->
            symbol.first == expected.toString() && symbol.second >= MIN_SYMBOL_CONFIDENCE
        }

internal fun assessMeterPhotoReadings(readings: List<MeterOcrPass>): MeterPhotoReading {
    val candidates = readings.flatMap { pass ->
        digitGroups.findAll(pass.rawText).map { it.value }
            .filter { meterFormat.matches(it) && it.count(Char::isDigit) == 7 }.toList()
    }.toSet()
    val agreed = candidates.singleOrNull()
    val rawText = readings.map { it.rawText }.filter(String::isNotBlank).distinct().joinToString("\n---\n")
    return when {
        candidates.isEmpty() -> MeterPhotoReading(
            "", rawText, "7자리 전체를 판독하지 못했습니다. 원본 사진을 확인하세요."
        )
        agreed == null -> MeterPhotoReading(
            "", rawText, "판독값이 일치하지 않습니다. 원본 사진을 확인하세요."
        )
        readings.any { agreed !in it.verifiedValues } -> MeterPhotoReading(
            "", rawText, "한 자리 이상을 확실히 판독하지 못했습니다. 원본 사진을 확인하세요."
        )
        else -> MeterPhotoReading(agreed, rawText, null)
    }
}

private fun Text.toMeterOcrPass(): MeterOcrPass {
    val verified = mutableSetOf<String>()
    for (block in textBlocks) {
        for (line in block.lines) {
            for (element in line.elements) {
                if (isVerifiedMeterValue(element.text, element.symbols.map { it.text to it.confidence })) {
                    verified.add(element.text)
                }
            }
        }
    }
    return MeterOcrPass(text, verified)
}

internal suspend fun readMeterPhoto(photo: File, recognizer: TextRecognizer): MeterPhotoReading =
    withContext(Dispatchers.IO) {
        val original = cropToMeterGuide(photo)
        try {
            val originalText = readOcrBitmap(original.copy(Bitmap.Config.ARGB_8888, false), recognizer)
            val normalText = readOcrBitmap(contrastBitmap(original, invert = false), recognizer)
            val invertedText = readOcrBitmap(contrastBitmap(original, invert = true), recognizer)
            assessMeterPhotoReadings(listOf(originalText, normalText, invertedText))
        } finally {
            original.recycle()
        }
    }

private fun contrastBitmap(source: Bitmap, invert: Boolean): Bitmap {
    val pixels = IntArray(source.width * source.height)
    source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
    val histogram = IntArray(256)
    for (index in pixels.indices) {
        val color = pixels[index]
        val luminance = (77 * ((color ushr 16) and 255) + 150 * ((color ushr 8) and 255) +
            29 * (color and 255)) ushr 8
        pixels[index] = luminance
        histogram[luminance]++
    }

    // Ignore a small number of very bright and very dark pixels when setting the contrast.
    val tail = (pixels.size / 100).coerceAtLeast(1)
    var low = 0
    var high = 255
    var count = histogram[low]
    while (count < tail && low < high) count += histogram[++low]
    count = histogram[high]
    while (count < tail && high > low) count += histogram[--high]
    val range = high - low
    for (index in pixels.indices) {
        val gray = if (range >= 16) ((pixels[index] - low) * 255 / range).coerceIn(0, 255) else pixels[index]
        val value = if (invert) 255 - gray else gray
        pixels[index] = 0xff000000.toInt() or (value shl 16) or (value shl 8) or value
    }
    return Bitmap.createBitmap(pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
}

private suspend fun readOcrBitmap(bitmap: Bitmap, recognizer: TextRecognizer): MeterOcrPass =
    suspendCancellableCoroutine { continuation ->
        val task = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
        } catch (e: Exception) {
            bitmap.recycle()
            continuation.resumeWithException(e)
            return@suspendCancellableCoroutine
        }

        // ML Kit may still be using the bitmap after the caller is cancelled.
        task.addOnCompleteListener(callbackExecutor) { completed ->
            bitmap.recycle()
            continuation.resumeWith(runCatching { completed.result.toMeterOcrPass() })
        }
    }
