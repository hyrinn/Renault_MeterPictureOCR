# MeterOCR 판독 성능 평가 가이드

이 도구는 같은 사진의 정답과 판독 결과를 비교해 완전일치율, 자릿수 정확도, CER, 미판독률, 조건별 정확도, 처리 시간 통계 등을 Excel로 정리합니다.

---

## 🚀 자동 실행 스크립트 사용법

기기가 연결된 상태에서 아래 스크립트를 실행하면 빌드, 테스트 설치, 사진 전송, OCR 평가 실행, 결과 수집 및 엑셀 리포트 생성이 자동으로 진행됩니다.

- **macOS / Linux**:
  ```bash
  ./tools/ocr_eval/run_eval.sh /path/to/photos /path/to/gt.csv set01 run01
  ```
- **Windows (PowerShell)**:
  ```powershell
  .\tools\ocr_eval\run_eval.ps1 -Photos "C:\photos" -Gt "C:\gt.csv" -Dataset "set01" -Run "run01"
  ```

---

## ✅ 단계별 실행 및 검증 체크리스트 (기기 연결 시)

기기를 연결하고 실행할 때 각 단계별로 아래 사항을 확인하세요:

1. **기기 연결 확인**:
   - [ ] `adb devices` 명령으로 기기가 1대만 정상 연결되어 있는지 확인합니다. (여러 대일 경우 `ANDROID_SERIAL` 환경 변수 지정)
2. **앱 설치 및 빌드**:
   - [ ] `./gradlew :app:installDebug :app:installDebugAndroidTest`가 오류 없이 성공하는지 확인합니다.
3. **사진 전송**:
   - [ ] `files/ocr_eval/input/<dataset>/` 경로에 사진들이 정상적으로 푸시되었는지 확인합니다.
4. **계측 테스트 실행**:
   - [ ] `am instrument` 명령이 완료될 때까지 대기하고, `results/<run>/` 폴더에 `pred_before.csv`, `pred_after.csv`, `pred_after_detail.csv`, `device.txt`가 생성되는지 확인합니다.
5. **보고서 생성**:
   - [ ] `meter_ocr_eval.py`가 정상 실행되어 요약, 조건별, 오류목록, 처리 시간 통계 등이 포함된 엑셀(`report.xlsx`)이 출력되는지 확인합니다.

---

## 🧪 테스트 실행 (Python Pytest)
평가 스크립트의 로직(앞자리 0 유지, 소수점 비교, 시간 통계 등)은 pytest로 검증할 수 있습니다:
```bash
python -m pytest tools/ocr_eval/tests
```
