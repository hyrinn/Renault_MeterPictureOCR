package com.example.meterpicture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterPhotoOcrTest {
    @Test
    fun agreesAcrossAllPassesAndPreservesLeadingZerosAndDecimal() {
        val reading = assessMeterPhotoReadings(listOf(pass("001234.5"), pass("001234.5"), pass("001234.5")))
        assertEquals("001234.5", reading.value)
        assertNull(reading.reviewReason)
    }

    @Test
    fun conflictingLastDigitRequiresReviewEvenWithTwoVotes() {
        assertRejected(pass("0012345"), pass("0012345"), pass("0012346"))
    }

    @Test
    fun missingDigitInOnePassRequiresReviewEvenWithTwoVotes() {
        assertRejected(pass("0012345"), pass("0012345"), MeterOcrPass("001234", emptySet()))
    }

    @Test
    fun lowConfidenceDigitRequiresReviewEvenWhenTextMatches() {
        val value = "0012345"
        val symbols = value.map { it.toString() to 0.95f }
        assertTrue(isVerifiedMeterValue(value, symbols))
        val weak = symbols.toMutableList().apply { this[3] = "2" to 0.79f }
        assertFalse(isVerifiedMeterValue(value, weak))
        assertFalse(isVerifiedMeterValue(value, symbols.dropLast(1)))
        assertRejected(pass(value), pass(value), MeterOcrPass(value, emptySet()))
    }

    private fun pass(value: String) = MeterOcrPass(value, setOf(value))

    private fun assertRejected(vararg passes: MeterOcrPass) {
        val reading = assessMeterPhotoReadings(passes.toList())
        assertEquals("", reading.value)
        assertNotNull(reading.reviewReason)
    }
}
