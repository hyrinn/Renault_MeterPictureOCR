# MeterOCR 판독 성능 평가

이 도구는 같은 사진의 정답과 판독 결과를 비교해 완전일치율, 자릿수 정확도, CER, 미판독률, 조건별 정확도 등을 Excel로 정리합니다. 앱의 일반 검침 기록과 별도로 실행하는 개발용 테스트입니다.

## 실제 사진으로 Android OCR 실행

평가를 처음 실행한다면 `python3 -m pip install pandas openpyxl`로 Python 패키지를 설치합니다.

1. 같은 원본 사진을 한 폴더에 모읍니다. 사진 이름은 정답 CSV의 `image`와 정확히 일치해야 합니다. `gt`에는 사람이 확인한 정답을 넣고, 필요하면 `conditions`에 반사·저조도 같은 조건을 추가합니다.
2. Android 기기나 에뮬레이터를 하나 연결합니다. 여러 기기가 연결돼 있다면 `ANDROID_SERIAL`로 테스트 기기를 지정하세요.
3. 아래 명령의 `PHOTOS`와 `GT`를 실제 경로로 바꾼 뒤 프로젝트 루트에서 실행합니다. 사진 세트를 바꿀 때는 새 `DATASET` 이름을 사용하세요.

```bash
PHOTOS=/path/to/photos
GT=/path/to/gt.csv
DATASET=set01
RUN=run01
OUT="/tmp/meterocr-$RUN"
PKG=com.example.meterpicture
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"

bash gradlew :app:installDebug :app:installDebugAndroidTest

"$ADB" shell run-as "$PKG" mkdir -p "files/ocr_eval/input/$DATASET"
tar -C "$PHOTOS" -cf - . | "$ADB" exec-in run-as "$PKG" tar -xf - -C "files/ocr_eval/input/$DATASET"

"$ADB" shell am instrument -w \
  -e class "$PKG.MeterOcrEvaluationTest" \
  -e ocrDataset "$DATASET" -e ocrEval "$RUN" \
  "$PKG.test/androidx.test.runner.AndroidJUnitRunner"

mkdir -p "$OUT"
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_before.csv" > "$OUT/pred_before.csv"
"$ADB" exec-out run-as "$PKG" cat "files/ocr_eval/results/$RUN/pred_after.csv" > "$OUT/pred_after.csv"

python3 tools/ocr_eval/meter_ocr_eval.py \
  --gt "$GT" --pred "전체_인식_후_필터=$OUT/pred_before.csv" \
  --pred "가이드_먼저_자르기=$OUT/pred_after.csv" \
  --keep-decimal --out "$OUT/report.xlsx"
```

`pred_before.csv`는 전체 사진을 분석한 뒤 가이드 안의 텍스트만 고른 결과입니다. `pred_after.csv`는 현재 앱과 같은 EXIF 보정·가이드 자르기·OCR·숫자 추출 경로를 사용합니다. 두 CSV는 `image,pred`를 기록하고, 숫자를 찾지 못하면 `pred`를 비워둡니다.

다음 변경의 효과를 따로 보려면 이번 `pred_after.csv`를 보관하고 같은 사진·정답으로 새 `RUN`을 만든 뒤, 두 실행의 `pred_after.csv`를 평가 스크립트에 넣으면 됩니다.
