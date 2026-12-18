package com.example.meterpicture

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

internal data class MeterReportExport(
    val period: ReportPeriod,
    val date: java.time.LocalDate,
    val shop: String,
    val energy: String,
    val unit: String,
    val records: List<MeterPhotoRecord>
)

private data class ReportCell(val label: String, val value: java.math.BigDecimal?)

private val reportTime = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
private val reportTimeWithSeconds = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")

private fun MeterReportExport.cells(): List<ReportCell> {
    val readings = records.mapNotNull { record ->
        val at = record.scheduledAt.captureDateTime() ?: record.savedAt.captureDateTime() ?: return@mapNotNull null
        val number = reportDecimal(record.value) ?: return@mapNotNull null
        at to number
    }
    return when (period) {
        ReportPeriod.DAY -> {
            val cells = readings.groupBy { it.first.hour }
            (0..23).flatMap { hour ->
                val values = cells[hour].orEmpty().sortedBy { it.first.toInstant() }
                values.map { (time, number) ->
                    ReportCell(time.format(if (time.second == 0) reportTime else reportTimeWithSeconds), number)
                }.ifEmpty { listOf(ReportCell(java.time.LocalTime.of(hour, 0).format(reportTime), null)) }
            }
        }
        ReportPeriod.MONTH -> {
            val days = readings.groupBy { it.first.dayOfMonth }
            (1..date.lengthOfMonth()).map { day ->
                val entries = days[day].orEmpty()
                ReportCell(day.toString(), entries.sumReadingValues())
            }
        }
        ReportPeriod.YEAR -> {
            val months = readings.groupBy { it.first.monthValue }
            (1..12).map { month ->
                val entries = months[month].orEmpty()
                ReportCell(month.toString(), entries.sumReadingValues())
            }
        }
    }
}

private fun List<Pair<java.time.ZonedDateTime, java.math.BigDecimal>>.sumReadingValues() =
    takeIf { it.isNotEmpty() }?.fold(java.math.BigDecimal.ZERO) { sum, entry -> sum + entry.second }

private fun MeterReportExport.tag(): String {
    fun token(value: String) = value.trim().uppercase(java.util.Locale.ROOT)
        .replace(Regex("[^A-Z0-9가-힣]+"), "_").trim('_')
    val measure = when (unit.lowercase(java.util.Locale.ROOT)) {
        "a" -> "IR"
        "kv" -> "VRS"
        "kw" -> "P"
        "nm3/h", "nm³/h" -> "INS"
        "nm3", "nm³" -> "INT"
        else -> token(unit).ifBlank { "READING" }
    }
    return "${token(energy).ifBlank { "METER" }}.${token(shop).ifBlank { "SHOP" }}.$measure.VALUE"
}

private fun java.math.BigDecimal?.formatted(): String = this?.stripTrailingZeros()?.toPlainString().orEmpty()

@Composable
internal fun ReportExportActions(report: MeterReportExport?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<MeterReportExport?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    fun save(format: ExportFormat, uri: android.net.Uri?) {
        val snapshot = pending
        pending = null
        if (uri == null) return
        if (snapshot == null) {
            message = "리포트 내보내기를 다시 선택하세요."
            return
        }
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("파일을 열 수 없습니다.")
                    output.use {
                        when (format) {
                            ExportFormat.CSV -> writeMeterCsv(it, snapshot)
                            ExportFormat.PDF -> writeMeterPdf(it, snapshot, androidx.core.content.res.ResourcesCompat.getFont(context, R.font.gmarket_sans_medium)
                                ?: Typeface.DEFAULT)
                        }
                    }
                }
                message = "${format.name} 파일을 저장했습니다."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "${format.name} 파일 저장에 실패했습니다."
            } finally {
                busy = false
            }
        }
    }

    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { save(ExportFormat.CSV, it) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { save(ExportFormat.PDF, it) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExportFormat.entries.forEach { format ->
                OutlinedButton(
                    enabled = report != null && !busy && pending == null,
                    onClick = {
                        val snapshot = report ?: return@OutlinedButton
                        pending = snapshot
                        message = null
                        val period = snapshot.period.title(snapshot.date).replace(Regex("[^0-9가-힣.-]"), "_")
                        when (format) {
                            ExportFormat.CSV -> csv.launch("MeterOCR_$period.csv")
                            ExportFormat.PDF -> pdf.launch("MeterOCR_$period.pdf")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("${format.name} 저장") }
            }
        }
        message?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall) }
    }
}

internal fun writeMeterCsv(output: OutputStream, report: MeterReportExport) {
    val writer = output.bufferedWriter(Charsets.UTF_8)
    writer.append('\uFEFF')
    fun line(values: List<String>) {
        writer.append(values.joinToString(",", transform = ::escapeReportCsvCell)).append("\r\n")
    }
    line(listOf(if (report.period == ReportPeriod.DAY) "TIME" else "NO", report.tag()))
    report.cells().forEach { line(listOf(it.label, it.value.formatted())) }
    writer.flush()
}

