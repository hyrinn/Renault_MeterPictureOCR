
package com.example.meterpicture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.net.Uri

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.TransformExperimental
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed

import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZonedDateTime
import java.time.Duration
import java.time.format.DateTimeFormatter

private enum class MeterTab(val label: String, val icon: MeterIcon) {
    HOME("홈", MeterIcon.HOME),
    RECORDS("기록 조회", MeterIcon.RECORD),
    REPORT("리포트", MeterIcon.CHART),
    SETTINGS("설정", MeterIcon.SETTINGS),
    ADMIN("관리자", MeterIcon.ADMIN)
}

class MainActivity : ComponentActivity() {

    // 촬영 종류 구분
    enum class CaptureType {
        MANUAL,
        TEST
    }

    private var imageCapture: ImageCapture? = null
    private var dashboardPreview: PreviewView? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var dashboardUseCases = emptyArray<UseCase>()
    private var scheduledState by mutableStateOf(ScheduledCaptureService.state.value)

    // 실시간 OCR과 사진 OCR을 분리
    private val liveRecognizer = TextRecognition.getClient(
        TextRecognizerOptions.DEFAULT_OPTIONS
    )

    private val photoRecognizer = TextRecognition.getClient(
        TextRecognizerOptions.DEFAULT_OPTIONS
    )

    private var hasPermission by mutableStateOf(false)
    private var startAutomaticOnOpen = true
    private var automaticStartAttempted = false
    private var testMode by mutableStateOf(false)
    private var cameraReady by mutableStateOf(false)
    private var cameraError by mutableStateOf<String?>(null)
    private var isCapturing by mutableStateOf(false)

    // 실제 휴대폰은 후면 카메라 기본 사용
    private var useFrontCamera by mutableStateOf(false)

    private var meterSettings by mutableStateOf(MeterSettings())
    private var meterProfiles by mutableStateOf(MeterProfiles(emptyList(), null))
    private var photoRevision by mutableIntStateOf(0)
    private var adminError by mutableStateOf<String?>(null)

    private var liveValue by mutableStateOf("--")
    private var capturedValue by mutableStateOf("--")
    private var rawText by mutableStateOf("")

    private var lastCapture by mutableStateOf("--")
    private var lastOfficialCapture by mutableStateOf("--")
    private var lastCaptureType by mutableStateOf("--")
    private var lastPhoto by mutableStateOf<File?>(null)

    private var status by mutableStateOf("카메라 연결 대기 중")

    private var officialCount by mutableStateOf(0)
    private var manualCount by mutableStateOf(0)
    private var testCount by mutableStateOf(0)
    private var failCount by mutableStateOf(0)

    private var lastAnalysisTime = 0L
    private var cameraGeneration = 0

    private val dateFormat =
        DateTimeFormatter.ofPattern("yyyy.MM.dd")

    private val timeFormat =
        DateTimeFormatter.ofPattern("HH:mm:ss")

