package com.example.meterpicture

import org.junit.Assert.assertEquals
import org.junit.Test

class MeterOcrEvaluationCsvTest {
    @Test
    fun testEscapeCsv() {
        assertEquals("\"hello\"", escapeCsv("hello"))
        assertEquals("\"hello \"\"world\"\"\"", escapeCsv("hello \"world\""))
    }

    @Test
    fun testCsvRowDetail() {
        val row = csvRowDetail("img1.jpg", "0012345", "0012345", "", 1200L, true, "sample text")
        assertEquals("\"img1.jpg\",\"0012345\",\"0012345\",\"\",1200,true,\"sample text\"\n", row)
    }

    @Test
    fun testExtractCandidate() {
        val text = "some text 0012345 other text"
        assertEquals("0012345", extractCandidate(text))
    }
}
