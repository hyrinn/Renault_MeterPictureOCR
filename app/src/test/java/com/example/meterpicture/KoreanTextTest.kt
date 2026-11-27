package com.example.meterpicture

import org.junit.Assert.assertEquals
import org.junit.Test

class KoreanTextTest {
    @Test
    fun combinesCompatibilityJamoWithMixedText() {
        assertEquals("공장 02", normalizeKoreanText("ㄱㅗㅇㅈㅏㅇ 02"))
        assertEquals("전력 미터기", normalizeKoreanText("전력 ㅁㅣㅌㅓㄱㅣ"))
        assertEquals("공장 02", normalizeKoreanText("공장 02"))
    }

    @Test
    fun handlesCompoundPartsAndExistingModernJamo() {
        assertEquals("관", normalizeKoreanText("ㄱㅗㅏㄴ"))
        assertEquals("달기", normalizeKoreanText("ㄷㅏㄹㄱㅣ"))
        assertEquals("공장", normalizeKoreanText("\u1100\u1169\u11BC\u110C\u1161\u11BC"))
    }
}
