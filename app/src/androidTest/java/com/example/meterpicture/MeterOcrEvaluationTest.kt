package com.example.meterpicture

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeterOcrEvaluationTest {
    @Test
    fun savePredictionsForSamePhotos() {
        val arguments = InstrumentationRegistry.getArguments()
        val runId = arguments.getString("ocrEval")
        assumeTrue("실행 인자 ocrEval을 지정하면 평가를 실행합니다.", runId != null)
        val dataset = requireNotNull(arguments.getString("ocrDataset")) { "ocrDataset을 지정하세요." }
        val run = requireNotNull(runId)
        require(run.matches(identifier) && dataset.matches(identifier)) {
            "ocrEval과 ocrDataset에는 영문, 숫자, 밑줄, 하이픈만 사용할 수 있습니다."
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.filesDir, "ocr_eval")
        val input = File(root, "input/$dataset")
        val photos = input.listFiles { photo ->
            photo.isFile && photo.extension.lowercase(Locale.ROOT) in imageExtensions
        }.orEmpty().sortedBy { it.name }
        check(photos.isNotEmpty()) { "$input 에 평가 사진(JPG, JPEG 또는 PNG)을 먼저 넣으세요." }

        val outputRoot = File(root, "results")
        check(outputRoot.isDirectory || outputRoot.mkdirs()) { "평가 결과 폴더를 만들 수 없습니다." }
        val output = File(outputRoot, run)
        check(!output.exists()) { "같은 실행 이름이 이미 있습니다. 새 ocrEval 이름을 지정하세요." }
        val staging = File(outputRoot, "pending-${java.util.UUID.randomUUID()}")
        check(staging.mkdir()) { "임시 결과 폴더를 만들 수 없습니다." }

        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionName = packageInfo.versionName ?: "unknown"
            val deviceText = buildString {
                appendLine("Model: ${android.os.Build.MODEL}")
                appendLine("Android Version: ${android.os.Build.VERSION.RELEASE}")
                appendLine("Supported ABIs: ${android.os.Build.SUPPORTED_ABIS.joinToString(", ")}")
                appendLine("Timestamp: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())}")
                appendLine("App Version: $versionName")
                appendLine("ML Kit Text Recognition: 16.0.1")
            }
            File(staging, "device.txt").writeText(deviceText, Charsets.UTF_8)
        } catch (_: Exception) {}

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val segmentModel = loadSegmentMeterModel(context)
        try {
            File(staging, "pred_before.csv").bufferedWriter(Charsets.UTF_8).use { before ->
                File(staging, "pred_after.csv").bufferedWriter(Charsets.UTF_8).use { after ->
                    File(staging, "pred_after_detail.csv").bufferedWriter(Charsets.UTF_8).use { detail ->
                        before.write("image,pred\n")
                        after.write("image,pred\n")
                        detail.write("image,pred,candidate,review_reason,elapsed_ms,warmup,raw_text\n")

                        photos.forEachIndexed { index, photo ->
                            val full = InputImage.fromFilePath(context, Uri.fromFile(photo))
                            val swapsAxes = full.rotationDegrees == 90 || full.rotationDegrees == 270
                            val width = if (swapsAxes) full.height else full.width
                            val height = if (swapsAxes) full.width else full.height
                            val wholePhoto = Tasks.await(recognizer.process(full), 30, TimeUnit.SECONDS)
                            before.write(csvRow(photo.name, extractNumber(wholePhoto.textInMeterRegion(width, height))))

                            val startTime = System.currentTimeMillis()
                            val reading = runBlocking { readMeterPhoto(photo, recognizer) }
                            val elapsed = System.currentTimeMillis() - startTime
                            val warmup = (index == 0)

                            val confirmed = reading.value.takeIf { reading.reviewReason == null }.orEmpty()
                            after.write(csvRow(photo.name, confirmed))

                            val candidate = extractCandidate(reading.rawText)
                            detail.write(csvRowDetail(
                                photo.name,
                                confirmed,
                                candidate,
                                reading.reviewReason.orEmpty(),
                                elapsed,
                                warmup,
                                reading.rawText
                            ))
                        }
                    }
                }
            }
            writeSegmentPredictions(photos, segmentModel, staging)
            check(staging.renameTo(output)) { "완성된 평가 CSV 폴더를 저장할 수 없습니다." }
        } finally {
            try {
                recognizer.close()
                segmentModel.close()
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        }
    }

    private fun writeSegmentPredictions(photos: List<File>, model: SegmentMeterModel, staging: File) {
        File(staging, "pred_segment.csv").bufferedWriter(Charsets.UTF_8).use { predictions ->
            File(staging, "pred_segment_detail.csv").bufferedWriter(Charsets.UTF_8).use { detail ->
                predictions.write("image,pred\n")
                detail.write("image,pred,candidate,review_reason,elapsed_ms,warmup,raw_text\n")
                photos.forEachIndexed { index, photo ->
                    val startTime = System.currentTimeMillis()
                    val reading = runBlocking { readMeterPhotoWithSegmentModel(photo, model) }
                    val elapsed = System.currentTimeMillis() - startTime
                    val confirmed = reading.value.takeIf { reading.reviewReason == null }.orEmpty()
                    predictions.write(csvRow(photo.name, confirmed))
                    detail.write(csvRowDetail(
                        photo.name,
                        confirmed,
                        extractCandidate(reading.rawText),
                        reading.reviewReason.orEmpty(),
                        elapsed,
                        index == 0,
                        reading.rawText
                    ))
                }
            }
        }
    }

    private companion object {
        val identifier = Regex("[A-Za-z0-9_-]+")
        val imageExtensions = setOf("jpg", "jpeg", "png")
    }
}
