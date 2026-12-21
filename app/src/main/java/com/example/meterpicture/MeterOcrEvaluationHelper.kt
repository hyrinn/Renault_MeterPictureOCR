package com.example.meterpicture

private val testDigitGroups = Regex("""[0-9]+(?:[.,][0-9]+)*""")
private val testMeterFormat = Regex("""[0-9]+(?:[.,][0-9]+)?""")

internal fun escapeCsv(value: String): String = "\"${value.replace("\"", "\"\"")}\""

internal fun csvRow(image: String, prediction: String): String {
    return "${escapeCsv(image)},${escapeCsv(prediction.takeUnless { it == "--" }.orEmpty())}\n"
}

internal fun csvRowDetail(
    image: String,
    pred: String,
    candidate: String,
    reviewReason: String,
    elapsedMs: Long,
    warmup: Boolean,
    rawText: String
): String {
    return listOf(
        escapeCsv(image),
        escapeCsv(pred),
        escapeCsv(candidate),
        escapeCsv(reviewReason),
        elapsedMs.toString(),
        warmup.toString(),
        escapeCsv(rawText)
    ).joinToString(",") + "\n"
}

internal fun extractCandidate(rawText: String): String {
    val matches = testDigitGroups.findAll(rawText).map { it.value }
        .filter { testMeterFormat.matches(it) && it.count(Char::isDigit) == 7 }.toList()
    return matches.firstOrNull() ?: ""
}
