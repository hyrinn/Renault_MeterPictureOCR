package com.example.meterpicture

import java.io.File
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val officialDateTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val captureFilenameFormat = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")

internal fun meterPhotoFile(filesDir: File, folderName: String, requestedAt: ZonedDateTime): File {
    val folder = File(filesDir, folderName)
    check(folder.isDirectory || folder.mkdirs() || folder.isDirectory) { "사진 저장 폴더 생성 실패" }
    return File(folder, "meter_${requestedAt.format(captureFilenameFormat)}.jpg")
}

// OCR 숫자 추출
internal fun extractNumber(text: String): String {

    return Regex("""\d+(?:[.,]\d+)*""")
        .findAll(text)
        .map { it.value }
        .maxByOrNull {
            it.count { char -> char.isDigit() }
        } ?: "--"
}

// 공식 데이터만 CSV 저장
@Synchronized
internal fun saveOfficialRecord(
    filesDir: File,
    name: String,
    value: String,
    scheduledTime: ZonedDateTime,
    requestedAt: ZonedDateTime,
    savedAt: ZonedDateTime,
    photo: File,
    meterId: String? = null
): Boolean {

    val folder = File(
        filesDir,
        "official_records"
    )

    if (!folder.exists() && !folder.mkdirs()) {
        error("공식 기록 폴더 생성 실패")
    }

    val csvFile = File(
        folder,
        "meter_records.csv"
    )

    val slot = scheduledTime
        .toOffsetDateTime()
        .toString()

    // 같은 미터기의 같은 정기 검침 중복 방지
    val recordKey = "$slot|${meterId ?: name}"

    val escapedKey = csvEscape(recordKey)

    if (csvFile.exists()) {

        val duplicate = csvFile.useLines { lines ->

            lines.any {
                it.startsWith("$escapedKey,")
            }
        }

        if (duplicate) {
            return false
        }
    }

    if (!csvFile.exists() || csvFile.length() == 0L) {

        csvFile.writeText(
            "record_id,meter_name," +
                    "scheduled_time,requested_time," +
                    "saved_time,meter_value,image_path\n"
        )
    }

    val record = listOf(
        recordKey,
        name,
        slot,
        requestedAt.format(officialDateTimeFormat),
        savedAt.format(officialDateTimeFormat),
        value,
        "scheduled_images/${photo.name}"
    ).joinToString(",") {
        csvEscape(it)
    }

    csvFile.appendText("$record\n")

    return true
}

private fun csvEscape(value: String): String {

    val cleaned = value
        .replace("\r", " ")
        .replace("\n", " ")
        .replace("\"", "\"\"")

    return "\"$cleaned\""
}

