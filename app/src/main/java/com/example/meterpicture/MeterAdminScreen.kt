package com.example.meterpicture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

@Composable
internal fun MeterAdminScreen(
    settings: MeterSettings,
    profiles: MeterProfiles,
    records: List<MeterPhotoRecord>,
    filesDir: File,
    error: String?,
    onSave: (MeterSettings) -> Unit,
    onAddMeter: (String, String, String, String, String?) -> Unit,
    onUpdateMeter: (MeterProfile) -> Unit,
    onSelectMeter: (String) -> Unit,
    onRemoveMeter: (String) -> Unit,
    onDeletePhoto: (MeterPhotoRecord, () -> Unit) -> Unit,
    onSaveReading: (MeterPhotoRecord, String, String, (Boolean) -> Unit) -> Unit,
    onReview: (MeterPhotoRecord, String, ReviewStatus, String, (Boolean) -> Unit) -> Unit
) {
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var editingPath by rememberSaveable { mutableStateOf<String?>(null) }
    var savedPath by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = records.firstOrNull { it.path == editingPath }
    val pages = rememberSaveableStateHolder()
    if (savedPath != null) {
        val dismissSaved = {
            if (editingPath == savedPath) editingPath = null
            savedPath = null
        }
        MeterAdminNotice("저장 완료", "검침값을 DB에 저장했습니다.", dismissSaved)
    }
    val baseColors = MaterialTheme.colorScheme
    BackHandler(enabled = editingPath != null) { editingPath = null }
    MaterialTheme(colorScheme = baseColors.copy(
        primary = androidx.compose.ui.graphics.Color(0xFF205AD4),
        primaryContainer = androidx.compose.ui.graphics.Color(0xFFE5EEFF),
        onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF193D8A)
    )) {
        if (accountOpen) {
            MeterAdminAccountScreen { accountOpen = false }
            return@MaterialTheme
        }
        notice?.let { MeterAdminNotice("완료", it) { notice = null } }
        ScreenColumn {
            Row(
                modifier = Modifier.clickable(role = Role.Button, onClickLabel = "관리자 계정 열기") {
                    accountOpen = true
                }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScreenTitle("관리자", MeterIcon.ADMIN)
                Text("계정", color = MaterialTheme.colorScheme.primary)
            }
            PrimaryTabRow(selectedTabIndex = page, containerColor = MaterialTheme.colorScheme.background) {
                listOf("날짜·시간", "미터기", "사진 기록").forEachIndexed { index, title ->
                    Tab(selected = page == index, onClick = { page = index; editingPath = null }, text = { Text(title) })
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            pages.SaveableStateProvider(page) {
                when (page) {
                    0 -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        AdminSection("자동 촬영 일정", MeterIcon.CLOCK) {
                            MeterSettingsForm(settings) { updated ->
                                onSave(updated)
                                notice = "자동 촬영 일정을 저장했습니다."
                            }
                        }
                    }
                    1 -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        AdminSection("미터기 관리", MeterIcon.RECORD) {
                            MeterProfilesForm(
                                profiles,
                                onAdd = { name, location, energy, unit, factor ->
                                    onAddMeter(name, location, energy, unit, factor)
                                    notice = "미터기를 추가했습니다."
                                },
                                onUpdate = {
                                    onUpdateMeter(it)
                                    notice = "미터기 설정을 저장했습니다."
                                },
                                onSelect = {
                                    if (it != profiles.selectedId) {
                                        onSelectMeter(it)
                                        notice = "촬영 대상을 변경했습니다."
                                    }
                                },
                                onRemove = {
                                    onRemoveMeter(it)
                                    notice = "미터기를 제거했습니다."
                                }
                            )
                        }
                    }
                    else -> when {
                        editing != null -> key(editing.path, editing.status, editing.value, editing.note) {
                            PhotoReviewForm(
                                editing, filesDir,
                                onBack = { editingPath = null },
                                onDelete = {
                                    onDeletePhoto(editing) {
                                        if (editingPath == editing.path) editingPath = null
                                        notice = "검침 기록을 삭제했습니다."
                                    }
                                },
                                onSaveReading = { value, note, complete ->
                                    onSaveReading(editing, value, note) { success ->
                                        complete(success)
                                        if (success && editingPath == editing.path) savedPath = editing.path
                                    }
                                }
                            ) { value, status, note ->
                                onReview(editing, value, status, note) { success ->
                                    if (success) notice = "사진 검토 상태를 저장했습니다."
                                }
                            }
                        }
                        else -> PhotoReviewList(records, filesDir) { editingPath = it.path }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminSection(title: String, icon: MeterIcon, content: @Composable ColumnScope.() -> Unit) {
    MeterCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                MeterIconBubble(icon)
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
private fun MeterProfilesForm(
    profiles: MeterProfiles,
    onAdd: (String, String, String, String, String?) -> Unit,
    onUpdate: (MeterProfile) -> Unit,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val name = rememberTextFieldState("")
    val location = rememberTextFieldState("")
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val enteredName = normalizeKoreanText(name.text.toString()).trim()
    var adding by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var energy by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("kWh") }
    var factor by rememberSaveable { mutableStateOf("") }
    val editing = profiles.entries.firstOrNull { it.id == editId }
    OutlinedButton(onClick = { energy = ""; unit = "kWh"; factor = ""; adding = true }) { Text("+ 미터기 추가") }
    if (profiles.entries.isEmpty()) Text("등록된 미터기가 없습니다.")
    profiles.entries.forEach { profile ->
        key(profile.id) {
            MeterCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = profile.id == profiles.selectedId, onClick = { onSelect(profile.id) })
                        Column(Modifier.weight(1f)) {
                            Text(profile.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(profile.location.ifBlank { "설치 위치 미설정" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (profile.id == profiles.selectedId) MeterPill("촬영 대상", live = true)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { energy = profile.energy; unit = profile.unit; factor = profile.conversionFactor.orEmpty(); editId = profile.id }) {
                            Text("에너지·단위 변경")
                        }
                        TextButton(onClick = { removeId = profile.id }) {
                            Text("제거", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    if (adding || editing != null) {
        val targetName = if (adding) enteredName else editing?.name.orEmpty()
        val selectedUnit = canonicalMeterUnit(unit)
        val baseUnit = meterBaseUnit(energy)
        val standardFactor = standardMeterFactor(energy, selectedUnit)
        val customFactor = factor.trim().toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it.scale() in -12..18 && it.precision() <= 24 }
        val duplicate = profiles.entries.any {
            (adding || it.id != editing?.id) && it.name.equals(targetName, ignoreCase = true) &&
                it.energy.equals(energy.trim(), ignoreCase = true) && it.unit == selectedUnit
        }
        AlertDialog(
            onDismissRequest = { adding = false; editId = null },
            title = { Text(if (adding) "샵 미터기 추가" else "에너지·단위 변경") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (adding) {
                        AdminTextField(name, "샵 이름 (필수)")
                        AdminTextField(location, "설치 위치 (선택)")
                    }
                    MeterOptionField("에너지 종류", energy, defaultEnergies + profiles.entries.map { it.energy }) { selectedEnergy ->
                        if (canonicalMeterUnit(unit) == meterBaseUnit(energy)) unit = meterBaseUnit(selectedEnergy)
                        energy = selectedEnergy
                    }
                    MeterOptionField("단위", unit, defaultUnits + profiles.entries.map { it.unit }) { unit = it }
                    if (selectedUnit.isNotBlank()) {
                        if (standardFactor == null) {
                            OutlinedTextField(
                                value = factor, onValueChange = { factor = it.take(32) },
                                label = { Text("환산계수 (필수)") },
                                supportingText = { Text("1 ${baseUnit}에 해당하는 $selectedUnit 값을 입력하세요.") },
                                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text("1 $baseUnit = ${standardFactor.toPlainString()} $selectedUnit", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (duplicate) Text("같은 샵에 동일한 에너지와 단위가 등록돼 있습니다.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(enabled = targetName.isNotBlank() && energy.isNotBlank() && selectedUnit.isNotBlank() && (standardFactor != null || customFactor != null) && !duplicate, onClick = {
                    val savedFactor = customFactor?.toPlainString().takeIf { standardFactor == null }
                    if (adding) {
                        onAdd(enteredName, normalizeKoreanText(location.text.toString()), energy.trim(), selectedUnit, savedFactor)
                        name.clearText()
                        location.clearText()
                    } else if (editing != null) {
                        onUpdate(editing.copy(energy = energy.trim(), unit = selectedUnit, conversionFactor = savedFactor))
                    }
                    adding = false
                    editId = null
                }) { Text(if (adding) "추가" else "저장") }
            },
            dismissButton = { TextButton(onClick = { adding = false; editId = null }) { Text("취소") } }
        )
    }
    val removing = profiles.entries.firstOrNull { it.id == removeId }
    if (removing != null) {
        AlertDialog(
            onDismissRequest = { removeId = null },
            title = { Text("${removing.name} 제거") },
            text = { Text("미터기 목록에서 제거합니다. 기존 사진과 검침 기록은 보관됩니다.") },
            confirmButton = {
                TextButton(onClick = { removeId = null; onRemove(removing.id) }) { Text("제거") }
            },
            dismissButton = { TextButton(onClick = { removeId = null }) { Text("취소") } }
        )
    }
}

@Composable
private fun MeterOptionField(label: String, value: String, options: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = value, onValueChange = onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(label) }, placeholder = { Text("선택 또는 직접 입력") },
            trailingIcon = { TextButton(onClick = { open = true }) { Text("선택 ▾") } }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.filter { it.isNotBlank() }.distinct().forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { onChange(option); open = false })
            }
        }
    }
}

@Composable
private fun MeterSettingsForm(settings: MeterSettings, onSave: (MeterSettings) -> Unit) {
    val initial = settings.captureWindow ?: CaptureWindow.AllDay
    var startMinute by rememberSaveable { mutableIntStateOf(initial.start.toSecondOfDay() / 60) }
    var endMinute by rememberSaveable { mutableIntStateOf(initial.end.toSecondOfDay() / 60) }
    var hours by rememberSaveable { mutableIntStateOf(initial.intervalMinutes / 60) }
    var minutes by rememberSaveable { mutableIntStateOf(initial.intervalMinutes % 60) }
    var edited by rememberSaveable { mutableStateOf(false) }
    val interval = hours * 60 + minutes
    val window = if (startMinute <= endMinute && interval in 1..1440) {
        CaptureWindow(
            LocalTime.of(startMinute / 60, startMinute % 60),
            LocalTime.of(endMinute / 60, endMinute % 60),
            interval
        )
    } else null
    val usingLegacy = settings.captureWindow == null && settings.times.isNotEmpty() && !edited
    var from by rememberSaveable { mutableStateOf(settings.from?.toEpochDay()) }
    var through by rememberSaveable { mutableStateOf(settings.through?.toEpochDay()) }
    var validationMessage by rememberSaveable { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleClock("시작 시각", startMinute, Modifier.weight(1f)) { startMinute = it; edited = true }
            ScheduleClock("종료 시각", endMinute, Modifier.weight(1f)) { endMinute = it; edited = true }
        }
        Text("촬영 간격", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IntervalOption("시간", hours, 0..24, Modifier.weight(1f)) { hours = it; edited = true }
            IntervalOption("분", minutes, 0..59, Modifier.weight(1f)) { minutes = it; edited = true }
        }
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                when {
                    usingLegacy -> "기존 개별 시각 사용 중 · 시각이나 간격을 바꾸면 새 일정 적용"
                    interval !in 1..1440 -> "촬영 간격은 1분에서 24시간 사이로 설정하세요."
                    window == null -> "종료 시각은 시작 시각 이후여야 합니다."
                    else -> "${window.start}–${window.end} · 하루 ${window.slots.size}회 촬영"
                },
                Modifier.fillMaxWidth().padding(10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        HorizontalDivider()
        Text("적용 날짜", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleDate("시작일", from, Modifier.weight(1f)) { from = it }
            ScheduleDate("종료일", through, Modifier.weight(1f)) { through = it }
        }
        Text("제한 없음으로 두면 해당 날짜에 제한을 두지 않습니다.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = {
            val start = from?.let(LocalDate::ofEpochDay)
            val end = through?.let(LocalDate::ofEpochDay)
            validationMessage = when {
                !usingLegacy && interval !in 1..1440 -> "촬영 간격은 1분에서 24시간 사이로 설정하세요."
                !usingLegacy && window == null -> "종료 시각은 시작 시각 이후여야 합니다."
                start != null && end != null && start > end -> "종료일은 시작일과 같거나 이후여야 합니다."
                else -> null
            }
            if (validationMessage == null) {
                onSave(settings.copy(
                    times = if (usingLegacy) settings.times else emptyList(),
                    from = start,
                    through = end,
                    captureWindow = window.takeUnless { usingLegacy }
                ))
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("설정 저장") }
    }
    validationMessage?.let { MeterAdminNotice("설정 확인", it) { validationMessage = null } }
}

@Composable
internal fun MeterAdminNotice(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { Button(onClick = onDismiss) { Text("확인") } }
    )
}

@Composable
private fun IntervalOption(label: String, value: Int, options: IntRange, modifier: Modifier, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$value$label ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text("$option$label") }, onClick = {
                    onChange(option)
                    open = false
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDate(label: String, epochDay: Long?, modifier: Modifier, onChange: (Long?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(epochDay?.let(LocalDate::ofEpochDay)?.toString() ?: "날짜 선택")
        }
        if (epochDay != null) {
            TextButton(onClick = { onChange(null) }) { Text("제한 없음") }
        }
    }
    if (open) {
        // Material dates are UTC days, independent of the phone's time zone.
        val millisPerDay = 86_400_000L
        val picker = rememberDatePickerState(initialSelectedDateMillis = epochDay?.times(millisPerDay))
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    onChange(picker.selectedDateMillis?.div(millisPerDay))
                    open = false
                }) { Text("선택") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("취소") } }
        ) {
            DatePicker(state = picker, title = { Text(label, Modifier.padding(start = 24.dp, top = 16.dp)) },
                showModeToggle = false, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleClock(label: String, minuteOfDay: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            MeterGlyph(MeterIcon.CLOCK, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60).toString())
        }
    }
    if (open) {
        val picker = rememberTimePickerState(minuteOfDay / 60, minuteOfDay % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(picker) } },
            confirmButton = {
                TextButton(onClick = { onChange(picker.hour * 60 + picker.minute); open = false }) { Text("선택") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("취소") } }
        )
    }
}

@Composable
private fun PhotoReviewList(records: List<MeterPhotoRecord>, filesDir: File, onSelect: (MeterPhotoRecord) -> Unit) {
    val visible = records.filter { record ->
        !record.photoRemoved && (record.status == ReviewStatus.NEEDS_REVIEW || record.status == ReviewStatus.OK ||
            record.type == SCHEDULED_RETRY_TYPE && record.status == ReviewStatus.CORRECTED)
    }
    if (visible.isEmpty()) Text("검토 대기 중인 사진이 없습니다.",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
        items(visible, key = { it.path }) { record -> PhotoReviewRow(record, filesDir, onSelect = onSelect) }
    }
}

@Composable
internal fun PhotoReviewRow(
    record: MeterPhotoRecord,
    filesDir: File,
    actionLabel: String = "검토 ›",
    largePreview: Boolean = false,
    onSelect: (MeterPhotoRecord) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    OutlinedCard(
        onClick = { onSelect(record) }, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = colors.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!record.photoRemoved) {
                MeterPhoto(File(filesDir, record.path), Modifier.width(if (largePreview) 112.dp else 84.dp).height(if (largePreview) 96.dp else 76.dp),
                    "촬영 사진 미리보기", thumbnail = true)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MeterPill(record.status.label, record.status == ReviewStatus.OK || record.status == ReviewStatus.CORRECTED)
                Text(
                    record.value.ifBlank { "값 없음" },
                    style = typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.primary
                )
                Text(captureDateLabel(record.savedAt), style = typography.bodySmall, color = colors.onSurfaceVariant)
                Text(record.name, style = typography.labelMedium)
                if (record.type == SCHEDULED_RETRY_TYPE) Text("예외 재촬영", style = typography.labelSmall)
                if (record.photoRemoved && largePreview) Text("사진 삭제됨", style = typography.labelSmall)
            }
            Text(actionLabel, color = colors.primary, style = typography.labelLarge)
        }
    }
}

private fun captureDateLabel(value: String): String =
    runCatching {
        java.time.OffsetDateTime.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm"))
    }.getOrDefault(value)

@Composable
private fun PhotoReviewForm(
    record: MeterPhotoRecord,
    filesDir: File,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onSaveReading: (String, String, (Boolean) -> Unit) -> Unit,
    onReview: (String, ReviewStatus, String) -> Unit
) {
    var value by rememberSaveable { mutableStateOf(record.value) }
    val note = rememberTextFieldState(record.note)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmRetry by rememberSaveable { mutableStateOf(false) }
    val retry = record.type == SCHEDULED_RETRY_TYPE
    var saving by remember { mutableStateOf(false) }
    val validReading = Regex("[0-9]+(?:[.,][0-9]+)*").matches(value.trim())
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(onClick = onBack) { Text("사진 목록") }
        MeterCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MeterIconBubble(MeterIcon.PHOTO)
                    Text(record.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    MeterPill(record.status.label, record.status == ReviewStatus.OK || record.status == ReviewStatus.CORRECTED)
                }
                Text(if (retry) "실제 촬영 · ${captureDateLabel(record.savedAt)}" else captureDateLabel(record.savedAt),
                    style = MaterialTheme.typography.bodySmall)
                if (retry) record.scheduledAt?.let { Text("원래 예약 · ${captureDateLabel(it)}") }
                if (record.photoRemoved) {
                    Text("검침값만 DB에 보관 중입니다.", style = MaterialTheme.typography.bodySmall)
                } else {
                    MeterPhoto(File(filesDir, record.path), Modifier.fillMaxWidth().height(240.dp), "검토 중인 미터기 사진")
                }
            }
        }
        if (record.rawText.isNotBlank()) Text("OCR 원문 · ${record.rawText}")
        AdminField(value, { value = it }, "검침값")
        AdminTextField(note, "검토 메모")
        if (!record.photoRemoved) {
            Text("사진과 OCR 원문도 함께 보관합니다.", style = MaterialTheme.typography.bodySmall)
        }
        Button(
            enabled = validReading && !saving,
            onClick = {
                if (retry) {
                    confirmRetry = true
                } else {
                    saving = true
                    onSaveReading(value.trim(), normalizeKoreanText(note.text.toString()).trim()) { saving = false }
                }
            }
        ) {
            Text(when {
                saving -> "저장 중…"
                retry -> "예약 시각 검침값으로 승인"
                else -> "검침값 DB에 저장"
            })
        }
        TextButton(enabled = !saving, onClick = { confirmDelete = true }) {
            Text(if (record.photoRemoved) "검침 기록 삭제" else "사진과 기록 삭제", color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(enabled = !saving, onClick = {
            onReview(record.value, ReviewStatus.EXCLUDED, normalizeKoreanText(note.text.toString()).trim().ifBlank { "관리자가 사용할 수 없는 사진으로 표시" })
        }) { Text("잘못 찍힌 사진으로 제외") }
        if (record.status != ReviewStatus.NEEDS_REVIEW) {
            TextButton(enabled = !saving, onClick = { onReview(record.value, ReviewStatus.NEEDS_REVIEW, normalizeKoreanText(note.text.toString()).trim()) }) {
                Text("다시 검토 대상으로 표시")
            }
        }
    }
    if (confirmRetry) {
        AlertDialog(
            onDismissRequest = { confirmRetry = false },
            title = { Text("예외 검침값을 승인할까요?") },
            text = { Text("원래 예약 시각에 정상 기록이 없으면 이 값을 리포트에 사용합니다. 실제 촬영 시각과 사진은 예외 기록에 보관됩니다.") },
            confirmButton = {
                Button(onClick = {
                    confirmRetry = false
                    saving = true
                    onSaveReading(value.trim(), normalizeKoreanText(note.text.toString()).trim()) { saving = false }
                }) { Text("승인") }
            },
            dismissButton = { TextButton(onClick = { confirmRetry = false }) { Text("취소") } }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("검침 기록을 삭제할까요?") },
            text = { Text("검침 DB 기록과 남아 있는 JPEG 파일이 삭제됩니다. 기존 공식 검침 CSV는 유지됩니다.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } }
        )
    }
}

private val KoreanDisplayTransformation = OutputTransformation {
    val runs = compatibilityJamoRuns.findAll(asCharSequence().toString()).toList()
    for (run in runs.asReversed()) {
        val syllables = composeCompatibilityJamo(run.value)
        if (syllables != run.value) replace(run.range.first, run.range.last + 1, syllables)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminTextField(state: TextFieldState, label: String) {
    OutlinedTextField(
        state = state, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(hintLocales = LocaleList("ko-KR")),
        outputTransformation = KoreanDisplayTransformation,
        shape = RoundedCornerShape(14.dp), lineLimits = TextFieldLineLimits.SingleLine
    )
}

@Composable
private fun AdminField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), singleLine = true
    )
}
