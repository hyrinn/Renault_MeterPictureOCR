package com.example.meterpicture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val validReportNumber = Regex("[0-9]+(?:[.,][0-9]+)*")
private val commaGroupedInteger = Regex("[0-9]{1,3}(,[0-9]{3})+")

private val dateLabel = DateTimeFormatter.ofPattern("yyyy.MM.dd")
private val timeLabel = DateTimeFormatter.ofPattern("HH:mm")

private fun String?.captureDateTime(): ZonedDateTime? =
    this?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull() }

private fun MeterPhotoRecord.recordTime() = scheduledAt.captureDateTime() ?: savedAt.captureDateTime()

private fun MeterPhotoRecord.typeLabel(): String = when (type) {
    "SCHEDULED" -> "자동 촬영"
    "MANUAL" -> "수동 촬영"
    "TEST" -> "테스트 촬영"
    else -> "촬영"
}

@Composable
internal fun MeterRecordsScreen(records: List<MeterPhotoRecord>, filesDir: File, error: String?) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = records.firstOrNull { it.path == opened }
    BackHandler(enabled = opened != null) { opened = null }
    ScreenColumn {
        ScreenTitle("기록 조회", MeterIcon.RECORD)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (selected != null) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { opened = null }) { Text("목록으로") }
                AdminSection("촬영 상세", MeterIcon.PHOTO) {
                    Text(selected.name, style = MaterialTheme.typography.titleMedium)
                    Text(selected.typeLabel() + " · " + selected.status.label)
                    Text(selected.recordTime()?.format(DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")) ?: selected.savedAt)
                    Text(selected.value.ifBlank { "값 없음" }, style = MaterialTheme.typography.headlineLarge)
                    if (!selected.photoRemoved) {
                        MeterPhoto(File(filesDir, selected.path), Modifier.fillMaxWidth().height(240.dp), "촬영 사진")
                    }
                    if (selected.note.isNotBlank()) Text(selected.note)
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("전체", "자동", "수동", "테스트").forEachIndexed { index, label ->
                    FilterChip(selected = filter == index, onClick = { filter = index }, label = { Text(label) })
                }
            }
            val visible = remember(records, filter) {
                val types = listOf("", "SCHEDULED", "MANUAL", "TEST")
                records.filter { filter == 0 || it.type == types[filter] }
                    .groupBy { it.recordTime()?.toLocalDate() }
            }
            if (visible.isEmpty()) Text("촬영 기록이 없습니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 10.dp)) {
                visible.forEach { (date, dayRecords) ->
                    item(key = "date:$date") {
                        Text(date?.format(dateLabel) ?: "날짜 미상", style = MaterialTheme.typography.titleSmall)
                    }
                    items(dayRecords, key = { it.path }) { record ->
                        PhotoReviewRow(record, filesDir, actionLabel = "상세 ›", onSelect = { opened = it.path })
                    }
                }
            }
        }
    }
}

private data class ReportPoint(val at: ZonedDateTime, val value: Double, val displayValue: String, val corrected: Boolean)

internal fun reportReading(text: String): Double? {
    val value = text.trim()
    if (!validReportNumber.matches(value)) return null
    val decimal = when {
        '.' in value && ',' in value && value.lastIndexOf(',') > value.lastIndexOf('.') ->
            value.replace(".", "").replace(',', '.')
        '.' in value -> value.replace(",", "")
        ',' in value && !commaGroupedInteger.matches(value) -> value.replace(',', '.')
        else -> value.replace(",", "")
    }
    return decimal.toDoubleOrNull()?.takeIf { it.isFinite() }
}

