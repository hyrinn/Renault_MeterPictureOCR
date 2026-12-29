package com.example.meterpicture

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.UseCaseGroup
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal data class ScheduledCaptureResult(
    val message: String,
    val photo: File? = null,
    val value: String = "--",
    val savedAt: ZonedDateTime? = null,
    val officialAt: ZonedDateTime? = null,
    val failed: Boolean = false,
    val retryNeeded: Boolean = false
)

internal data class ScheduledCaptureState(
    val running: Boolean = false,
    val capturing: Boolean = false,
    val next: ZonedDateTime? = null,
    val completed: Int = 0,
    val result: ScheduledCaptureResult? = null
)

internal class ScheduledCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val executor by lazy { ContextCompat.getMainExecutor(this) }
    private val preferences by lazy { getSharedPreferences("MainActivity", MODE_PRIVATE) }
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var nextSlot: ZonedDateTime? = null
    private var captureJob: Job? = null
    private var stopping = false
    private var registered = false

    private val alarmIntent by lazy {
        PendingIntent.getBroadcast(
            this, 0, Intent(ACTION_CAPTURE).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE
        )
    }

    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "selected_meter_id" -> if (MeterProfiles.load(preferences).selected == null) requestStop()
            "capture_times", "capture_window", "capture_from", "capture_through" -> refreshSchedule()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_CAPTURE -> captureDueSlot()
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> refreshSchedule()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            if (!intent.getBooleanExtra(KEEP_AUTO_CAPTURE_ENABLED, false)) {
                preferences.edit().putBoolean(AUTO_CAPTURE_ENABLED, false).apply()
            }
            requestStop()
            return START_NOT_STICKY
        }
        if (registered && !stopping) return START_STICKY
        if (!preferences.getBoolean(AUTO_CAPTURE_ENABLED, true)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (MeterProfiles.load(preferences).selected == null) {
            failAndStop("자동 검침할 미터기를 선택하세요.")
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ||
            !canSchedule(this)
        ) {
            failAndStop("자동 검침에는 카메라와 알람 권한이 필요합니다.")
            return START_NOT_STICKY
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                notifications.createNotificationChannel(
                    NotificationChannel(CHANNEL, "자동 검침", NotificationManager.IMPORTANCE_LOW)
                )
            }
            val initialNotification = notification(null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, initialNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            } else {
                startForeground(NOTIFICATION_ID, initialNotification)
            }
            if (!registered) {
                ContextCompat.registerReceiver(this, receiver, IntentFilter().apply {
                    addAction(ACTION_CAPTURE)
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                }, ContextCompat.RECEIVER_NOT_EXPORTED)
                preferences.registerOnSharedPreferenceChangeListener(settingsListener)
                registered = true
            }
            stopping = false
            mutableState.update { it.copy(running = true) }
            refreshSchedule()
        } catch (e: RuntimeException) {
            failAndStop("자동 검침을 시작하지 못했습니다: ${e.localizedMessage.orEmpty()}")
            return START_NOT_STICKY
        }
        return if (stopping) START_NOT_STICKY else START_STICKY
    }

    private fun refreshSchedule(stopIfEmpty: Boolean = true) {
        if (stopping || !registered) return
        try {
            alarms.cancel(alarmIntent)
            nextSlot = MeterSettings.load(preferences).nextCapture(ZonedDateTime.now())
            val next = nextSlot
            if (next != null) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), alarmIntent)
                notifications.notify(NOTIFICATION_ID, notification(next))
            }
            mutableState.update { it.copy(next = next) }
            if (next == null && stopIfEmpty) requestStop()
        } catch (e: SecurityException) {
            failAndStop("예약 알람을 설정하지 못했습니다. 알람 권한을 확인하세요.")
        }
    }

    private fun captureDueSlot() {
        val slot = nextSlot ?: return
        val now = ZonedDateTime.now()
        if (now.isBefore(slot) || stopping) return
        val meter = MeterProfiles.load(preferences).selected ?: return requestStop()

        refreshSchedule(stopIfEmpty = false)
        if (stopping) return
        if (captureJob?.isActive == true) {
            publish(ScheduledCaptureResult("정기 검침 누락: 이전 촬영 진행 중", failed = true))
            if (nextSlot == null) requestStop()
            return
        }

        val wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:scheduled-meter-capture")
        wakeLock.acquire(125_000L)
        captureJob = scope.launch {
            mutableState.update { it.copy(capturing = true) }
            try {
                val first = capture(slot, meter)
                publish(first)
                if (first.retryNeeded && !stopping) {
                    delay(3_000L)
                    if (!stopping) publish(capture(slot, meter, retry = true))
                }
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                mutableState.update { it.copy(capturing = false) }
                if (stopping || nextSlot == null) stopSelf()
            }
        }
    }

    private suspend fun capture(slot: ZonedDateTime, meter: MeterProfile, retry: Boolean = false): ScheduledCaptureResult {
        val captureLabel = if (retry) "예외 재촬영" else "정기 촬영"
        val officialSlot = slot.takeUnless { retry }
        val captured = try {
            val previewCapture = previewCamera?.invoke()
            if (previewCapture != null) capturePhoto(previewCapture, officialSlot)
            else captureInBackground(officialSlot)
        } catch (_: TimeoutCancellationException) {
            return ScheduledCaptureResult("$captureLabel 시간 초과", failed = true, retryNeeded = !retry)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            return ScheduledCaptureResult("$captureLabel 실패: ${failure.localizedMessage.orEmpty()}",
                failed = true, retryNeeded = !retry)
        }
        val (photo, requestedAt, savedAt) = captured

        val record = MeterPhotoRecord(
            path = photo.relativeTo(filesDir).invariantSeparatorsPath,
            name = meter.name,
            location = meter.location,
            meterId = meter.id,
            energy = meter.energy,
            unit = meter.unit,
            type = if (retry) SCHEDULED_RETRY_TYPE else "SCHEDULED",
            requestedAt = requestedAt.toOffsetDateTime().toString(),
            savedAt = savedAt.toOffsetDateTime().toString(),
            scheduledAt = slot.toOffsetDateTime().toString()
        )
        val reading = try {
            withTimeout(20_000L) { readPhoto(photo) }
        } catch (e: TimeoutCancellationException) {
            return saveResult(record, photo, savedAt, error = "OCR 분석 시간 초과", retryNeeded = !retry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return saveResult(record, photo, savedAt, error = "OCR 분석 실패: ${e.localizedMessage.orEmpty()}", retryNeeded = !retry)
        }

        val recognized = record.copy(value = meter.convertReading(reading.value), rawText = reading.rawText)
        val error = reading.reviewReason ?: if (!retry && Duration.between(slot, savedAt).toMillis() !in 0L..30_000L) {
            "예약 시간 초과: 공식 기록 제외"
        } else {
            null
        }
        return saveResult(recognized, photo, savedAt, error, officialSlot, requestedAt, retryNeeded = !retry && error != null)
    }

    private data class CapturedPhoto(val photo: File, val requestedAt: ZonedDateTime, val savedAt: ZonedDateTime)

    private suspend fun captureInBackground(slot: ZonedDateTime?): CapturedPhoto {
        val provider = withTimeout(5_000L) { cameraProvider() }
        val selector = if (preferences.getBoolean("use_front_camera", false)) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        check(provider.hasCamera(selector)) { "선택한 카메라를 찾을 수 없습니다." }

        val owner = PhotoLifecycle()
        val rotation = getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val capture = ImageCapture.Builder()
            .setTargetRotation(rotation)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        try {
            provider.bindToLifecycle(
                owner, selector,
                UseCaseGroup.Builder().setViewPort(meterViewPort(rotation)).addUseCase(capture).build()
            )
            owner.registry.currentState = Lifecycle.State.STARTED
            return capturePhoto(capture, slot)
        } finally {
            provider.unbind(capture)
            owner.registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private suspend fun capturePhoto(capture: ImageCapture, slot: ZonedDateTime?): CapturedPhoto {
        val requestedAt = ZonedDateTime.now()
        check(slot == null || Duration.between(slot, requestedAt).toMillis() in 0L until REQUEST_LIMIT_MS) {
            "예약 시간 안에 카메라가 준비되지 않았습니다."
        }
        val directory = if (slot == null) "scheduled_retry_images" else "scheduled_images"
        val photo = withContext(Dispatchers.IO) { meterPhotoFile(filesDir, directory, requestedAt) }
        withTimeout(30_000L) { takePhoto(capture, photo) }
        return CapturedPhoto(photo, requestedAt, ZonedDateTime.now())
    }

    private suspend fun saveResult(
        record: MeterPhotoRecord,
        photo: File,
        savedAt: ZonedDateTime,
        error: String?,
        slot: ZonedDateTime? = null,
        requestedAt: ZonedDateTime? = null,
        retryNeeded: Boolean = false
    ): ScheduledCaptureResult = withContext(meterDatabaseDispatcher) {
        var problem = error
        var officialAt: ZonedDateTime? = null
        var duplicate = false
        if (problem == null && slot != null && requestedAt != null) {
            try {
                val meterLabel = listOf(record.name, record.energy.orEmpty(), record.unit.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" · ")
                val meterId = record.meterId.takeIf { !record.energy.isNullOrBlank() }
                if (saveOfficialRecord(filesDir, meterLabel, record.value, slot, requestedAt, savedAt, photo, meterId)) {
                    officialAt = slot
                } else {
                    duplicate = true
                }
            } catch (e: Exception) {
                problem = "공식 기록 저장 실패: ${e.localizedMessage.orEmpty()}"
            }
        }
        val retry = record.type == SCHEDULED_RETRY_TYPE
        val reviewStatus = if (problem == null && !retry) ReviewStatus.OK else ReviewStatus.NEEDS_REVIEW
        try {
            MeterPhotoDatabase(this@ScheduledCaptureService).use {
                it.add(record.copy(status = reviewStatus, note = problem ?: if (retry) "예외 재촬영 · 관리자 확인 대기" else ""))
            }
        } catch (e: android.database.SQLException) {
            problem = "사진 기록을 데이터베이스에 저장하지 못했습니다."
        }
        ScheduledCaptureResult(
            message = problem ?: when {
                retry -> "예외 재촬영을 저장했습니다. 관리자에서 확인하세요."
                duplicate -> "이미 등록된 정기 검침입니다."
                else -> "정기 검침 데이터 저장 완료"
            },
            photo = photo,
            value = record.value.ifBlank { "--" },
            savedAt = savedAt,
            officialAt = officialAt,
            failed = problem != null,
            retryNeeded = retryNeeded
        )
    }

    private suspend fun cameraProvider(): ProcessCameraProvider = suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({ continuation.resumeWith(runCatching { future.get() }) }, executor)
    }

    private suspend fun takePhoto(capture: ImageCapture, photo: File) =
        suspendCancellableCoroutine { continuation ->
            capture.takePicture(
                ImageCapture.OutputFileOptions.Builder(photo).build(), executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) = continuation.resume(Unit)
                    override fun onError(exception: ImageCaptureException) = continuation.resumeWithException(exception)
                }
            )
        }

    private suspend fun readPhoto(photo: File): MeterPhotoReading {
        val model = runCatching { loadSegmentMeterModel(this) }.getOrNull()
        val modelLabel = if (model != null) "분석 모델: 7세그먼트 전용 AI (PARSeq-tiny)" else "분석 모델: Google ML Kit"
        val reading = if (model != null) {
            model.use { readMeterPhotoWithSegmentModel(photo, it) }
        } else {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                readMeterPhoto(photo, recognizer)
            } finally {
                recognizer.close()
            }
        }
        val reviewReason = reading.reviewReason
        val fullNote = listOfNotNull(reviewReason?.takeIf { it.isNotBlank() }, modelLabel).joinToString(" | ")
        return reading.copy(reviewReason = fullNote.takeIf { it.isNotBlank() })
    }

    private fun notification(next: ZonedDateTime?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ScheduledCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("미터기 자동 검침 실행 중")
            .setContentText(next?.format(NOTIFICATION_TIME)?.let { "다음 촬영 $it" } ?: "촬영 일정 확인 중")
            .setContentIntent(open)
            .addAction(0, "중지", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun publish(result: ScheduledCaptureResult) {
        mutableState.update { it.copy(completed = it.completed + 1, result = result) }
    }

    private fun failAndStop(message: String) {
        publish(ScheduledCaptureResult(message, failed = true))
        requestStop()
    }

    private fun requestStop() {
        stopping = true
        nextSlot = null
        alarms.cancel(alarmIntent)
        mutableState.update { it.copy(running = false, next = null) }
        if (captureJob?.isActive != true) stopSelf()
    }

    override fun onDestroy() {
        if (registered) {
            unregisterReceiver(receiver)
            preferences.unregisterOnSharedPreferenceChangeListener(settingsListener)
        }
        alarms.cancel(alarmIntent)
        scope.cancel()
        mutableState.update { it.copy(running = false, next = null, capturing = false) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private class PhotoLifecycle : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
        override val lifecycle: Lifecycle get() = registry
    }

    companion object {
        const val AUTO_CAPTURE_ENABLED = "auto_capture_enabled"
        const val KEEP_AUTO_CAPTURE_ENABLED = "keep_auto_capture_enabled"
        const val ACTION_STOP = "com.example.meterpicture.STOP_SCHEDULED_CAPTURE"
        private const val ACTION_CAPTURE = "com.example.meterpicture.SCHEDULED_CAPTURE"
        private const val CHANNEL = "scheduled_meter_capture"
        private const val NOTIFICATION_ID = 104
        private const val REQUEST_LIMIT_MS = 5_000L
        private val NOTIFICATION_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm")
        private val mutableState = MutableStateFlow(ScheduledCaptureState())
        val state = mutableState.asStateFlow()

        // The resumed dashboard and the service both access this on the main thread.
        private var previewOwner: Any? = null
        private var previewCamera: (() -> ImageCapture?)? = null

        fun attachPreviewCamera(owner: Any, camera: () -> ImageCapture?) {
            previewOwner = owner
            previewCamera = camera
        }

        fun detachPreviewCamera(owner: Any) {
            if (previewOwner !== owner) return
            previewOwner = null
            previewCamera = null
        }

        fun canSchedule(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }
}
