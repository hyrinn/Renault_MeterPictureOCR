# Renault_MeterPictureOCR
<br>
Android 카메라로 미터기 숫자를 읽고, 검침 기록을 관리하는 앱입니다.
<br>

## Main Func.
<li>수동, 자동 예약 촬영과 가이드 영역 OCR</li>
<li>미터기별 에너지 종류, 단위, 촬영 일정 설정</li>
<li>원본 사진과 OCR 결과 조회, 관리자 검침값 보정 및 관리 기능</li>
<li>일별, 월별, 연별 리포트 조회 및 PDF,CSV 파일 생성</li>

## WorkFlow
<img width="1197" height="636" alt="image" src="https://github.com/user-attachments/assets/cef67b47-a73d-40fa-8b06-b01146905ea9" />

검침 기록과 사진은 기기에 저장됩니다.

## OCR 평가 지표

완전일치율, 자릿수 정확도, 문자 오류율(CER), 미판독률, 촬영 조건별 정확도를 집계합니다. [평가 실행 방법](tools/ocr_eval/README.md)

## 고도화 계획

- 미터기별 인식 영역과 자릿수 검증으로 OCR 정확도 개선
- 연속 검침값의 차이로 실제 사용량 계산
- 기록·사진 백업 및 여러 기기 간 동기화
- 전날 검침 리포트를 지정된 수신자에게 매일 자동 발송

## 기술 스택

Kotlin · Jetpack Compose · CameraX · ML Kit · SQLite
