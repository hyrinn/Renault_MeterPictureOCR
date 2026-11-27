package com.example.meterpicture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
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
    onAddMeter: (String, String) -> Unit,
    onSelectMeter: (String) -> Unit,
    onRemoveMeter: (String) -> Unit,
    onDeletePhoto: (MeterPhotoRecord) -> Unit,
    onSaveReadingAndRemovePhoto: (MeterPhotoRecord, String, String) -> Unit,
    onReview: (MeterPhotoRecord, String, ReviewStatus, String) -> Unit
) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var editingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = records.firstOrNull { it.path == editingPath }
    val pages = rememberSaveableStateHolder()
    val baseColors = MaterialTheme.colorScheme
    BackHandler(enabled = editingPath != null) { editingPath = null }
    MaterialTheme(colorScheme = baseColors.copy(
        primary = androidx.compose.ui.graphics.Color(0xFF205AD4),
        primaryContainer = androidx.compose.ui.graphics.Color(0xFFE5EEFF),
        onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF193D8A)
    )) {
        ScreenColumn {
            ScreenTitle("관리자", MeterIcon.ADMIN)
            PrimaryTabRow(selectedTabIndex = page, containerColor = MaterialTheme.colorScheme.background) {
                listOf("날짜·시간", "미터기", "사진 기록").forEachIndexed { index, title ->
                    Tab(selected = page == index, onClick = { page = index; editingPath = null }, text = { Text(title) })
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            pages.SaveableStateProvider(page) {
                when (page) {
                    0 -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        AdminSection("자동 촬영 일정", MeterIcon.CLOCK) { MeterSettingsForm(settings, onSave) }
                    }
                    1 -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        AdminSection("미터기 관리", MeterIcon.RECORD) {
                            MeterProfilesForm(profiles, onAddMeter, onSelectMeter, onRemoveMeter)
                        }
                    }
                    else -> when {
                        editing != null -> key(editing.path, editing.status, editing.value, editing.note) {
                            PhotoReviewForm(
                                editing, filesDir,
                                onBack = { editingPath = null },
                                onDelete = { onDeletePhoto(editing) },
                                onSaveReadingAndRemove = { value, note ->
                                    onSaveReadingAndRemovePhoto(editing, value, note)
                                    editingPath = null
                                }
                            ) { value, status, note ->
                                onReview(editing, value, status, note)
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
    onAdd: (String, String) -> Unit,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val name = rememberTextFieldState("")
    val location = rememberTextFieldState("")
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val enteredName = normalizeKoreanText(name.text.toString()).trim()
    val duplicate = profiles.entries.any { it.name.equals(enteredName, ignoreCase = true) }
    var menuOpen by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val selected = profiles.selected
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(
                onClick = { menuOpen = true },
                enabled = profiles.entries.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) { Text(selected?.name ?: "미터기 선택", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                profiles.entries.forEach { profile ->
                    DropdownMenuItem(text = { Text(profile.name) }, onClick = {
                        onSelect(profile.id)
                        menuOpen = false
                    })
                }
            }
        }
        OutlinedButton(onClick = { adding = true }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+ 추가") }
        if (selected != null) {
            TextButton(onClick = { removeId = selected.id }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("제거", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (selected != null) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                Text("설치 위치", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(selected.location.ifBlank { "미설정" }, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("미터기 추가") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdminTextField(name, "미터기 이름 (필수)")
                    AdminTextField(location, "설치 위치 (선택)")
                    if (duplicate) Text("이미 등록된 미터기 이름입니다.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(enabled = enteredName.isNotBlank() && !duplicate, onClick = {
                    onAdd(enteredName, normalizeKoreanText(location.text.toString()))
                    name.clearText()
                    location.clearText()
                    adding = false
                }) { Text("추가") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("취소") } }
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
private fun MeterSettingsForm(settings: MeterSettings, onSave: (MeterSettings) -> Unit) {
    val initial = settings.captureWindow ?: CaptureWindow.AllDay
    var startMinute by rememberSaveable { mutableIntStateOf(initial.start.toSecondOfDay() / 60) }
    var endMinute by rememberSaveable { mutableIntStateOf(initial.end.toSecondOfDay() / 60) }
    var byHour by rememberSaveable { mutableStateOf(initial.intervalMinutes % 60 == 0) }
    var step by rememberSaveable {
        mutableIntStateOf(if (initial.intervalMinutes % 60 == 0) initial.intervalMinutes / 60 else initial.intervalMinutes)
    }
    var edited by rememberSaveable { mutableStateOf(false) }
    val window = if (startMinute <= endMinute) {
        CaptureWindow(
            LocalTime.of(startMinute / 60, startMinute % 60),
            LocalTime.of(endMinute / 60, endMinute % 60),
            if (byHour) step * 60 else step
        )
    } else null
    val usingLegacy = settings.captureWindow == null && settings.times.isNotEmpty() && !edited
    var from by rememberSaveable { mutableStateOf(settings.from?.toString().orEmpty()) }
    var through by rememberSaveable { mutableStateOf(settings.through?.toString().orEmpty()) }
    var feedback by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleClock("시작 시각", startMinute, Modifier.weight(1f)) { startMinute = it; edited = true }
            ScheduleClock("종료 시각", endMinute, Modifier.weight(1f)) { endMinute = it; edited = true }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("촬영 간격", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            var intervalMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { intervalMenu = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text("$step ▾")
                }
                DropdownMenu(expanded = intervalMenu, onDismissRequest = { intervalMenu = false }) {
                    (1..if (byHour) 24 else 59).forEach { choice ->
                        DropdownMenuItem(text = { Text(choice.toString()) }, onClick = {
                            step = choice
                            edited = true
                            intervalMenu = false
                        })
                    }
                }
            }
            FilterChip(selected = byHour, onClick = {
                if (!byHour) { byHour = true; step = 1; edited = true }
            }, label = { Text("시간") })
            FilterChip(selected = !byHour, onClick = {
                if (byHour) { byHour = false; step = 15; edited = true }
            }, label = { Text("분") })
        }
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                when {
                    usingLegacy -> "기존 개별 시각 사용 중 · 시각이나 간격을 바꾸면 새 일정 적용"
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
        AdminField(from, { from = it }, "시작일 (YYYY-MM-DD)")
        AdminField(through, { through = it }, "종료일 (YYYY-MM-DD)")
        Text("날짜를 비우면 해당 범위에 제한을 두지 않습니다.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = {
            val start = runCatching { LocalDate.parse(from.trim()) }.getOrNull()
            val end = runCatching { LocalDate.parse(through.trim()) }.getOrNull()
            feedback = when {
                window == null && !usingLegacy -> "종료 시각은 시작 시각 이후여야 합니다."
                (from.isNotBlank() && start == null) || (through.isNotBlank() && end == null) ->
                    "날짜를 YYYY-MM-DD 형식으로 입력하세요."
                start != null && end != null && start > end -> "종료일은 시작일과 같거나 이후여야 합니다."
                else -> {
                    onSave(settings.copy(
                        times = if (usingLegacy) settings.times else emptyList(),
                        from = start,
                        through = end,
                        captureWindow = window.takeUnless { usingLegacy }
                    ))
                    "설정을 저장했습니다."
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("설정 저장") }
        if (feedback.isNotEmpty()) Text(feedback, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun MeterGeneralSettingsScreen(settings: MeterSettings, onSave: (MeterSettings) -> Unit) {
    var format by rememberSaveable { mutableStateOf(settings.format.name) }
    var selectedFields by rememberSaveable { mutableStateOf(settings.fields.joinToString(",") { it.name }) }
    val fields = selectedFields.split(",").filter { it.isNotBlank() }
    var saved by rememberSaveable { mutableStateOf(false) }
    ScreenColumn {
        ScreenTitle("설정", MeterIcon.SETTINGS)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            AdminSection("내보내기 기본 설정", MeterIcon.RECORD) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { option ->
                        FilterChip(selected = format == option.name, onClick = {
                            format = option.name
                            saved = false
                        }, label = { Text(option.name) })
                    }
                }
                ExportField.entries.forEach { field ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = field.name in fields, onCheckedChange = { checked ->
                            selectedFields = (if (checked) fields + field.name else fields - field.name).joinToString(",")
                            saved = false
                        })
                        Text(field.label)
                    }
                }
                Button(enabled = fields.isNotEmpty(), onClick = {
                    onSave(settings.copy(
                        format = ExportFormat.valueOf(format),
                        fields = ExportField.entries.filter { it.name in fields }.toSet()
                    ))
                    saved = true
                }, modifier = Modifier.fillMaxWidth()) { Text("설정 저장") }
                if (saved) Text("설정을 저장했습니다.", style = MaterialTheme.typography.bodySmall)
            }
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
    val colors = MaterialTheme.colorScheme
    var filter by rememberSaveable { mutableIntStateOf(0) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        listOf("전체", "검토 필요", "검침값만").forEachIndexed { index, label ->
            FilterChip(selected = filter == index, onClick = { filter = index }, label = { Text(label) })
        }
    }
    val visible = records.filter { record ->
        when (filter) {
            1 -> !record.photoRemoved && record.status == ReviewStatus.NEEDS_REVIEW
            2 -> record.photoRemoved
            else -> !record.photoRemoved
        }
    }
    if (visible.isEmpty()) Text("표시할 사진 기록이 없습니다.", color = colors.onSurfaceVariant)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
        items(visible, key = { it.path }) { record -> PhotoReviewRow(record, filesDir, onSelect = onSelect) }
    }
}

@Composable
internal fun PhotoReviewRow(
    record: MeterPhotoRecord,
    filesDir: File,
    actionLabel: String = "검토 ›",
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
                MeterPhoto(File(filesDir, record.path), Modifier.width(84.dp).height(76.dp), "촬영 사진 미리보기", thumbnail = true)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MeterPill(record.status.label, record.status == ReviewStatus.OK || record.status == ReviewStatus.CORRECTED)
                Text(
                    record.value.ifBlank { "값 없음" },
                    style = typography.titleMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                    color = colors.primary
                )
                Text(captureDateLabel(record.savedAt), style = typography.bodySmall, color = colors.onSurfaceVariant)
                Text(record.name, style = typography.labelMedium)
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
    onSaveReadingAndRemove: (String, String) -> Unit,
    onReview: (String, ReviewStatus, String) -> Unit
) {
    var value by rememberSaveable { mutableStateOf(record.value) }
    val note = rememberTextFieldState(record.note)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmKeepReading by rememberSaveable { mutableStateOf(false) }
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
                Text(captureDateLabel(record.savedAt), style = MaterialTheme.typography.bodySmall)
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
        Button(
            enabled = validReading,
            onClick = { onReview(value.trim(), ReviewStatus.CORRECTED, normalizeKoreanText(note.text.toString()).trim()) }
        ) { Text("검침값 DB에 저장") }
        if (!record.photoRemoved) {
            OutlinedButton(enabled = validReading, onClick = { confirmKeepReading = true }) {
                Text("검침값 저장하고 사진 삭제")
            }
        }
        TextButton(onClick = { confirmDelete = true }) {
            Text(if (record.photoRemoved) "검침 기록 삭제" else "사진과 기록 삭제", color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(onClick = {
            onReview(record.value, ReviewStatus.EXCLUDED, normalizeKoreanText(note.text.toString()).trim().ifBlank { "관리자가 사용할 수 없는 사진으로 표시" })
        }) { Text("잘못 찍힌 사진으로 제외") }
        if (record.status != ReviewStatus.NEEDS_REVIEW) {
            TextButton(onClick = { onReview(record.value, ReviewStatus.NEEDS_REVIEW, normalizeKoreanText(note.text.toString()).trim()) }) {
                Text("다시 검토 대상으로 표시")
            }
        }
    }
    if (confirmKeepReading) {
        AlertDialog(
            onDismissRequest = { confirmKeepReading = false },
            title = { Text("검침값만 보관할까요?") },
            text = { Text("입력한 검침값과 메모는 DB에 저장되고 JPEG 파일은 삭제됩니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmKeepReading = false
                    onSaveReadingAndRemove(value.trim(), normalizeKoreanText(note.text.toString()).trim())
                }) { Text("저장하고 삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmKeepReading = false }) { Text("취소") } }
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
