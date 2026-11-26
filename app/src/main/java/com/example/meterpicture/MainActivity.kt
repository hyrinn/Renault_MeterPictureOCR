
package com.example.meterpicture

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private var imageCapture: ImageCapture? = null

    private var hasPermission by mutableStateOf(false)
    private var cameraReady by mutableStateOf(false)
    private var isCapturing by mutableStateOf(false)
    private var ocrResult by mutableStateOf("대기 중")
    private var autoRunning by mutableStateOf(false)
    private var nextCapture by mutableStateOf("-")

    private val recognizer by lazy {
        TextRecognition.getClient(
            TextRecognizerOptions.DEFAULT_OPTIONS
        )
    }

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            hasPermission = granted
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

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
            MaterialTheme {
                if (hasPermission) {
                    MeterScreen()
                } else {
                    Button(
                        onClick = {
                            permissionLauncher.launch(
                                Manifest.permission.CAMERA
                            )
                        }
                    ) {
                        Text("카메라 권한 허용")
                    }
                }
            }
        }
    }

    @Composable
    fun MeterScreen() {

        LaunchedEffect(autoRunning, cameraReady) {
            while (autoRunning && cameraReady) {

                val next = Calendar.getInstance()
                val elapsedMillis = next.get(Calendar.MINUTE) * 60_000L +
                    next.get(Calendar.SECOND) * 1_000L + next.get(Calendar.MILLISECOND)
                val waitMillis = 3_600_000L - elapsedMillis
                next.timeInMillis += waitMillis

                nextCapture = SimpleDateFormat("HH:mm", Locale.ROOT).apply {
                    timeZone = next.timeZone
                }.format(next.time)

                delay(waitMillis.milliseconds)

                if (autoRunning && !isCapturing) {
                    takePhoto()
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {

            Text(
                text = "MeterOCR",
                style = MaterialTheme.typography.headlineLarge
            )

            Text("전력 미터기 자동 검침 시스템")

            Spacer(modifier = Modifier.height(16.dp))

            AndroidView(
                factory = { context ->

                    val previewView = PreviewView(context)

                    val cameraProviderFuture =
                        ProcessCameraProvider.getInstance(context)

                    cameraProviderFuture.addListener({

                        val cameraProvider =
                            cameraProviderFuture.get()

                        val preview = Preview.Builder()
                            .build()
                            .also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }

                        val capture = ImageCapture.Builder()
                            .build()

                        try {
                            cameraProvider.unbindAll()

                            cameraProvider.bindToLifecycle(
                                this@MainActivity,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture
                            )

                            imageCapture = capture
                            cameraReady = true

                        } catch (_: Exception) {
                            cameraReady = false
                            ocrResult = "카메라 연결 실패"
                        }

                    }, ContextCompat.getMainExecutor(context))

                    previewView
                },

                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text("OCR 판독 결과")

            Text(
                text = ocrResult,
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                if (autoRunning)
                    "자동 검침 작동 중"
                else
                    "자동 검침 정지 상태"
            )

            Text("다음 촬영: $nextCapture")

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = { takePhoto() },
                enabled = cameraReady && !isCapturing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("사진 촬영 및 OCR 테스트")
            }

            Button(
                onClick = {
                    autoRunning = !autoRunning
                    if (!autoRunning) nextCapture = "-"
                },
                enabled = cameraReady,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (autoRunning)
                        "자동 검침 중지"
                    else
                        "자동 검침 시작"
                )
            }
        }
    }

    private fun takePhoto() {

        val capture = imageCapture ?: return
        if (isCapturing) return

        isCapturing = true

        val imageDir = File(filesDir, "meter_images")
        imageDir.mkdirs()

        val photoFile = File(
            imageDir,
            "meter_${System.currentTimeMillis()}.jpg"
        )

        val output = ImageCapture.OutputFileOptions
            .Builder(photoFile)
            .build()

        capture.takePicture(
            output,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {

                override fun onImageSaved(
                    result: ImageCapture.OutputFileResults
                ) {
                    runOCR(photoFile)
                }

                override fun onError(
                    exception: ImageCaptureException
                ) {
                    ocrResult = "촬영 실패"
                    isCapturing = false
                }
            }
        )
    }

    private fun runOCR(photoFile: File) {

        try {
            val image = InputImage.fromFilePath(
                this,
                android.net.Uri.fromFile(photoFile)
            )

            recognizer.process(image)
                .addOnSuccessListener { result ->

                    val candidates =
                        Regex("""\d+(?:[.,]\d+)?""")
                            .findAll(result.text)
                            .map { it.value }
                            .toList()

                    ocrResult = when {
                        candidates.isEmpty() ->
                            "숫자 인식 실패"

                        candidates.size == 1 ->
                            candidates.first()

                        else ->
                            "확인 필요: " +
                                    candidates.joinToString(" / ")
                    }
                }
                .addOnFailureListener {
                    ocrResult = "OCR 오류"
                }
                .addOnCompleteListener {
                    isCapturing = false
                }

        } catch (_: Exception) {
            ocrResult = "이미지 처리 오류"
            isCapturing = false
        }
    }

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }
}
