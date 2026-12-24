# MeterOCR (디지털 미터기 OCR 검침 관리 앱)
<br>
Android 카메라로 미터기 숫자를 인식하고, 검침 기록을 관리하는 앱입니다.
<br>

## ✨ 주요 기능 (Main Features)
- **실시간 OCR & 줌**: 7세그먼트 미터기 인식, 핀치 줌 및 1x/2x/3x 배율 지원
- **미터기 & 단위 설정**: 샵별 에너지 종류 및 단위(`kWh`, `ton`, `Nm³` 등) 자유 설정
- **자동·수동 촬영**: 예약 시각 자동 촬영 및 수동 촬영 지원
- **검침 기록 관리**: 관리자 모드를 통한 인식값 보정 및 상태 관리
- **리포트 및 내보내기**: 일/월/연별 리포트 조회 및 CSV·PDF 파일 생성
- **OCR 성능 평가 도구**: 실제 촬영 데이터와 합성 데이터를 통한 인식률 평가 도구 제공 (`tools/ocr_eval/`)

## 💡 기대 효과 (Expected Benefits)
- **오류 방지**: 수작업 기록의 휴먼 에러 방지 및 데이터 정확도 향상
- **업무 효율화**: 검침 보고 자동화 및 엑셀(CSV)·PDF 즉시 추출
- **오프라인 우선**: 통신이 안 되는 지하·기계실에서도 로컬 DB(SQLite)로 완벽 작동
- **성능 개선**: 조건별(빛번짐, 어두움 등) 평가 지표로 OCR 정확도 지속 개선

## 🔄 워크플로우 (WorkFlow)
<img width="1197" height="636" alt="image" src="https://github.com/user-attachments/assets/cef67b47-a73d-40fa-8b06-b01146905ea9" />

> 검침 기록과 사진은 기기 내부 로컬 DB(SQLite)에 안전하게 저장됩니다.

## 🛠 기술 스택 (Tech Stack)
Kotlin · Jetpack Compose · CameraX · ML Kit · SQLite
