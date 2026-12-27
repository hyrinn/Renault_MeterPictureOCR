#!/usr/bin/env bash
set -e

PHOTOS="$1"
GT="$2"
DATASET="$3"
RUN="$4"

if [ -z "$PHOTOS" ] || [ -z "$GT" ] || [ -z "$DATASET" ] || [ -z "$RUN" ]; then
    echo "사용법: ./run_eval.sh <사진폴더> <정답CSV> <dataset이름> <run이름>"
    exit 1
fi

ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
if ! command -v adb &> /dev/null; then
    ADB="$HOME/Library/Android/sdk/platform-tools/adb"
fi

# 1. Check device connectivity
DEVICES=$("$ADB" devices | grep -w "device" | wc -l)
if [ "$DEVICES" -eq 0 ]; then
    echo "[오류] 연결된 안드로이드 기기가 없습니다. 기기를 연결하거나 ANDROID_SERIAL을 설정하세요."
    exit 1
elif [ "$DEVICES" -gt 1 ] && [ -z "$ANDROID_SERIAL" ]; then
    echo "[오류] 둘 이상의 기기가 연결되어 있습니다. ANDROID_SERIAL 환경 변수를 설정하세요."
    exit 1
fi

PKG="com.example.meterpicture"
OUT="/tmp/meterocr-$RUN"

# 2. Check if run already exists on device
if "$ADB" shell run-as "$PKG" test -d "files/ocr_eval/results/$RUN" 2>/dev/null; then
    echo "[오류] 이미 존재하는 run 이름입니다 ($RUN). 기존 결과를 덮어쓰지 않습니다."
    exit 1
fi

echo "=== 1. Gradle 빌드 및 앱/테스트 설치 ==="
./gradlew :app:installDebug :app:installDebugAndroidTest

echo "=== 2. 평가 사진 푸시 ==="
"$ADB" shell run-as "$PKG" mkdir -p "files/ocr_eval/input/$DATASET"
tar -C "$PHOTOS" -cf - . | "$ADB" exec-in run-as "$PKG" tar -xf - -C "files/ocr_eval/input/$DATASET"

echo "=== 3. 계측 테스트(Am Instrument) 실행 ==="
"$ADB" shell am instrument -w \
  -e class "$PKG.MeterOcrEvaluationTest" \
  -e ocrDataset "$DATASET" -e ocrEval "$RUN" \
  "$PKG.test/androidx.test.runner.AndroidJUnitRunner"

echo "=== 4. 결과 파일 가져오기 ==="
mkdir -p "$OUT"
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_before.csv" > "$OUT/pred_before.csv"
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_after.csv" > "$OUT/pred_after.csv"
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_after_detail.csv" > "$OUT/pred_after_detail.csv" 2>/dev/null || true
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_segment.csv" > "$OUT/pred_segment.csv"
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_segment_detail.csv" > "$OUT/pred_segment_detail.csv" 2>/dev/null || true
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/device.txt" > "$OUT/device.txt" 2>/dev/null || true

echo "=== 5. 성능 평가 리포트 생성 ==="
python3 tools/ocr_eval/meter_ocr_eval.py \
  --gt "$GT" \
  --pred "전체_인식_후_필터=$OUT/pred_before.csv" \
  --pred "현재_앱=$OUT/pred_after.csv" \
  --pred "세그먼트_모델=$OUT/pred_segment.csv" \
  --keep-decimal \
  --detail "$OUT/pred_after_detail.csv" \
  --out "$OUT/report.xlsx"

echo "완료! 리포트 경로: $OUT/report.xlsx"