internal fun escapeReportCsvCell(value: String): String {
    val first = value.trimStart().firstOrNull()
    val safe = if (first != null && first in "=+-@") "'$value" else value
    return "\"${safe.replace("\"", "\"\"")}\""
}

private fun writeMeterPdf(output: OutputStream, report: MeterReportExport, font: Typeface) {
    val cells = report.cells()
    val values = cells.mapNotNull { it.value }
    val footer = if (values.isEmpty()) emptyList() else {
        val sum = values.fold(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)
        listOf(ReportCell("SUM", sum), ReportCell("MAX", values.maxOrNull()),
            ReportCell("MIN", values.minOrNull()),
            ReportCell("AVG", sum.divide(java.math.BigDecimal(values.size), 1, java.math.RoundingMode.HALF_UP)))
    }
    val reportLabel = when (report.period) {
        ReportPeriod.DAY -> "DAY"
        ReportPeriod.MONTH -> "MONTHLY"
        ReportPeriod.YEAR -> "YEARLY"
    }
    val energy = report.energy.uppercase(java.util.Locale.ROOT)
    val unit = report.unit.ifBlank { "검침값" }
    val declaredUnits = when {
        report.period != ReportPeriod.DAY -> listOf(unit)
        energy == "ELEC" -> listOf("A", "KV", "Kw", "PF", "kWh")
        energy == "AIR" || energy == "GAZ" || energy == "LNG" -> listOf("Nm³/h", "Nm³")
        else -> listOf(unit)
    }
    fun unitKey(value: String) = value.replace('³', '3').lowercase(java.util.Locale.ROOT)
    val matched = declaredUnits.indexOfFirst { unitKey(it) == unitKey(unit) }
    val columns = if (matched >= 0) declaredUnits else declaredUnits + unit
    val measuredColumn = if (matched >= 0) matched else columns.lastIndex
    val pages = (cells + footer).chunked(35)
    val document = PdfDocument()
    try {
        pages.forEachIndexed { pageIndex, rows ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(842, 595, pageIndex + 1).create())
            try {
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font }
                val left = 46f
                val right = 796f
                val labelWidth = 83f
                val start = left + labelWidth
                val width = (right - start) / columns.size
                fun text(value: String, x: Float, baseline: Float, size: Float, alignment: Paint.Align = Paint.Align.CENTER, limit: Float = 680f) {
                    paint.color = Color.BLACK
                    paint.textAlign = alignment
                    paint.textSize = size
                    val measured = paint.measureText(value)
                    if (measured > limit) paint.textSize *= limit / measured
                    canvas.drawText(value, x, baseline, paint)
                }
                fun cell(x1: Float, top: Float, x2: Float, bottom: Float, background: Int, value: String) {
                    paint.style = Paint.Style.FILL
                    paint.color = background
                    canvas.drawRect(x1, top, x2, bottom, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 0.45f
                    paint.color = Color.BLACK
                    canvas.drawRect(x1, top, x2, bottom, paint)
                    paint.style = Paint.Style.FILL
                    text(value, (x1 + x2) / 2, (top + bottom) / 2 + 3f, 8.7f, limit = x2 - x1 - 8f)
                }
                text("EMS Reports 【 $reportLabel 】", 421f, 42f, 20f)
                text("- ${energy.ifBlank { "METER" }} -", 421f, 62f, 13f)
                text("DATE : ${report.period.title(report.date)}", left, 84f, 10f, Paint.Align.LEFT)
                val gray = Color.rgb(209, 209, 209)
                cell(left, 98f, start, 130f, gray, if (report.period == ReportPeriod.DAY) "TIME" else "NO")
                cell(start, 98f, right, 114f, Color.WHITE, report.shop)
                columns.forEachIndexed { column, heading ->
                    cell(start + column * width, 114f, start + (column + 1) * width, 130f, gray, heading)
                }
                rows.forEachIndexed { index, row ->
                    val top = 130f + index * 12f
                    val fill = when (row.label) {
                        "SUM" -> Color.rgb(216, 253, 215)
                        "MAX" -> Color.rgb(255, 232, 205)
                        "MIN" -> Color.rgb(209, 248, 250)
                        "AVG" -> Color.rgb(227, 216, 251)
                        else -> Color.WHITE
                    }
                    cell(left, top, start, top + 12f, fill, row.label)
                    columns.indices.forEach { column ->
                        val number = if (column == measuredColumn) row.value.formatted() else ""
                        cell(start + column * width, top, start + (column + 1) * width, top + 12f, fill, number)
                    }
                }
                text("${pageIndex + 1} / ${pages.size}", 421f, 575f, 9f)
            } finally {
                document.finishPage(page)
            }
        }
        document.writeTo(output)
    } finally {
        document.close()
    }
}
