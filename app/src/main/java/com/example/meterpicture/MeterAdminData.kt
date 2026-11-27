package com.example.meterpicture

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers

internal val meterDatabaseDispatcher = Dispatchers.IO.limitedParallelism(1)

internal enum class ExportFormat { CSV, JSON }

internal enum class ExportField(val label: String) {
    NAME("미터기 이름"), LOCATION("위치"), VALUE("검침값"), SAVED_AT("촬영 시각"),
    SCHEDULED_AT("예약 시각"), TYPE("촬영 종류"), IMAGE("사진 경로"), OCR("OCR 원문")
}

internal data class CaptureWindow(val start: LocalTime, val end: LocalTime, val intervalMinutes: Int) {
    init {
        require(start <= end && intervalMinutes in 1..1440)
    }

    val slots: List<LocalTime> = (start.toSecondOfDay() / 60..end.toSecondOfDay() / 60 step intervalMinutes)
        .map { LocalTime.of(it / 60, it % 60) }

    fun encode(): String = "$start,$end,$intervalMinutes"

    companion object {
        val AllDay = CaptureWindow(LocalTime.MIDNIGHT, LocalTime.of(23, 59), 60)

        fun decode(value: String): CaptureWindow? = runCatching {
            val (start, end, interval) = value.split(',')
            CaptureWindow(LocalTime.parse(start), LocalTime.parse(end), interval.toInt())
        }.getOrNull()
    }
}

internal data class MeterSettings(
    val times: List<LocalTime> = emptyList(),
    val from: LocalDate? = null,
    val through: LocalDate? = null,
    val format: ExportFormat = ExportFormat.CSV,
    val fields: Set<ExportField> = ExportField.entries.toSet(),
    val captureWindow: CaptureWindow? = null
) {
    private val scheduledTimes = captureWindow?.slots ?: times
    fun nextCapture(now: ZonedDateTime): ZonedDateTime? {
        val today = now.toLocalDate()
        var date = from?.takeIf { it > today } ?: today
        while (through == null || date <= through) {
            if (scheduledTimes.isEmpty()) {
                val nextHour = now.truncatedTo(ChronoUnit.HOURS).plusHours(1)
                val candidate = maxOf(date.atStartOfDay(now.zone), nextHour)
                if (through == null || candidate.toLocalDate() <= through) return candidate
                return null
            }
            scheduledTimes.asSequence().map { date.atTime(it).atZone(now.zone) }
                .filter { it.toLocalDate() == date && it > now }
                .minOrNull()
                ?.let { return it }
            date = date.plusDays(1)
        }
        return null
    }

    fun save(preferences: SharedPreferences) {
        preferences.edit()
            .putString("capture_times", times.joinToString(","))
            .putString("capture_window", captureWindow?.encode())
            .putString("capture_from", from?.toString())
            .putString("capture_through", through?.toString())
            .putString("export_format", format.name)
            .putStringSet("export_fields", fields.map { it.name }.toSet())
            .apply()
    }

    companion object {
        fun load(preferences: SharedPreferences): MeterSettings {
            val fields = preferences.getStringSet("export_fields", null)
            return MeterSettings(
                times = preferences.getString("capture_times", "").orEmpty()
                    .split(",").mapNotNull { runCatching { LocalTime.parse(it) }.getOrNull() }
                    .distinct().sorted(),
                from = preferences.getString("capture_from", null)?.let(LocalDate::parse),
                through = preferences.getString("capture_through", null)?.let(LocalDate::parse),
                format = ExportFormat.entries.firstOrNull {
                    it.name == preferences.getString("export_format", null)
                } ?: ExportFormat.CSV,
                fields = ExportField.entries.filter { fields == null || it.name in fields }.toSet(),
                captureWindow = preferences.getString("capture_window", null)?.let(CaptureWindow::decode)
            )
        }
    }
}

internal enum class ReviewStatus(val label: String) {
    OK("인식 완료"), NEEDS_REVIEW("검토 필요"), CORRECTED("수정 완료"), EXCLUDED("제외")
}

internal data class MeterPhotoRecord(
    val path: String,
    val name: String,
    val location: String,
    val type: String,
    val requestedAt: String,
    val savedAt: String,
    val scheduledAt: String?,
    val value: String = "",
    val rawText: String = "",
    val status: ReviewStatus = ReviewStatus.NEEDS_REVIEW,
    val note: String = "",
    val meterId: String? = null,
    val photoRemoved: Boolean = false
)

