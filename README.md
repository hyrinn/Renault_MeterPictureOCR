# MeterOCR (디지털 미터기 OCR 검침 관리 앱)

Android 카메라를 활용해 공장 및 현장의 7자리 디지털 미터기(LCD/LED) 숫자를 실시간으로 인식하고, 검침 기록과 리포트를 체계적으로 관리하는 안드로이드 애플리케이션입니다.

---

## 🚀 주요 구현 기능 (Implemented Features)

1. **실시간 카메라 프리뷰 및 7세그먼트 OCR**
   - **CameraX** 기반 고성능 카메라 미리보기 및 **Google ML Kit Text Recognition**을 활용한 실시간 문자 인식.
   - 핀치 줌(Pinch-to-zoom) 및 빠른 배율 버튼(1x, 2x, 3x)을 지원하여 멀리 있는 미터기도 편리하게 확대 인식 가능.
   - 홈 대시보드에서 스크롤 없이 카메라 화면과 실시간 인식값을 즉시 확인 가능.
2. **미터기 관리 및 에너지/단위 설정**
   - 샵(미터기)별 설치 위치, 에너지 종류(Elec, LNG, Air, Steam, Water 등), 단위(`kWh`, `ton`, `Nm³`, `m³` 등)를 자유롭게 설정 및 변경 가능.
   - 표준 환산계수가 없는 단위 조합 시 사용자 정의 환산계수 입력 지원.
3. **자동 예약 및 수동 촬영**
   - 지정된 시각에 자동으로 미터기를 촬영하고 분석하는 예약 촬영 기능 (`ScheduledCaptureService`).
   - 수동 촬영 및 실시간 미리보기 기능 지원.
4. **검침 기록 관리 및 보정 (관리자 모드)**
   - 인식된 검침값의 상태 관리 (인식 완료, 검토 필요, 수정 완료, 제외).
   - 관리자 모드에서 잘못 인식된 값을 쉽게 보정하고 기록을 관리.
5. **리포트 조회 및 내보내기**
   - 일별, 월별, 연별 검침 리포트 조회.
   - 검침 데이터를 **CSV 및 PDF** 파일로 내보내기(Export) 지원.
6. **개발용 OCR 성능 평가 및 데이터셋 도구 (`tools/`)**
   - 합성 세그먼트 이미지 생성기(`gen_synth.py`) 및 모니터 표시 웹 페이지(`screen_display.html`).
   - 실제 촬영 사진과 정답 매칭(`make_gt_from_sequence.py`), 데이터 누출 방지 셋 분할(`split_dataset.py`).
   - 상세 처리 시간(warmup 제외 중앙값·95%·최댓값), 조건별 정확도, 오답 목록을 생성하는 종합 평가 스크립트(`meter_ocr_eval.py`).

---

## 📈 기대 효과 (Expected Benefits)

- **수작업 검침 오류 및 휴먼 에러 방지**: 육안으로 확인하던 방식을 OCR 자동 인식을 통해 대체하여 데이터 정확도 향상.
- **업무 효율성 극대화**: 현장 검침원이 직접 수기로 장부에 기록하던 과정을 자동화하고 리포트를 엑셀(CSV) 및 PDF로 즉시 추출하여 보고 업무 간소화.
- **오프라인 우선 (Offline-First) 설계**: 지하, 기계실 등 통신이 불안정한 공장 내부에서도 기기 내장 로컬 DB(SQLite)에 안전하게 저장되어 데이터 유실 방지.
- **지속적인 인식률 개선**: 체계적인 OCR 성능 평가 도구를 통해 현장 촬영 조건(빛번짐, 기울임, 어두움 등)별 정확도를 측하고 모델 성능을 지속적으로 모니터링 및 개선 가능.

---

## 📊 시스템 흐름도 (Workflow)

```mermaid
graph TD
    A[현장 미터기 촬영] --> B[CameraX 프리뷰 및 자르기 가이드]
    B --> C[ML Kit Text Recognition OCR 분석]
    C --> D[신뢰도 검증 및 복수 패스 필터링]
    D --> E{자동 확정 여부?}
    E -- 예 --> F[공식 검침 기록으로 확정]
    E -- 아니오 --> G[관리자 검토 및 수동 보정]
    G --> F
    F --> H[기기 내장 SQLite DB (meter_photos.db) 저장]
    H --> I[리포트 조회 및 CSV / PDF 내보내기]
    H --> J[tools/ocr_eval/ 성능 평가 도구로 피드백]
```

---

## 🛠 기술 스택 (Tech Stack)

- **Language**: Kotlin
- **UI Framework**: Jetpack Compose, Material 3
- **Camera**: Android CameraX
- **OCR Engine**: Google ML Kit (Text Recognition)
- **Database & Storage**: Android SQLite (`SQLiteOpenHelper`), SharedPreferences, AtomicFile
- **Evaluation & Tools**: Python, Pandas, Openpyxl, Pytest

---

## 🧪 OCR 평가 도구 사용법
평가 실행 방법 및 상세 절차는 [tools/ocr_eval/README.md](tools/ocr_eval/README.md)를 참고하세요.
