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
  --pred "현재_앱=$OUT/pred_after.csv" \
  --keep-decimal --out "$OUT/report.xlsx"
```

`pred_before.csv`는 전체 사진을 분석한 뒤 가이드 안의 텍스트만 고른 결과입니다. `pred_after.csv`는 현재 앱의 가이드 자르기, 대비 보정, 반전, 자리별 신뢰도 및 세 결과 일치 검사를 실행합니다. 두 CSV는 `image,pred`를 기록하며, 현재 앱이 검토 대상으로 분류한 건은 `pred_after.csv`에서 비워둡니다.

다음 변경의 효과를 따로 보려면 이번 `pred_after.csv`를 보관하고 같은 사진·정답으로 새 `RUN`을 만든 뒤, 두 실행의 `pred_after.csv`를 평가 스크립트에 넣으면 됩니다.

## 현장 테스트와 결과 판단

- 같은 미터의 정상, 빛번짐, 뿌연 화면, 초점 흐림, 부분 가림 사진을 모읍니다. 앞자리 0과 소수점이 있는 사진도 포함합니다. 각 자리를 하나씩 가린 사례의 정답은 가리기 전 사진이나 별도 검침 기록에서 확인합니다.
- 정답 CSV는 `image,gt,conditions` 형식입니다. 예를 들어 `glare01.jpg,001234.5,빛번짐`입니다. 앞자리 0을 유지하고, 소수점이 있으면 `--keep-decimal`을 사용합니다.
- 보고서에서 **7자리 완전일치율**, **판독 실패율**, **오판독 자동 확정 건수 및 비율**을 함께 봅니다. 자동 확정값이 정답과 한 자리만 달라도 오판독으로 집계합니다. 기준을 조정할 때 사용한 사진과 최종 검증 사진은 분리합니다.
- 실제 기기를 비행기 모드로 두고 정상 사진과 한 자리가 가려진 사진을 수동·예약 촬영합니다. 의심 건이 원본과 함께 검토 목록에 남고 공식 예약 CSV에는 추가되지 않는지 확인합니다. 사진셋 평가는 OCR만 실행하므로 이 저장 흐름은 별도로 확인해야 합니다.