internal class MeterPhotoDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "meter_photos.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE photos (
                path TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                location TEXT NOT NULL,
                type TEXT NOT NULL,
                requested_at TEXT NOT NULL,
                saved_at TEXT NOT NULL,
                scheduled_at TEXT,
                value TEXT NOT NULL,
                raw_text TEXT NOT NULL,
                status TEXT NOT NULL,
                note TEXT NOT NULL,
                meter_id TEXT,
                photo_removed INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE photos ADD COLUMN meter_id TEXT")
        if (oldVersion < 3) db.execSQL("ALTER TABLE photos ADD COLUMN photo_removed INTEGER NOT NULL DEFAULT 0")
    }

    fun add(record: MeterPhotoRecord) {
        writableDatabase.insertOrThrow("photos", null, values(record))
    }

    private fun values(record: MeterPhotoRecord) = ContentValues().apply {
        put("path", record.path)
        put("name", record.name)
        put("location", record.location)
        put("type", record.type)
        put("requested_at", record.requestedAt)
        put("saved_at", record.savedAt)
        put("scheduled_at", record.scheduledAt)
        put("value", record.value)
        put("raw_text", record.rawText)
        put("status", record.status.name)
        put("note", record.note)
        put("meter_id", record.meterId)
    }

    fun importExistingPhotos(filesDir: File, cutoff: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val directories = mapOf(
                "manual_images" to "MANUAL",
                "scheduled_images" to "SCHEDULED",
                "test_images" to "TEST"
            )
            for ((directory, type) in directories) {
                for (file in File(filesDir, directory).listFiles().orEmpty()) {
                    val modified = file.lastModified()
                    if (!file.isFile || !file.name.startsWith("meter_") ||
                        file.extension != "jpg" || modified !in 1..cutoff
                    ) continue

                    val savedAt = Instant.ofEpochMilli(modified)
                        .atZone(ZoneId.systemDefault()).toOffsetDateTime().toString()
                    val record = MeterPhotoRecord(
                        path = "$directory/${file.name}",
                        name = "기존 촬영",
                        location = "",
                        type = type,
                        requestedAt = "",
                        savedAt = savedAt,
                        scheduledAt = null,
                        note = "이전 버전에서 저장한 사진입니다. 검침값을 확인하세요."
                    )
                    db.insertWithOnConflict("photos", null, values(record), SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun list(): List<MeterPhotoRecord> = readableDatabase.query(
        "photos", null, null, null, null, null, "saved_at DESC, rowid DESC"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                fun get(key: String) = cursor.getString(cursor.getColumnIndexOrThrow(key))
                add(MeterPhotoRecord(
                    get("path"), get("name"), get("location"), get("type"),
                    get("requested_at"), get("saved_at"), get("scheduled_at"),
                    get("value"), get("raw_text"), ReviewStatus.valueOf(get("status")), get("note"), get("meter_id"),
                    cursor.getInt(cursor.getColumnIndexOrThrow("photo_removed")) != 0
                ))
            }
        }
    }

    fun deletePhoto(filesDir: File, path: String) {
        withPhotoRemoval(filesDir, path) { database ->
            database.delete("photos", "path = ?", arrayOf(path)) != 0
        }
    }

    fun saveReadingAndRemovePhoto(filesDir: File, path: String, value: String, note: String) {
        withPhotoRemoval(filesDir, path) { database ->
            val updated = database.update("photos", ContentValues().apply {
                put("value", value)
                put("status", ReviewStatus.CORRECTED.name)
                put("note", note)
                put("photo_removed", 1)
            }, "path = ?", arrayOf(path))
            if (updated != 1) throw android.database.SQLException("Missing photo record")
            true
        }
    }

    private fun withPhotoRemoval(filesDir: File, path: String, write: (SQLiteDatabase) -> Boolean) {
        val root = filesDir.canonicalFile
        val image = File(root, path).canonicalFile
        val folders = setOf("manual_images", "scheduled_images", "test_images").map { File(root, it) }
        check(folders.any { it == image.parentFile } && image.extension == "jpg") { "잘못된 사진 경로입니다." }
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (!write(db)) return
            if (image.exists() && (!image.isFile || !image.delete()) && image.exists()) {
                throw java.io.IOException("사진 파일을 삭제하지 못했습니다.")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun review(path: String, value: String, status: ReviewStatus, note: String) {
        val updated = writableDatabase.update("photos", ContentValues().apply {
            put("value", value)
            put("status", status.name)
            put("note", note)
        }, "path = ?", arrayOf(path))
        if (updated != 1) throw android.database.SQLException("Missing photo record")
    }
}