@Composable
internal fun MeterReportScreen(records: List<MeterPhotoRecord>, selectedMeter: MeterProfile?, error: String?) {
    val byMeter = remember(records) {
        val knownIds = records.filter { it.meterId != null }.groupBy { it.name }.mapValues { (_, entries) ->
            entries.mapNotNull { it.meterId }.distinct().singleOrNull()
        }
        records.asSequence()
            .filter { it.type == "SCHEDULED" && it.status in setOf(ReviewStatus.OK, ReviewStatus.CORRECTED) }
            .mapNotNull { record ->
                val reading = reportReading(record.value) ?: return@mapNotNull null
                val at = record.recordTime() ?: return@mapNotNull null
                val meterKey = (record.meterId ?: knownIds[record.name])?.let { "id:$it" } ?: "name:${record.name}"
                Triple(meterKey, record.name, ReportPoint(at, reading, record.value, record.status == ReviewStatus.CORRECTED))
            }
            .groupBy { it.first }
    }
    var meterKey by rememberSaveable { mutableStateOf<String?>(null) }
    var dayText by rememberSaveable { mutableStateOf<String?>(null) }
    var meterMenu by remember { mutableStateOf(false) }
    var dateMenu by remember { mutableStateOf(false) }
    val meter = meterKey?.takeIf { it in byMeter }
        ?: selectedMeter?.let { selected ->
            "id:${selected.id}".takeIf { it in byMeter } ?: "name:${selected.name}".takeIf { it in byMeter }
        }
        ?: byMeter.keys.firstOrNull()
    val days = remember(byMeter, meter) {
        byMeter[meter].orEmpty().map { it.third }.groupBy { it.at.toLocalDate() }.toSortedMap(reverseOrder())
    }
    val parsedDay = dayText?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val day = parsedDay?.takeIf { it in days } ?: days.firstKeyOrNull()
    val points = remember(days, day) {
        days[day].orEmpty().sortedByDescending { it.corrected }
            .distinctBy { it.at.toInstant() }
            .sortedBy { it.at.toInstant() }
    }
    ScreenColumn {
        ScreenTitle("리포트", MeterIcon.CHART)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (meter == null) {
            Text("그래프로 표시할 자동 촬영 검침값이 없습니다.")
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { meterMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(byMeter[meter].orEmpty().first().second + " ▾", maxLines = 1)
                    }
                    DropdownMenu(expanded = meterMenu, onDismissRequest = { meterMenu = false }) {
                        byMeter.forEach { (key, readings) ->
                            DropdownMenuItem(text = { Text(readings.first().second) }, onClick = {
                                meterKey = key
                                dayText = null
                                meterMenu = false
                            })
                        }
                    }
                }
                Box {
                    OutlinedButton(onClick = { dateMenu = true }) { Text(day?.format(dateLabel).orEmpty() + " ▾") }
                    DropdownMenu(expanded = dateMenu, onDismissRequest = { dateMenu = false }) {
                        days.keys.forEach { choice ->
                            DropdownMenuItem(text = { Text(choice.format(dateLabel)) }, onClick = {
                                dayText = choice.toString()
                                dateMenu = false
                            })
                        }
                    }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                item {
                    AdminSection("시간별 검침값", MeterIcon.CHART) {
                        ReadingChart(points)
                        Text("${points.size}건 · 최근 ${points.lastOrNull()?.displayValue.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(points) { point ->
                    MeterCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(point.at.format(timeLabel))
                            Text(point.displayValue, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingChart(points: List<ReportPoint>) {
    if (points.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val min = points.minOf { it.value }
    val max = points.maxOf { it.value }
    val firstTime = points.first().at.toEpochSecond()
    val duration = points.last().at.toEpochSecond() - firstTime
    Column(Modifier.semantics { contentDescription = "시간별 검침값 그래프. 검침 ${points.size}건" }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("최소 ${String.format(Locale.ROOT, "%.2f", min)}", style = MaterialTheme.typography.labelMedium)
            Text("최대 ${String.format(Locale.ROOT, "%.2f", max)}", style = MaterialTheme.typography.labelMedium)
        }
        Canvas(Modifier.fillMaxWidth().height(138.dp).padding(horizontal = 5.dp, vertical = 8.dp)) {
            repeat(4) { index ->
                val y = index * size.height / 3f
                drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            var previous: Offset? = null
            points.forEach { reading ->
                val x = if (duration == 0L) size.width / 2 else size.width * (reading.at.toEpochSecond() - firstTime) / duration
                val y = if (max == min) size.height / 2 else size.height * (1.0 - (reading.value - min) / (max - min)).toFloat()
                val point = Offset(x, y)
                previous?.let { drawLine(colors.primary, it, point, strokeWidth = 2.dp.toPx()) }
                drawCircle(colors.primary, radius = 3.dp.toPx(), center = point)
                previous = point
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(points.first().at.format(timeLabel), style = MaterialTheme.typography.labelMedium)
            if (duration != 0L) Text(points.last().at.format(timeLabel), style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun <K, V> java.util.SortedMap<K, V>.firstKeyOrNull(): K? = if (isEmpty()) null else firstKey()

@Composable
internal fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
internal fun ScreenTitle(title: String, icon: MeterIcon) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        MeterIconBubble(icon, strong = true)
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}
