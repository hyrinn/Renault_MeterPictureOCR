package com.example.meterpicture

import java.text.Normalizer

private const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
private const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
private const val FINALS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
private val doubleVowels = mapOf("ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ')
private val doubleFinals = mapOf(
    "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ',
    "ㄹㅂ" to 'ㄼ', "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ'
)

internal val compatibilityJamoRuns = Regex("[ㄱ-ㅎㅏ-ㅣ]+")

internal fun normalizeKoreanText(text: String): String = Normalizer.normalize(
    compatibilityJamoRuns.replace(text) { composeCompatibilityJamo(it.value) },
    Normalizer.Form.NFC
)

internal fun composeCompatibilityJamo(text: String): String = buildString {
    for (key in text) {
        val replacement = lastOrNull()?.let { combine(it, key) }
        if (replacement == null) {
            append(key)
        } else {
            setLength(length - 1)
            append(replacement)
        }
    }
}

private fun combine(previous: Char, key: Char): String? {
    val nextVowel = VOWELS.indexOf(key)
    val nextFinal = FINALS.indexOf(key)
    val standaloneInitial = INITIALS.indexOf(previous)
    if (standaloneInitial >= 0 && nextVowel >= 0) return syllable(standaloneInitial, nextVowel, 0).toString()
    if (previous !in '가'..'힣') return null

    val index = previous.code - '가'.code
    val initial = index / (21 * 28)
    val vowel = index / 28 % 21
    val final = index % 28
    if (nextVowel >= 0) {
        if (final == 0) {
            val combined = doubleVowels["${VOWELS[vowel]}$key"] ?: return null
            return syllable(initial, VOWELS.indexOf(combined), 0).toString()
        }
        val parts = doubleFinals.entries.firstOrNull { it.value == FINALS[final] }?.key
        val remaining = if (parts == null) 0 else FINALS.indexOf(parts.first())
        val carried = INITIALS.indexOf(parts?.last() ?: FINALS[final])
        return "${syllable(initial, vowel, remaining)}${syllable(carried, nextVowel, 0)}"
    }
    if (nextFinal <= 0) return null
    if (final == 0) return syllable(initial, vowel, nextFinal).toString()
    val combined = doubleFinals["${FINALS[final]}$key"] ?: return null
    return syllable(initial, vowel, FINALS.indexOf(combined)).toString()
}

private fun syllable(initial: Int, vowel: Int, final: Int): Char =
    ('가'.code + (initial * 21 + vowel) * 28 + final).toChar()