    private val dateTimeFormat =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private val exactAlarmLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (ScheduledCaptureService.canSchedule(this)) {
                requestNotificationAndStart()
            } else {
                status = "알람 및 리마인더 권한을 허용한 뒤 자동 촬영을 켜세요."
            }
        }

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            startScheduledCapture()
        }

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            hasPermission = granted
            if (granted) startDefaultAutomaticCapture()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startAutomaticOnOpen = savedInstanceState?.getBoolean("startAutomaticOnOpen", true) ?: true
        testMode = savedInstanceState?.getBoolean("testMode") ?: false
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val preferences = getPreferences(MODE_PRIVATE)
        meterSettings = MeterSettings.load(preferences)
        meterProfiles = MeterProfiles.load(preferences)
        useFrontCamera = preferences.getBoolean("use_front_camera", false)
        lifecycleScope.launch {
            var seen = 0
            ScheduledCaptureService.state.collect { updated ->
                scheduledState = updated
                if (updated.completed != seen) {
                    seen = updated.completed
                    updated.result?.let(::showScheduledResult)
                }
            }
        }
        val existingPhotosCutoff = preferences.getLong("existing_photos_cutoff", 0L)
            .takeIf { it > 0L } ?: (System.currentTimeMillis() - 1).also {
            preferences.edit().putLong("existing_photos_cutoff", it).apply()
        }

        hasPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            permissionLauncher.launch(
                Manifest.permission.CAMERA
            )
        }

        setContent {
            MaterialTheme(colorScheme = meterColors, typography = meterTypography) {
                var tab by rememberSaveable { mutableStateOf(MeterTab.HOME) }
                val destinations = rememberSaveableStateHolder()
                var records by remember { mutableStateOf(emptyList<MeterPhotoRecord>()) }
                BackHandler(enabled = tab != MeterTab.HOME) { tab = MeterTab.HOME }
                LaunchedEffect(tab, isCapturing, scheduledState.capturing) {
                    if (tab != MeterTab.HOME && !isCapturing && !scheduledState.capturing) {
                        cameraGeneration++
                        unbindDashboardCamera()
                        imageCapture = null
                        cameraReady = false
                    }
                }
                LaunchedEffect(tab, photoRevision) {
                    if (tab == MeterTab.HOME || tab == MeterTab.SETTINGS) return@LaunchedEffect
                    try {
                        records = withContext(meterDatabaseDispatcher) {
                            MeterPhotoDatabase(this@MainActivity).use { database ->
                                if (!preferences.getBoolean("existing_photos_imported", false)) {
                                    database.importExistingPhotos(filesDir, existingPhotosCutoff)
                                    preferences.edit().putBoolean("existing_photos_imported", true).apply()
                                }
                                database.list()
                            }
                        }
                    } catch (e: android.database.SQLException) {
                        adminError = "사진 기록을 불러오지 못했습니다."
                    }
                }

                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            MeterTab.entries.forEach { destination ->
                                NavigationBarItem(
                                    selected = tab == destination,
                                    onClick = { tab = destination },
                                    icon = {
                                        MeterGlyph(
                                            destination.icon,
                                            if (tab == destination) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    label = { Text(destination.label, maxLines = 1) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                        destinations.SaveableStateProvider(tab.name) {
                            when (tab) {
                                MeterTab.HOME -> MeterDashboard()
                                MeterTab.RECORDS -> MeterRecordsScreen(records, filesDir, adminError)
                                MeterTab.REPORT -> MeterReportScreen(records, meterProfiles, adminError)
                                MeterTab.SETTINGS -> MeterGeneralSettingsScreen { tab = MeterTab.REPORT }
                                MeterTab.ADMIN ->
                                    MeterAdminScreen(
                                        meterSettings, meterProfiles, records, filesDir, adminError,
                                        onSave = ::saveMeterSettings,
                                        onAddMeter = { name, location, energy, unit ->
                                            updateMeterProfiles(meterProfiles.add(name, location, energy, unit))
                                        },
                                        onUpdateMeter = { updateMeterProfiles(meterProfiles.update(it)) },
                                        onSelectMeter = { id -> updateMeterProfiles(meterProfiles.copy(selectedId = id)) },
                                        onRemoveMeter = { id -> updateMeterProfiles(meterProfiles.remove(id)) },
                                        onDeletePhoto = ::removePhoto,
                                        onSaveReading = { record, value, note, complete ->
                                            savePhotoReview(record, value, ReviewStatus.CORRECTED, note, complete)
                                        },
                                        onReview = { record, value, reviewStatus, note ->
                                            savePhotoReview(record, value, reviewStatus, note)
                                        }
                                    )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun saveMeterSettings(updated: MeterSettings) {
        updated.save(getPreferences(MODE_PRIVATE))
        if (meterSettings.nextCapture(ZonedDateTime.now()) == null) automaticStartAttempted = false
        meterSettings = updated
        startDefaultAutomaticCapture()
    }

    @Composable
    private fun MeterDashboard() {

        var now by remember {
            mutableStateOf(ZonedDateTime.now())
        }

        var testAutoCapture by rememberSaveable { mutableStateOf(false) }
        var resumeScheduledAfterTest by rememberSaveable { mutableStateOf(false) }
        var nextTestCapture by remember { mutableStateOf<ZonedDateTime?>(null) }
        val autoCapture = if (testMode) testAutoCapture else scheduledState.running
        val nextCapture = if (testMode) nextTestCapture else scheduledState.next

        LaunchedEffect(Unit) {
            while (true) {
                now = ZonedDateTime.now()
                delay(1_000L)
            }
        }

        LaunchedEffect(testMode, testAutoCapture, meterProfiles.selectedId) {
            nextTestCapture = null
            if (meterProfiles.selected == null) testAutoCapture = false
            if (!testMode || !testAutoCapture) return@LaunchedEffect
            while (true) {
                nextTestCapture = ZonedDateTime.now().plusSeconds(10)
                delay(10_000L)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    captureMeter(CaptureType.TEST)
                }
            }
        }

        val remaining = nextCapture?.let {
            Duration.between(now, it).seconds.coerceAtLeast(0)
        } ?: 0

        val countdown = String.format(
            "%02d:%02d:%02d",
            remaining / 3600,
            (remaining % 3600) / 60,
            remaining % 60
        )

        val colors = MaterialTheme.colorScheme
        val typography = MaterialTheme.typography
        val previewView = if (hasPermission) {
            remember {
                PreviewView(this@MainActivity).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
            }
        } else null
        var streamState by remember(previewView) { mutableStateOf(PreviewView.StreamState.IDLE) }
        DisposableEffect(previewView) {
            val observer = androidx.lifecycle.Observer<PreviewView.StreamState> { state -> streamState = state }
            previewView?.previewStreamState?.observe(this@MainActivity, observer)
            onDispose { previewView?.previewStreamState?.removeObserver(observer) }
        }
        if (previewView != null) {
            LaunchedEffect(useFrontCamera) { startCamera(previewView) }
        }
        val busy = isCapturing || scheduledState.capturing
        val streaming = previewView != null && cameraReady && streamState == PreviewView.StreamState.STREAMING
        val cameraLabel = when {
            scheduledState.capturing -> "예약 촬영 중"
            isCapturing -> "촬영·분석 중"
            streaming -> "라이브"
            !hasPermission -> "권한 필요"
            cameraError != null -> "연결 실패"
            !cameraReady -> "연결 중"
            else -> "영상 준비 중"
        }

        Column(
            Modifier.fillMaxSize().background(colors.background).systemBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MeterIconBubble(MeterIcon.SCAN, strong = true)
                Column(Modifier.weight(1f)) {
                    Text("MeterOCR", style = typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("오늘의 미터를 확인하세요", style = typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoCard("날짜", now.format(dateFormat), Modifier.weight(1f))
                InfoCard("현재 시각", now.format(timeFormat), Modifier.weight(1f))
            }

            MeterCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MeterIconBubble(MeterIcon.RECORD)
                    var meterMenuOpen by remember { mutableStateOf(false) }
                    val meter = meterProfiles.selected
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            onClick = { meterMenuOpen = true },
                            enabled = meterProfiles.entries.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Column {
                                Text(meter?.displayName ?: "미터기 선택", style = typography.titleSmall)
                                Text(
                                    if (meterProfiles.entries.isEmpty()) "하단 관리자 탭에서 추가" else "선택 변경 ▾",
                                    style = typography.labelSmall
                                )
                                meter?.location?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                        DropdownMenu(expanded = meterMenuOpen, onDismissRequest = { meterMenuOpen = false }) {
                            meterProfiles.entries.forEach { profile ->
                                DropdownMenuItem(
                                    text = { Text(profile.displayName) },
                                    trailingIcon = { if (profile.id == meterProfiles.selectedId) Text("✓") },
                                    onClick = {
                                        updateMeterProfiles(meterProfiles.copy(selectedId = profile.id))
                                        meterMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth(), shape = meterCardShape,
                colors = CardDefaults.cardColors(containerColor = meterNavy, contentColor = Color.White)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MeterIconBubble(MeterIcon.CAMERA)
                        Text("실시간 카메라", Modifier.weight(1f), style = typography.titleMedium)
                        MeterPill(cameraLabel, streaming && !busy)
                    }
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(METER_PREVIEW_ASPECT).clip(meterCardShape)
                            .background(meterNavy),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewView != null) {
                            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                            if (streaming) {
                                MeterRegionGuide(liveValue != "--", Modifier.fillMaxSize())
                            }
                            if (!streaming) {
                                Surface(shape = CircleShape, color = Color(0xE614283F), contentColor = Color.White) {
                                    Text(cameraLabel, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                                }
                            }
                        } else {
                            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("카메라 권한 허용")
                            }
                        }
                    }
                    if (streaming) {
                        Text("미터기 숫자를 사각형 안에 맞춰주세요.", style = typography.bodySmall, color = Color(0xFFC3D1E5))
                    }
                    cameraError?.let { error ->
                        Text(error, color = colors.error, style = typography.bodySmall)
                    }
                    TextButton(
                        onClick = {
                            useFrontCamera = !useFrontCamera
                            getPreferences(MODE_PRIVATE).edit().putBoolean("use_front_camera", useFrontCamera).apply()
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFAED1FF)),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        MeterGlyph(MeterIcon.SWITCH, LocalContentColor.current)
                        Spacer(Modifier.width(6.dp))
                        Text(if (useFrontCamera) "전면 사용 중 · 전환" else "후면 사용 중 · 전환")
                    }
                    val canTakePhoto = meterProfiles.selected != null && cameraReady && !busy
                    Button(
                        onClick = { captureMeter(CaptureType.MANUAL) },
                        enabled = canTakePhoto,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        MeterGlyph(MeterIcon.CAMERA, LocalContentColor.current)
                        Spacer(Modifier.width(8.dp))
                        Text(if (busy) "촬영 및 분석 중" else "지금 사진 촬영하기", style = typography.titleSmall)
                    }
                    Text("수동 촬영은 공식 검침 자료에서 제외됩니다.", style = typography.bodySmall, color = Color(0xFFC3D1E5))
                }
            }

            MeterCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MeterIconBubble(MeterIcon.SCAN)
                        Text("실시간 인식값", Modifier.weight(1f), style = typography.titleMedium)
                        MeterPill(if (streaming && !busy) "분석 중" else "대기", streaming && !busy)
                    }
                    ReadingValue(if (streaming) liveValue else "--", "실시간 인식값")
                    if (rawText.isNotBlank() && streaming) {
                        Text("OCR 원문 · $rawText", style = typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 3)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoCard(
                    "다음 촬영 시각",
                    if (autoCapture) nextCapture?.format(dateTimeFormat) ?: "예약 없음" else "--:--:--",
                    Modifier.weight(1f)
                )
                InfoCard("촬영까지 남은 시간", if (autoCapture && nextCapture != null) countdown else "--:--:--", Modifier.weight(1f))
            }

            MeterCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MeterIconBubble(MeterIcon.CLOCK)
                        Column(Modifier.weight(1f)) {
                            Text("자동 촬영", style = typography.titleSmall)
                            Text(
                                when {
                                    meterProfiles.selected == null -> "메인 화면에서 미터기를 선택하세요."
                                    testMode && nextTestCapture != null -> "다음 테스트 · ${nextTestCapture?.format(timeFormat)}"
                                    testMode -> "화면을 켜 둔 상태에서 10초 간격으로 촬영"
                                    scheduledState.capturing -> "예약 촬영 진행 중"
                                    scheduledState.next != null -> "예약 대기 · ${scheduledState.next?.format(dateTimeFormat)}"
                                    meterSettings.nextCapture(now) == null -> "관리자에서 촬영 날짜 범위를 확인하세요."
                                    !ScheduledCaptureService.canSchedule(this@MainActivity) ->
                                        "예약 촬영을 사용하려면 알람 권한을 허용하세요."
                                    else -> "켜면 다음 예약 시각에 촬영합니다."
                                },
                                style = typography.bodySmall, color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoCapture,
                            enabled = hasPermission && (meterProfiles.selected != null || autoCapture),
                            onCheckedChange = { enabled ->
                                if (testMode) {
                                    testAutoCapture = enabled
                                } else if (enabled) {
                                    startAutomaticOnOpen = true
                                    enableScheduledCapture()
                                } else {
                                    startAutomaticOnOpen = false
                                    stopScheduledCapture()
                                }
                            }
                        )
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("테스트 모드", style = typography.titleSmall)
                            Text("홈 화면에서만 촬영 · 공식 기록 제외", style = typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        Switch(
                            checked = testMode,
                            enabled = testMode || (hasPermission && meterProfiles.selected != null),
                            onCheckedChange = { enabled ->
                                testMode = enabled
                                if (enabled) {
                                    resumeScheduledAfterTest = scheduledState.running
                                    if (resumeScheduledAfterTest) stopScheduledCapture()
                                    testAutoCapture = true
                                } else {
                                    testAutoCapture = false
                                    if (resumeScheduledAfterTest) enableScheduledCapture() else startDefaultAutomaticCapture()
                                    resumeScheduledAfterTest = false
                                }
                            }
                        )
                    }
                }
            }

            MeterCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MeterIconBubble(MeterIcon.PHOTO)
                        Text("최근 촬영 결과", Modifier.weight(1f), style = typography.titleMedium)
                        if (lastPhoto != null) MeterPill(lastCaptureType)
                    }
                    ReadingValue(capturedValue, "촬영 인식값")
                    val photo = lastPhoto
                    if (photo != null) {
                        Text(lastCapture, style = typography.bodySmall, color = colors.onSurfaceVariant)
                        MeterPhoto(photo, Modifier.fillMaxWidth().height(240.dp), "최근 촬영 사진")
                    } else {
                        Text(
                            if (capturedValue == "--") "아직 촬영한 사진이 없습니다." else "검침값만 보관 중입니다.",
                            style = typography.bodySmall, color = colors.onSurfaceVariant
                        )
                    }
                }
            }

            MeterCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MeterIconBubble(MeterIcon.RECORD)
                        Text("공식 검침 기록", style = typography.titleMedium)
                    }
                    Text("최근 공식 검침 · $lastOfficialCapture", style = typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoCard("공식", "${officialCount}회", Modifier.weight(1f))
                        InfoCard("수동", "${manualCount}회", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoCard("테스트", "${testCount}회", Modifier.weight(1f))
                        InfoCard("실패", "${failCount}회", Modifier.weight(1f))
                    }
                }
            }

            MeterCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("시스템 상태", style = typography.labelLarge, color = colors.primary)
                    Text(status, style = typography.bodyMedium)
                }
            }
        }
    }

    @Composable
    private fun ReadingValue(value: String, label: String) {
        val colors = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxWidth().background(colors.primaryContainer, RoundedCornerShape(16.dp)).padding(12.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
            Text(
                text = value,
                color = colors.onPrimaryContainer,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold
                )
            )
        }
    }

    @Composable
    private fun InfoCard(label: String, value: String, modifier: Modifier = Modifier) {
        MeterCard(modifier) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    // 카메라 및 실시간 OCR 연결
    @androidx.annotation.OptIn(
        androidx.camera.core.ExperimentalGetImage::class,
        TransformExperimental::class
    )
    private fun startCamera(previewView: PreviewView) {

        cameraReady = false
        cameraError = null
        imageCapture = null
        liveValue = "--"
        rawText = ""

        status = "카메라 연결 중..."

        val generation = ++cameraGeneration

        val executor =
            ContextCompat.getMainExecutor(this)

        val future =
            ProcessCameraProvider.getInstance(this)

        future.addListener({

            if (
                generation != cameraGeneration ||
                isDestroyed
            ) {
                return@addListener
            }

            try {

                val provider = future.get()
                cameraProvider = provider

                val selector = if (useFrontCamera) {

                    CameraSelector.DEFAULT_FRONT_CAMERA

                } else {

                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                if (!provider.hasCamera(selector)) {

                    unbindDashboardCamera()

                    cameraError = "선택한 카메라를 찾을 수 없습니다."
                    status = cameraError.orEmpty()

                    return@addListener
                }

                val rotation = window.decorView.display?.rotation ?: android.view.Surface.ROTATION_0

                // 카메라 화면
                val preview = Preview.Builder()
                    .setTargetRotation(rotation)
                    .build()
                    .also {

                        it.setSurfaceProvider(
                            previewView.surfaceProvider
                        )
                    }

                // 사진 촬영
                val capture = ImageCapture.Builder()
                    .setTargetRotation(rotation)

                    .setCaptureMode(
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                    )

                    .build()

                // 실시간 OCR 분석
                val analysis = ImageAnalysis.Builder()
                    .setTargetRotation(rotation)

                    .setBackpressureStrategy(
                        ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                    )

                    .build()

                val transformFactory = ImageProxyTransformFactory().apply { setUsingRotationDegrees(true) }
                analysis.setAnalyzer(executor) { imageProxy ->

                    val currentTime =
                        android.os.SystemClock.elapsedRealtime()

                    // 약 0.7초 간격으로 OCR 실행
                    if (
                        currentTime - lastAnalysisTime < 700 ||
                        isCapturing ||
                        generation != cameraGeneration
                    ) {

                        imageProxy.close()
                        return@setAnalyzer
                    }

                    val mediaImage = imageProxy.image

                    if (mediaImage == null) {

                        imageProxy.close()
                        return@setAnalyzer
                    }

                    lastAnalysisTime = currentTime

                    try {

                        val target = previewView.outputTransform
                        if (target == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val transform = CoordinateTransform(transformFactory.getOutputTransform(imageProxy), target)
                        val frameWidth = previewView.width
                        val frameHeight = previewView.height
                        val inputImage =
                            InputImage.fromMediaImage(
                                mediaImage,

                                imageProxy.imageInfo.rotationDegrees
                            )

                        liveRecognizer.process(inputImage)

                            .addOnSuccessListener(executor) { result ->

                                if (
                                    generation == cameraGeneration &&
                                    !isDestroyed
                                ) {

                                    rawText = result.textInMeterRegion(frameWidth, frameHeight, transform::mapRect)
                                    liveValue = extractNumber(rawText)
                                }
                            }

                            .addOnFailureListener(executor) {

                                if (generation == cameraGeneration) {
                                    liveValue = "--"
                                }
                            }

                            .addOnCompleteListener(executor) {

                                imageProxy.close()
                            }

                    } catch (e: Exception) {

                        imageProxy.close()
                        liveValue = "--"
                    }
                }

                unbindDashboardCamera()

                // Preview + ImageCapture + ImageAnalysis
                provider.bindToLifecycle(
                    this,
                    selector,
                    UseCaseGroup.Builder()
                        .setViewPort(meterViewPort(rotation))
                        .addUseCase(preview)
                        .addUseCase(capture)
                        .addUseCase(analysis)
                        .build()
                )

                dashboardUseCases = arrayOf(preview, capture, analysis)
                imageCapture = capture
                dashboardPreview = previewView
                cameraReady = true

                status = "카메라 연결 및 실시간 OCR 시작"

            } catch (e: Exception) {

                cameraReady = false

                cameraError = "카메라 연결 실패: ${e.message}"
                status = cameraError.orEmpty()
            }

        }, executor)
    }

    // 대시보드의 수동 및 화면 테스트 촬영
    private fun captureMeter(type: CaptureType) {
        if (isCapturing || scheduledState.capturing) {
            failCount++
            status = "이전 촬영 처리 중"
            return
        }
        val capture = imageCapture
        if (capture == null || !cameraReady || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            failCount++
            status = "촬영 실패: 카메라 연결 또는 앱 상태 확인"
            return
        }

        val meter = meterProfiles.selected ?: return
        val requestedAt = ZonedDateTime.now()
        val folder = if (type == CaptureType.MANUAL) "manual_images" else "test_images"
        val executor = ContextCompat.getMainExecutor(this)
        isCapturing = true
        status = "사진 촬영 중..."
        try {
            val photo = meterPhotoFile(filesDir, folder, requestedAt)
            capture.takePicture(
                ImageCapture.OutputFileOptions.Builder(photo).build(), executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        val savedAt = ZonedDateTime.now()
                        lastCapture = savedAt.format(dateTimeFormat)
                        lastCaptureType = if (type == CaptureType.MANUAL) "수동 촬영" else "테스트 촬영"
                        lastPhoto = photo
                        capturedValue = "--"
                        status = "사진 저장 완료 / OCR 분석 중"
                        if (type == CaptureType.MANUAL) manualCount++ else testCount++
                        recognizePhoto(photo, MeterPhotoRecord(
                            path = photo.relativeTo(filesDir).invariantSeparatorsPath,
                            name = meter.name,
                            location = meter.location,
                            meterId = meter.id,
                            energy = meter.energy,
                            unit = meter.unit,
                            type = type.name,
                            requestedAt = requestedAt.toOffsetDateTime().toString(),
                            savedAt = savedAt.toOffsetDateTime().toString(),
                            scheduledAt = null
                        ))
                    }

                    override fun onError(exception: ImageCaptureException) {
                        isCapturing = false
                        failCount++
                        status = "촬영 실패: ${exception.message}"
                    }
                }
            )
        } catch (e: Exception) {
            isCapturing = false
            failCount++
            status = "촬영 요청 실패: ${e.message}"
        }
    }

    private fun recognizePhoto(photo: File, record: MeterPhotoRecord) {
        lifecycleScope.launch {
            try {
                val crop = withContext(kotlinx.coroutines.Dispatchers.IO) { cropToMeterGuide(photo) }
                try {
                    photoRecognizer.process(InputImage.fromBitmap(crop, 0))
                        .addOnCompleteListener { task ->
                            crop.recycle()
                            if (isDestroyed) return@addOnCompleteListener
                            if (!task.isSuccessful) {
                                photoRecognitionFailed(record, "OCR 분석 실패: ${task.exception?.message.orEmpty()}")
                                return@addOnCompleteListener
                            }
                            val recognizedText = task.result.text
                            val value = extractNumber(recognizedText)
                            capturedValue = value
                            val failure = value == "--"
                            if (failure) failCount++
                            status = if (failure) "OCR 실패: 인식 영역에서 숫자를 찾지 못했습니다." else "OCR 완료 / 공식 기록 제외"
                            savePhotoRecord(record.copy(
                                value = value.takeUnless { failure }.orEmpty(),
                                rawText = recognizedText,
                                status = if (failure) ReviewStatus.NEEDS_REVIEW else ReviewStatus.OK,
                                note = if (failure) status else ""
                            ))
                            isCapturing = false
                        }
                } catch (e: RuntimeException) {
                    crop.recycle()
                    throw e
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                photoRecognitionFailed(record, "이미지 처리 오류: ${e.message}")
            }
        }
    }

    private fun photoRecognitionFailed(record: MeterPhotoRecord, message: String) {
        isCapturing = false
        failCount++
        status = message
        savePhotoRecord(record.copy(note = message))
    }

    private fun savePhotoRecord(record: MeterPhotoRecord) {
        lifecycleScope.launch {
            try {
                withContext(meterDatabaseDispatcher) {
                    MeterPhotoDatabase(this@MainActivity).use { it.add(record) }
                }
                photoRevision++
            } catch (e: android.database.SQLException) {
                adminError = "사진 기록을 데이터베이스에 저장하지 못했습니다."
                status = adminError.orEmpty()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ScheduledCaptureService.attachPreviewCamera(this) {
            imageCapture.takeIf { cameraReady && dashboardPreview?.isAttachedToWindow == true }
        }
        startDefaultAutomaticCapture()
    }

    override fun onPause() {
        ScheduledCaptureService.detachPreviewCamera(this)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("startAutomaticOnOpen", startAutomaticOnOpen)
        outState.putBoolean("testMode", testMode)
        super.onSaveInstanceState(outState)
    }

    private fun startDefaultAutomaticCapture() {
        if (!startAutomaticOnOpen || automaticStartAttempted || testMode || !hasPermission ||
            meterProfiles.selected == null || !ScheduledCaptureService.canSchedule(this) ||
            meterSettings.nextCapture(ZonedDateTime.now()) == null
        ) return

        startScheduledCapture()
    }

    private fun updateMeterProfiles(updated: MeterProfiles) {
        val wasSelected = meterProfiles.selected != null
        updated.save(getPreferences(MODE_PRIVATE))
        meterProfiles = updated
        if (updated.selected == null || !wasSelected) automaticStartAttempted = false
        startDefaultAutomaticCapture()
    }

    private fun savePhotoReview(
        record: MeterPhotoRecord,
        value: String,
        reviewStatus: ReviewStatus,
        note: String,
        onComplete: (Boolean) -> Unit = {}
    ) {
        lifecycleScope.launch {
            try {
                withContext(meterDatabaseDispatcher) {
                    MeterPhotoDatabase(this@MainActivity).use { it.review(record.path, value, reviewStatus, note) }
                }
                if (lastPhoto == File(filesDir, record.path)) capturedValue = value.ifBlank { "--" }
                adminError = null
                photoRevision++
                onComplete(true)
            } catch (e: android.database.SQLException) {
                adminError = "사진 검토 내용을 저장하지 못했습니다."
                onComplete(false)
            }
        }
    }

    private fun removePhoto(record: MeterPhotoRecord) {
        lifecycleScope.launch {
            try {
                withContext(meterDatabaseDispatcher) {
                    MeterPhotoDatabase(this@MainActivity).use { it.deletePhoto(filesDir, record.path) }
                }
                if (lastPhoto == File(filesDir, record.path)) {
                    lastPhoto = null
                    capturedValue = "--"
                    lastCapture = "--"
                    lastCaptureType = "--"
                }
                adminError = null
                photoRevision++
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                adminError = "사진 파일을 삭제하지 못했습니다."
            } catch (e: RuntimeException) {
                adminError = "사진 기록을 삭제하지 못했습니다."
            }
        }
    }

    private fun enableScheduledCapture() {
        if (meterProfiles.selected == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !ScheduledCaptureService.canSchedule(this)) {
            status = "정해진 시각에 촬영하려면 알람 및 리마인더 권한을 허용하세요."
            try {
                exactAlarmLauncher.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            } catch (e: android.content.ActivityNotFoundException) {
                status = "설정에서 알람 및 리마인더 권한을 허용하세요."
            }
        } else {
            requestNotificationAndStart()
        }
    }

    private fun requestNotificationAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startScheduledCapture()
        }
    }

    private fun startScheduledCapture() {
        automaticStartAttempted = true
        lifecycleScope.launch {
            lifecycle.withResumed {
                if (!startAutomaticOnOpen || testMode || ScheduledCaptureService.state.value.running) return@withResumed
                try {
                    ContextCompat.startForegroundService(
                        this@MainActivity, Intent(this@MainActivity, ScheduledCaptureService::class.java)
                    )
                } catch (e: RuntimeException) {
                    status = "자동 검침을 시작하지 못했습니다: ${e.localizedMessage.orEmpty()}"
                }
            }
        }
    }

    private fun stopScheduledCapture() {
        startService(Intent(this, ScheduledCaptureService::class.java).setAction(ScheduledCaptureService.ACTION_STOP))
    }

    private fun showScheduledResult(result: ScheduledCaptureResult) {
        if (result.failed) failCount++
        result.officialAt?.let {
            officialCount++
            lastOfficialCapture = it.format(dateTimeFormat)
        }
        result.photo?.takeIf { it.isFile }?.let {
            lastPhoto = it
            lastCaptureType = "정기 촬영"
            lastCapture = result.savedAt?.format(dateTimeFormat) ?: "--"
            capturedValue = result.value
            photoRevision++
        }
        status = result.message
    }

    private fun unbindDashboardCamera() {
        dashboardPreview = null
        if (dashboardUseCases.isNotEmpty()) {
            cameraProvider?.unbind(*dashboardUseCases)
            dashboardUseCases = emptyArray()
        }
    }

    override fun onDestroy() {

        cameraGeneration++

        unbindDashboardCamera()

        liveRecognizer.close()
        photoRecognizer.close()

        super.onDestroy()
    }
}
