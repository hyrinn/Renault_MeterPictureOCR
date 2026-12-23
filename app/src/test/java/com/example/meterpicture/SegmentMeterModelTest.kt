package com.example.meterpicture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SegmentMeterModelTest {
    @Test
    fun inputKeepsChannelOrderAndRange() {
        val input = segmentModelInput(IntArray(768 * 240) { 0xffff0000.toInt() }, 768, 240)
        val plane = SEGMENT_INPUT_WIDTH * SEGMENT_INPUT_HEIGHT
        assertEquals(3 * plane, input.size)
        assertEquals(1f, input[0], 1e-4f)
        assertEquals(-1f, input[plane], 1e-4f)
        assertEquals(-1f, input[2 * plane], 1e-4f)
    }

    @Test
    fun shrinkingAveragesCoveredPixels() {
        val pixels = IntArray(256 * 64) { if (it % 2 == 0) 0xffffffff.toInt() else 0xff000000.toInt() }
        segmentModelInput(pixels, 256, 64).forEach { assertEquals(0f, it, 1e-4f) }
    }

    @Test
    fun decodingStopsAtEndAndKeepsLeadingZerosAndDecimal() {
        val reading = decodeSegmentProbabilities(steps("001234.5", 0.95f))
        assertEquals("001234.5", reading.text)
        assertEquals("001234.5", assessSegmentReading(reading).value)
        assertNull(assessSegmentReading(reading).reviewReason)
    }

    @Test
    fun lowConfidenceOrMissingDigitRequiresReview() {
        for (reading in listOf(steps("0012345", 0.7f), steps("001234", 0.95f)).map(::decodeSegmentProbabilities)) {
            assertEquals("", assessSegmentReading(reading).value)
            assertNotNull(assessSegmentReading(reading).reviewReason)
        }
    }

    private fun steps(text: String, confidence: Float): Array<FloatArray> = Array(9) { step ->
        FloatArray(12).also { row ->
            if (step < text.length) row["0123456789.".indexOf(text[step]) + 1] = confidence else row[0] = 1f
        }
    }
}
