param(
    [Parameter(Mandatory=$true)] [string]$Photos,
    [Parameter(Mandatory=$true)] [string]$Gt,
    [Parameter(Mandatory=$true)] [string]$Dataset,
    [Parameter(Mandatory=$true)] [string]$Run
)

$ErrorActionPreference = "Stop"
$pkg = "com.example.meterpicture"
$out = "$env:TEMP/meterocr-$Run"

# 1. Check device connectivity
$devices = (adb devices | Select-String "\bdevice\b").Count
if ($devices -eq 0) {
    Write-Error "[오류] 연결된 안드로이드 기기가 없습니다. 기기를 연결하거나 ANDROID_SERIAL을 설정하세요."
}
if ($devices -gt 1 -and [string]::IsNullOrEmpty($env:ANDROID_SERIAL)) {
    Write-Error "[오류] 둘 이상의 기기가 연결되어 있습니다. ANDROID_SERIAL 환경 변수를 설정하세요."
}

# 2. Check if run already exists on device
$exists = adb shell run-as $pkg test -d "files/ocr_eval/results/$Run" 2>&1
if ($LASTEXITCODE -eq 0) {
    Write-Error "[오류] 이미 존재하는 run 이름입니다 ($Run). 기존 결과를 덮어쓰지 않습니다."
}

Write-Host "=== 1. Gradle 빌드 및 앱/테스트 설치 ==="
./gradlew.bat :app:installDebug :app:installDebugAndroidTest

Write-Host "=== 2. 평가 사진 세트 푸시 ==="
adb shell run-as $pkg mkdir -p "files/ocr_eval/input/$Dataset"
tar -C $Photos -cf - . | adb exec-in run-as $pkg tar -xf - -C "files/ocr_eval/input/$Dataset"

Write-Host "=== 3. 계측 테스트(Am Instrument) 실행 ==="
adb shell am instrument -w `
  -e class "$pkg.MeterOcrEvaluationTest" `
  -e ocrDataset "$Dataset" -e ocrEval "$Run" `
  "$pkg.test/androidx.test.runner.AndroidJUnitRunner"

Write-Host "=== 4. 결과 파일 가져오기 ==="
New-Item -ItemType Directory -Force -Path $out | Out-Null
adb exec-out run-as $pkg cat "files/ocr_eval/results/$Run/pred_before.csv" > "$out/pred_before.csv"
adb exec-out run-as $pkg cat "files/ocr_eval/results/$Run/pred_after.csv" > "$out/pred_after.csv"
try { adb exec-out run-as $pkg cat "files/ocr_eval/results/$Run/pred_after_detail.csv" > "$out/pred_after_detail.csv" } catch {}
adb exec-out run-as $pkg cat "files/ocr_eval/results/$Run/pred_segment.csv" > "$out/pred_segment.csv"
try { adb exec-out run-as $pkg cat "files/ocr_eval/results/$Run/pred_segment_detail.csv" > "$out/pred_segment_detail.csv" } catch {}
try { adb exec-out run-as $pkg cat "files/ocr_eval/results/$Run/device.txt" > "$out/device.txt" } catch {}

Write-Host "=== 5. 성능 평가 리포트 생성 ==="
python3 tools/ocr_eval/meter_ocr_eval.py `
  --gt $Gt `
  --pred "전체_인식_후_필터=$out/pred_before.csv" `
  --pred "현재_앱=$out/pred_after.csv" `
  --pred "세그먼트_모델=$out/pred_segment.csv" `
  --keep-decimal `
  --detail "$out/pred_after_detail.csv" `
  --out "$out/report.xlsx"

Write-Host "완료! 리포트 경로: $out/report.xlsx"
