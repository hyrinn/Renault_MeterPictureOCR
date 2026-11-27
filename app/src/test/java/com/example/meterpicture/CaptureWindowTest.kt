package com.example.meterpicture

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureWindowTest {
    @Test
    fun includesStartAndAnAlignedEnd() {
        val window = CaptureWindow(LocalTime.of(9, 0), LocalTime.of(18, 0), 60)
        assertEquals(10, window.slots.size)
        assertEquals(LocalTime.of(18, 0), window.slots.last())
        assertEquals(window, CaptureWindow.decode(window.encode()))
    }

    @Test
    fun minuteIntervalsStopAtWindowEndAndAdvanceToNextDay() {
        val window = CaptureWindow(LocalTime.of(9, 0), LocalTime.of(9, 36), 15)
        val settings = MeterSettings(captureWindow = window)
        assertEquals(listOf("09:00", "09:15", "09:30"), window.slots.map(LocalTime::toString))
        assertEquals(time("2026-11-28T09:00:00+09:00"), settings.nextCapture(time("2026-11-27T09:30:00+09:00")))
        assertNull(settings.copy(through = LocalDate.of(2026, 11, 27)).nextCapture(time("2026-11-27T09:30:00+09:00")))
    }

    @Test
    fun legacyFixedTimesAndHourlyDefaultRemainAvailable() {
        val now = time("2026-11-27T09:33:00+09:00")
        assertEquals(LocalTime.of(11, 20), MeterSettings(times = listOf(LocalTime.of(11, 20))).nextCapture(now)?.toLocalTime())
        assertEquals(LocalTime.of(10, 0), MeterSettings().nextCapture(now)?.toLocalTime())
    }

    private fun time(value: String): ZonedDateTime = ZonedDateTime.parse(value)
}
