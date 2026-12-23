# 7세그먼트 전용 OCR (PARSeq-tiny 파인튜닝)

ML Kit 대신 쓸 수 있는 7세그먼트 전용 모델을 학습하고, 앱용 ONNX로 내보내는 도구입니다.
학습된 모델은 `app/src/main/assets/segment_parseq_tiny.onnx` (약 24MB)에 있습니다.

> [!IMPORTANT]
> 아래 수치는 모두 **합성 이미지** 결과입니다. 실제 미터기 사진으로 확인하기 전에는 앱의 기본 판독을 바꾸지 않습니다.
> 지금은 `MeterOcrEvaluationTest`에서만 ML Kit와 나란히 실행됩니다.

## 모델 선택 근거

- Low 외(2024), [Detecting and recognizing seven segment digits using a deep learning approach](https://doi.org/10.1051/itmconf/20246301007): 비교한 인식 모델 중 PARSeq의 7세그먼트 정확도가 가장 높았습니다.
- Bautista·Atienza(ECCV 2022), [Scene Text Recognition with Permuted Autoregressive Sequence Models](https://arxiv.org/abs/2207.06966): 모델 원 논문. 코드와 가중치는 [baudm/parseq](https://github.com/baudm/parseq) (Apache-2.0).

휴대폰에서 돌릴 수 있도록 약 600만 파라미터인 tiny를 사용했습니다.

## 결과

완전일치율은 소수점까지 모두 맞은 비율입니다. 자동 확정은 7자리이고 모든 글자의 신뢰도가 0.8 이상인 경우입니다.

| 시험셋 | 학습 전 | `gen_synth.py`로만 학습 | 최종 (앱에 넣은 ONNX) | 최종 자동 확정 중 오답 |
|---|---|---|---|---|
| `gen_synth.py` 1,000장 | 4.5% | 95.5% | 95.5% | 964건 중 28건 |
| DSEG 글꼴 + 촬영 왜곡 600장 | 42.3% | 39.0% | 98.2% | 587건 중 6건 |

두 번째 시험셋의 글꼴은 학습에 쓰지 않았습니다. 다만 같은 방식으로 만든 다른 600장에서 아래 소수점 문제를 발견해 학습 데이터를 고쳤으므로, 완전히 독립된 시험은 아닙니다.

### 소수점 문제

`gen_synth.py`는 소수점이 있으면 숫자 간격도 12px 넓힙니다. 이 데이터로만 학습하면 다른 글꼴에서 `5522675`를 `552267.5`로 읽는 오류가 많이 생깁니다.
`gen_varied.py`는 소수점 유무와 상관없이 간격을 정하고 숫자 모양도 다양하게 만들어 이 문제를 줄입니다.

## 실제 사진으로 비교하기

`tools/ocr_eval`의 실행 스크립트가 ML Kit와 이 모델을 같은 사진으로 평가하고, 엑셀에 `세그먼트_모델` 열로 나란히 보여줍니다.

## 다시 학습하기

```bash
cd tools/segment_ocr
pip install -r requirements.txt
mkdir -p work && cd work
git clone --depth 1 https://github.com/baudm/parseq
curl -L -o parseq_tiny.pt https://github.com/baudm/parseq/releases/download/v1.0.0/parseq_tiny-e7a21b54.pt
npm pack dseg && mkdir dseg && tar xzf dseg-*.tgz -C dseg   # 시험용 글꼴 (OFL-1.1)
cd ..

python ../meter_dataset/gen_synth.py --count 8000 --seed 1001 --out work/data/train
python ../meter_dataset/gen_synth.py --count 500  --seed 2002 --out work/data/val
python ../meter_dataset/gen_synth.py --count 1000 --seed 3003 --out work/data/test
python gen_varied.py --count 10000 --seed 11 --out work/data/vtrain
python gen_varied.py --count 500   --seed 22 --out work/data/vval
python make_shift_test.py 888 shift2

python train.py --model parseq --aug 1 --ep 4 --bf 1 --name parseq_aug
python train.py --model parseq --aug 1 --ep 2 --bf 1 --name parseq_final --init parseq_aug.pt --train vtrain,train --val vval,val
python export_onnx.py
python evaluate.py work/segment_parseq_tiny.onnx work/data/shift2/images work/data/shift2/labels.csv work/pred_shift2.csv
```

`make_shift_test.py`는 단위 글자를 그릴 때 DejaVu Sans를 씁니다. Windows에서는 `UNIT_FONT` 환경 변수에 TTF 경로를 지정하세요.
`--bf 1`은 bf16을 지원하는 CPU에서만 빠릅니다. 학습 코드는 CPU로 실행됩니다.
