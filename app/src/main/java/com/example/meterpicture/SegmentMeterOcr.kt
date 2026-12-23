package com.example.meterpicture

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val SEGMENT_MODEL_ASSET = "segment_parseq_tiny.onnx"

internal fun loadSegmentMeterModel(context: Context): SegmentMeterModel =
    SegmentMeterModel(context.assets.open(SEGMENT_MODEL_ASSET).use { it.readBytes() })

internal fun assessSegmentReading(reading: SegmentReading): MeterPhotoReading {
    val text = reading.text
    val verified = if (isVerifiedMeterValue(text, reading.symbols)) setOf(text) else emptySet()
    return assessMeterPhotoReadings(listOf(MeterOcrPass(text, verified)))
}

/** 가이드 영역을 7세그먼트 전용 모델로 읽습니다. 확정 기준은 ML Kit 경로와 같습니다. */
internal suspend fun readMeterPhotoWithSegmentModel(photo: File, model: SegmentMeterModel): MeterPhotoReading =
    withContext(Dispatchers.Default) {
        val crop = cropToMeterGuide(photo)
        val width = crop.width
        val height = crop.height
        val pixels = IntArray(width * height)
        try {
            crop.getPixels(pixels, 0, width, 0, 0, width, height)
        } finally {
            crop.recycle()
        }
        assessSegmentReading(model.read(pixels, width, height))
    }
