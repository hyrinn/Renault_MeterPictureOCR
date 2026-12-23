package com.example.meterpicture

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

// PARSeq-tiny를 7세그먼트 숫자로 파인튜닝한 모델의 입출력 규격.
// tools/segment_ocr/common.py 와 export_onnx.py 를 바꾸면 여기도 함께 바꿔야 합니다.
internal const val SEGMENT_INPUT_WIDTH = 128
internal const val SEGMENT_INPUT_HEIGHT = 32
private const val SEGMENT_CHARSET = "0123456789."

internal data class SegmentReading(val symbols: List<Pair<String, Float>>) {
    val text: String get() = symbols.joinToString("") { it.first }
}

/** 긴 축이 줄어들 때 덮는 픽셀을 면적 비율로 평균합니다 (OpenCV INTER_AREA 축소와 같은 방식). */
private fun areaWeights(source: Int, target: Int): List<Pair<Int, FloatArray>> {
    val scale = source.toDouble() / target
    return List(target) { index ->
        val start = index * scale
        val end = min((index + 1) * scale, source.toDouble())
        val first = floor(start + 1e-9).toInt().coerceIn(0, source - 1)
        val last = (ceil(end - 1e-9).toInt() - 1).coerceIn(first, source - 1)
        val weights = FloatArray(last - first + 1) { offset ->
            (min(end, first + offset + 1.0) - maxOf(start, (first + offset).toDouble())).toFloat()
        }
        val total = weights.sum()
        for (i in weights.indices) weights[i] /= total
        first to weights
    }
}

/** ARGB 픽셀을 모델 입력(RGB, 1x3x32x128, -1..1)으로 바꿉니다. */
internal fun segmentModelInput(pixels: IntArray, width: Int, height: Int): FloatArray {
    require(width > 0 && height > 0 && pixels.size == width * height)
    val columns = areaWeights(width, SEGMENT_INPUT_WIDTH)
    val rows = areaWeights(height, SEGMENT_INPUT_HEIGHT)
    val plane = SEGMENT_INPUT_WIDTH * SEGMENT_INPUT_HEIGHT
    val output = FloatArray(3 * plane)
    for ((y, row) in rows.withIndex()) {
        for ((x, column) in columns.withIndex()) {
            var red = 0f
            var green = 0f
            var blue = 0f
            for ((dy, rowWeight) in row.second.withIndex()) {
                val offset = (row.first + dy) * width + column.first
                for ((dx, columnWeight) in column.second.withIndex()) {
                    val color = pixels[offset + dx]
                    val weight = rowWeight * columnWeight
                    red += weight * ((color ushr 16) and 255)
                    green += weight * ((color ushr 8) and 255)
                    blue += weight * (color and 255)
                }
            }
            val index = y * SEGMENT_INPUT_WIDTH + x
            output[index] = red / 127.5f - 1f
            output[plane + index] = green / 127.5f - 1f
            output[2 * plane + index] = blue / 127.5f - 1f
        }
    }
    return output
}

/** 위치별 확률에서 끝 표시(0번)가 나올 때까지 가장 높은 글자를 읽습니다. */
internal fun decodeSegmentProbabilities(probabilities: Array<FloatArray>): SegmentReading {
    val symbols = mutableListOf<Pair<String, Float>>()
    for (step in probabilities) {
        val best = step.indices.maxBy { step[it] }
        if (best == 0) break
        symbols += SEGMENT_CHARSET[best - 1].toString() to step[best]
    }
    return SegmentReading(symbols)
}

internal class SegmentMeterModel(model: ByteArray) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        environment.createSession(model, options)
    }

    fun read(pixels: IntArray, width: Int, height: Int): SegmentReading {
        val input = FloatBuffer.wrap(segmentModelInput(pixels, width, height))
        val shape = longArrayOf(1, 3, SEGMENT_INPUT_HEIGHT.toLong(), SEGMENT_INPUT_WIDTH.toLong())
        return OnnxTensor.createTensor(environment, input, shape).use { tensor ->
            session.run(mapOf("image" to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                val probabilities = result[0].value as Array<Array<FloatArray>>
                decodeSegmentProbabilities(probabilities[0])
            }
        }
    }

    override fun close() = session.close()
}
