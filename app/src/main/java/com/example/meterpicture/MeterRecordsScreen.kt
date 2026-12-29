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

internal fun String?.captureDateTime(): ZonedDateTime? =
    this?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull() }

private fun MeterPhotoRecord.recordTime() =
    scheduledAt.takeUnless { type == SCHEDULED_RETRY_TYPE }.captureDateTime() ?: savedAt.captureDateTime()

private fun MeterPhotoRecord.typeLabel(): String = when (type) {
    "SCHEDULED" -> "자동 촬영"
    SCHEDULED_RETRY_TYPE -> "예외 재촬영"
    "MANUAL" -> "수동 촬영"
    "TEST" -> "테스트 촬영"
    else -> "촬영"
}

@Composable
internal fun MeterRecordsScreen(
    records: List<MeterPhotoRecord>,
    filesDir: File,
    error: String?,
    onSaveReading: (MeterPhotoRecord, String, String, (Boolean) -> Unit) -> Unit = { _, _, _, complete -> complete(true) }
) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = records.firstOrNull { it.path == opened }
    BackHandler(enabled = opened != null) { opened = null }
    ScreenColumn {
        ScreenTitle("기록 조회", MeterIcon.RECORD)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (selected != null) {
            var editValue by rememberSaveable(selected.path) { mutableStateOf(selected.value) }
            var editNote by rememberSaveable(selected.path) { mutableStateOf(selected.note) }
            var saving by remember { mutableStateOf(false) }
            val validReading = Regex("[0-9]+(?:[.,][0-9]+)*").matches(editValue.trim())

            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { opened = null }) { Text("목록으로") }
                AdminSection("촬영 상세 및 값 수정", MeterIcon.PHOTO) {
                    Text(selected.name, style = MaterialTheme.typography.titleMedium)
                    Text(selected.typeLabel() + " · " + selected.status.label)
                    Text(selected.recordTime()?.format(DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")) ?: selected.savedAt)
                    if (selected.type == SCHEDULED_RETRY_TYPE) {
                        selected.scheduledAt.captureDateTime()?.let { Text("원래 예약 · ${it.format(dateLabel)} ${it.format(timeLabel)}") }
                    }
                    if (!selected.photoRemoved) {
                        MeterPhoto(File(filesDir, selected.path), Modifier.fillMaxWidth().height(240.dp), "촬영 사진")
                    } else {
                        Text("사진은 삭제됐으며 검침값은 보관 중입니다.")
                    }
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        label = { Text("검침값 수정") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                    )
                    OutlinedTextField(
                        value = editNote,
                        onValueChange = { editNote = it },
                        label = { Text("검토 메모 / 수정 사유") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        enabled = validReading && !saving,
                        onClick = {
                            saving = true
                            onSaveReading(selected, editValue.trim(), editNote.trim()) { success ->
                                saving = false
                                if (success) {
                                    opened = null
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (saving) "저장 중..." else "수정된 검침값 저장")
                    }
                    if (selected.rawText.isNotBlank()) {
                        Text("OCR 원문: ${selected.rawText}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("전체", "자동", "수동", "테스트", "예외").forEachIndexed { index, label ->
                    FilterChip(selected = filter == index, onClick = { filter = index }, label = { Text(label) })
                }
            }
            val visible = remember(records, filter) {
                val types = listOf("", "SCHEDULED", "MANUAL", "TEST", SCHEDULED_RETRY_TYPE)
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
                        PhotoReviewRow(record, filesDir, actionLabel = "상세 ›", largePreview = true, onSelect = { opened = it.path })
                    }
                }
            }
        }
    }
}

private data class ReportPoint(val at: ZonedDateTime, val value: Double, val displayValue: String, val corrected: Boolean, val type: String, val record: MeterPhotoRecord)

internal fun reportReading(text: String): Double? = reportDecimal(text)?.toDouble()?.takeIf { it.isFinite() }

internal fun reportDecimal(text: String): java.math.BigDecimal? {
    val value = text.trim()
    if (!validReportNumber.matches(value)) return null
    val decimal = when {
        '.' in value && ',' in value && value.lastIndexOf(',') > value.lastIndexOf('.') ->
            value.replace(".", "").replace(',', '.')
        '.' in value -> value.replace(",", "")
        ',' in value && !commaGroupedInteger.matches(value) -> value.replace(',', '.')
        else -> value.replace(",", "")
    }
    return decimal.toBigDecimalOrNull()
}

private data class ShopMeter(val shop: String, val energy: String, val unit: String) {
    val shopKey get() = shop.lowercase(Locale.ROOT)
    val energyKey get() = energy.lowercase(Locale.ROOT)
}

@Composable
internal fun MeterReportScreen(records: List<MeterPhotoRecord>, profiles: MeterProfiles, error: String?) {
    val profileById = remember(profiles.entries) { profiles.entries.associateBy { it.id } }
    val taggedRecords = remember(records, profileById) {
        records.map { record ->
            val profile = profileById[record.meterId] ?: profiles.entries.singleOrNull {
                record.meterId == null && it.name.equals(record.name, ignoreCase = true)
            }
            val meter = ShopMeter(
                profile?.name ?: record.name,
                record.energy ?: profile?.energy.orEmpty(),
                canonicalMeterUnit(record.unit ?: profile?.unit.orEmpty())
            )
            val meterId = record.meterId ?: profile?.id ?: "legacy:${record.name}"
            Triple(meter, meterId, record)
        }
    }
    val catalog = remember(profiles.entries, taggedRecords) {
        (profiles.entries.map { ShopMeter(it.name, it.energy, it.unit) } + taggedRecords.map { it.first })
            .groupBy { it.shopKey }
    }

    var shopChoice by rememberSaveable { mutableStateOf<String?>(null) }
    var energyChoice by rememberSaveable { mutableStateOf<String?>(null) }
    var unitChoice by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenDate by rememberSaveable { mutableStateOf<String?>(null) }
    var period by rememberSaveable { mutableStateOf(ReportPeriod.DAY) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var dateOpen by rememberSaveable { mutableStateOf(false) }

    val shop = shopChoice?.takeIf { it in catalog }
        ?: profiles.selected?.name?.lowercase(Locale.ROOT)?.takeIf { it in catalog }
        ?: catalog.keys.firstOrNull()
    val shopMeters = catalog[shop].orEmpty()
    val energies = shopMeters.associate { it.energyKey to it.energy }
    val energy = energyChoice?.takeIf { it in energies }
        ?: profiles.selected?.energy?.lowercase(Locale.ROOT)?.takeIf { it in energies }
        ?: energies.keys.firstOrNull()
    val units = shopMeters.filter { it.energyKey == energy }.map { it.unit }.distinct()
    val unit = unitChoice?.takeIf { it in units }
        ?: profiles.selected?.unit?.takeIf { it in units }
        ?: units.firstOrNull()

    val selectedRecords = remember(taggedRecords, shop, energy, unit) {
        taggedRecords.filter { (meter, _, _) -> meter.shopKey == shop && meter.energyKey == energy && meter.unit == unit }
    }
    val photoDates = remember(selectedRecords) {
        selectedRecords.mapNotNull { (_, _, record) ->
            if (record.photoRemoved) null else record.recordTime()?.toLocalDate()
        }.toSet()
    }
    val readings = remember(selectedRecords, filter) {
        selectedRecords.mapNotNull { (_, meterId, record) ->
            val approvedRetry = record.type == SCHEDULED_RETRY_TYPE && record.status == ReviewStatus.CORRECTED
            val includesType = when (filter) {
                1 -> record.type == "SCHEDULED" || approvedRetry
                2 -> record.type == "MANUAL"
                else -> record.type == "SCHEDULED" || record.type == "MANUAL" || approvedRetry
            }
            if (!includesType || (record.status != ReviewStatus.OK && record.status != ReviewStatus.CORRECTED)) {
                return@mapNotNull null
            }
            val value = reportReading(record.value) ?: return@mapNotNull null
            val at = (if (approvedRetry) record.scheduledAt.captureDateTime() else record.recordTime())
                ?: return@mapNotNull null
            meterId to ReportPoint(at, value, record.value, record.status == ReviewStatus.CORRECTED, record.type, record)
        }.let { values ->
            val (scheduled, manual) = values.partition { it.second.type != "MANUAL" }
            (scheduled.sortedWith(compareBy<Pair<String, ReportPoint>> { it.second.type == SCHEDULED_RETRY_TYPE }
                .thenByDescending { it.second.corrected })
                .distinctBy { (id, point) -> id to point.at.toInstant() } + manual)
                .map { it.second }.sortedBy { it.at.toInstant() }
        }
    }
    val day = chosenDate?.let(LocalDate::parse) ?: readings.lastOrNull()?.at?.toLocalDate()
        ?: photoDates.maxOrNull() ?: LocalDate.now()
    val points = remember(readings, day, period) { readings.filter { period.includes(it.at.toLocalDate(), day) } }
    val dataDates = remember(readings) { readings.map { it.at.toLocalDate() }.toSet() }
    val total = remember(points, period) {
        if (period == ReportPeriod.DAY || points.isEmpty()) null else points.mapNotNull { reportDecimal(it.displayValue) }
            .fold(java.math.BigDecimal.ZERO, java.math.BigDecimal::add).stripTrailingZeros().toPlainString()
    }
    val export = if (points.isEmpty()) null else MeterReportExport(
        period, day, shopMeters.firstOrNull()?.shop.orEmpty(), energies[energy].orEmpty(),
        unit.orEmpty(), points.map { it.record }
    )
    val bars = remember(points, period) {
        if (period == ReportPeriod.DAY) {
            points.map { ReportBar(it.at.format(timeLabel), it.value, it.displayValue) }
        } else {
            points.groupBy {
                if (period == ReportPeriod.MONTH) "${it.at.dayOfMonth}일" else "${it.at.monthValue}월"
            }.map { (label, readings) ->
                val sum = readings.mapNotNull { reportDecimal(it.displayValue) }
                    .fold(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)
                ReportBar(label, sum.toDouble(), sum.stripTrailingZeros().toPlainString())
            }
        }
    }

    ScreenColumn {
        ScreenTitle("Energy Report", MeterIcon.CHART)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportOption("샵", shop, catalog.mapValues { it.value.first().shop }, Modifier.weight(1f)) {
                shopChoice = it
                energyChoice = null
                unitChoice = null
            }
            ReportOption("에너지", energy, energies.mapValues { it.value.ifBlank { "미설정" } }, Modifier.weight(1f)) {
                energyChoice = it
                unitChoice = null
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportOption("단위", unit, units.associateWith { it.ifBlank { "미설정" } }, Modifier.weight(1f)) {
                unitChoice = it
            }
            OutlinedButton(onClick = { dateOpen = true }, modifier = Modifier.weight(1f)) {
                Text(period.title(day) + " ▾", maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportPeriod.entries.forEach { choice ->
                FilterChip(selected = choice == period, onClick = { period = choice }, label = { Text(choice.label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("전체", "자동", "수동").forEachIndexed { index, label ->
                FilterChip(selected = filter == index, onClick = { filter = index }, label = { Text(label) })
            }
        }
        ReportExportActions(export)
        if (points.isEmpty()) {
            Text(if (shop == null) "관리자에서 샵을 등록하세요." else "선택한 기간에 저장된 검침값이 없습니다.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(), shape = meterCardShape,
                        colors = CardDefaults.cardColors(containerColor = meterNavy, contentColor = androidx.compose.ui.graphics.Color.White)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (period == ReportPeriod.DAY) "최근 검침값" else "${period.label} 검침값 합계",
                                style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(total ?: points.last().displayValue, Modifier.weight(1f),
                                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                                Text(unit.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                            }
                            Text("${period.title(day)} · ${points.size}건", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    AdminSection(when (period) {
                        ReportPeriod.DAY -> "시간별 검침값"
                        ReportPeriod.MONTH -> "일별 검침값 합계"
                        ReportPeriod.YEAR -> "월별 검침값 합계"
                    }, MeterIcon.CHART) { ReadingChart(bars) }
                }
                if (period == ReportPeriod.DAY) {
                    items(points) { point ->
                        MeterCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(point.at.format(timeLabel) + when (point.type) {
                            "SCHEDULED" -> " · 자동"
                            SCHEDULED_RETRY_TYPE -> " · 예외 승인"
                            else -> " · 수동"
                        })
                                Text("${point.displayValue} ${unit.orEmpty()}".trim(), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    items(bars) { bar ->
                        MeterCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(bar.label)
                                Text("${bar.displayValue} ${unit.orEmpty()}".trim(), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
    if (dateOpen) ReportPeriodPicker(period, day, photoDates, dataDates, onSelect = {
        chosenDate = it.toString()
        dateOpen = false
    }, onClose = { dateOpen = false })
}

@Composable
private fun ReportOption(label: String, selected: String?, options: Map<String, String>, modifier: Modifier, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, enabled = options.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(label + " · " + (options[selected] ?: "선택") + " ▾", maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (key, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { onSelect(key); open = false })
            }
        }
    }
}

private data class ReportBar(val label: String, val value: Double, val displayValue: String)

@Composable
private fun ReadingChart(points: List<ReportBar>) {
    if (points.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val ceiling = points.maxOf { it.value }.coerceAtLeast(1.0)
    Column(Modifier.semantics { contentDescription = "기간별 검침값 막대 그래프" }) {
        Canvas(Modifier.fillMaxWidth().height(116.dp).padding(vertical = 3.dp)) {
            val slot = size.width / points.size
            points.forEachIndexed { index, point ->
                val height = (size.height * (point.value / ceiling).toFloat()).coerceAtLeast(1f)
                val barWidth = slot * 0.76f
                drawRoundRect(
                    color = if (index == points.lastIndex) colors.primary else colors.primary.copy(alpha = 0.35f),
                    topLeft = Offset(index * slot + (slot - barWidth) / 2, size.height - height),
                    size = androidx.compose.ui.geometry.Size(barWidth, height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(points.first().label, style = MaterialTheme.typography.labelSmall)
            if (points.size > 1) Text(points.last().label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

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
        MeterHeaderIcon(icon)
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}
