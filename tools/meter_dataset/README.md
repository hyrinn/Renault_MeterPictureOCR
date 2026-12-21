# 7자리 디지털 미터기 OCR 데이터 평가 및 학습 도구

이 폴더(`tools/meter_dataset/`)는 7자리 디지털 미터기 OCR 모델의 학습과 성능 평가를 위한 데이터 생성, 수집, 정제 및 분할 도구를 제공합니다.

> [!IMPORTANT]
> **주의**: 합성 이미지(`gen_synth.py`)는 모델 초기 학습(Pre-training) 용도로만 사용하며, 최종 성능 평가(Evaluation)에는 반드시 실제 촬영된 테스트 데이터를 사용해야 합니다.

---

## 🛠 설치 방법

필요한 패키지를 설치합니다:
```bash
pip install -r requirements.txt
```

---

## 📋 스크립트 사용법 및 실행 예시

### 1. `gen_synth.py` (합성 세그먼트 이미지 생성)
앱의 자르기 영역 비율(가로:세로 약 3.2:1, 기본 768x240)에 맞춰 7세그먼트 미터기 이미지를 합성합니다.
- **실행 예시**:
  ```bash
  python gen_synth.py --count 100 --seed 42 --out out --style mix
  ```
- **주요 옵션**:
  - `--count`: 생성할 이미지 수 (기본 100)
  - `--seed`: 난수 시드 (재현성 보장)
  - `--out`: 출력 디렉토리 (기본 `out`)
  - `--style`: `lcd`, `led`, 또는 `mix`
  - `--decimal-ratio`: 소수점 포함 비율 (기본 0.2)

---

### 2. `screen_display.html` (모니터 표시 및 시퀀스 생성 웹 페이지)
인터넷 연결 없이 브라우저에서 열 수 있는 단일 HTML 파일입니다.
- **사용 방법**:
  1. 브라우저에서 `screen_display.html` 파일을 엽니다.
  2. Seed와 Count를 입력하고 **생성·시작**을 누릅니다.
  3. 스페이스바 또는 방향키로 다음/이전 화면으로 이동하며 실제 기기(스마트폰)로 촬영합니다.
  4. **숫자 목록 저장 (CSV)** 버튼을 눌러 정답 목록(`meter_sequence.csv`)을 다운로드합니다.

---

### 3. `make_gt_from_sequence.py` (촬영 사진에 정답 짝짓기)
촬영한 실제 사진 폴더와 `screen_display.html`에서 받은 CSV를 촬영 시각 순서대로 정렬하여 짝을 맞춥니다.
- **실행 예시**:
  ```bash
  python make_gt_from_sequence.py --photos ./my_captured_photos --csv ./meter_sequence.csv --out matched_labels.csv --conditions "정상;빛번짐"
  ```

---

### 4. `split_dataset.py` (학습·검증·시험 셋 분할)
그룹(촬영 날짜 또는 기기명) 단위로 분할하여 데이터 누출(Data Leakage)을 방지하고 이미지 해시 기반 중복 검사를 수행합니다.
- **실행 예시**:
  ```bash
  python split_dataset.py --csv matched_labels.csv --image-dir ./my_captured_photos --out-dir ./split_out
  ```

---

### 5. `convert_public.py` (공개 데이터 변환)
YOLO 바운딩 박스 형식의 공개 데이터셋을 표준 `image,gt,conditions` CSV 형식으로 변환합니다 (2줄로 된 미터기는 자동 제외).
- **실행 예시**:
  ```bash
  python convert_public.py --image-dir ./public_imgs --label-dir ./public_labels --out public_labels.csv
  ```

---

## 📷 실제 미터기 촬영 가이드 (조건별 최소 30장)

모델의 실제 현장 인식률을 높이려면 다음 가이드에 따라 실제 미터기를 촬영하세요.

1. **촬영 거리 및 각도**: 스마트폰을 미터기 정면에서 약 20~30cm 거리에 두고, 앱의 초점 가이드 영역(`MeterReadingRegion`) 안에 미터기 숫자가 꽉 차도록 맞춥니다.
2. **조건별 수집 (조건당 최소 30장 이상)**:
   - **정상**: 밝고 선명한 조명 아래 정면 촬영
   - **빛번짐 (Specular Highlight)**: 플래시나 주변 조명이 액정에 반사된 상태
   - **어두움 / 흐림**: 조명이 부족하거나 초점이 약간 흐려진 상태
   - **흔들림**: 손떨림이 발생한 상태
   - **기울임**: 상하좌우 ±15도 비스듬하게 촬영한 상태
   - **부분가림 / 잔상**: 먼지, 테이프, 또는 꺼진 세그먼트 잔상이 있는 상태
