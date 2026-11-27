package com.example.meterpicture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeterReportTest {
    @Test
    fun graphAcceptsCommonMeterNumberFormats() {
        assertEquals(1141.0, reportReading("1,141.0")!!, 0.0)
        assertEquals(12584.6, reportReading("012584,6")!!, 0.0)
        assertEquals(12584.6, reportReading("12.584,6")!!, 0.0)
        assertEquals(12584.0, reportReading("12,584")!!, 0.0)
    }

    @Test
    fun graphOmitsMissingReadings() {
        assertNull(reportReading("--"))
        assertNull(reportReading("미인식"))
    }
}
