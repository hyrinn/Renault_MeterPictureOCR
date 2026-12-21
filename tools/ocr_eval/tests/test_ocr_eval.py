import os
import pytest
import pandas as pd
import sys

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))
from meter_ocr_eval import normalize, score_rows, summarize, process_detail, by_condition, by_source

@pytest.fixture
def sample_data():
    base_dir = os.path.dirname(__file__)
    gt = pd.read_csv(os.path.join(base_dir, "gt_sample.csv"), dtype=str)
    pred1 = pd.read_csv(os.path.join(base_dir, "pred_sample1.csv"), dtype=str)
    pred2 = pd.read_csv(os.path.join(base_dir, "pred_sample2.csv"), dtype=str)
    return gt, pred1, pred2

def test_normalize_leading_zeros():
    # Leading zeros should be preserved when ignore_leading_zeros=False
    assert normalize("0012345", keep_decimal=False, strip_zeros=False) == "0012345"
    assert normalize("12345", keep_decimal=False, strip_zeros=False) == "12345"
    assert "0012345" != "12345"

def test_normalize_decimal():
    assert normalize("01234.5", keep_decimal=True, strip_zeros=False) == "01234.5"
    assert normalize("01234.5", keep_decimal=False, strip_zeros=False) == "012345"

def test_score_rows_and_summarize(sample_data):
    gt, pred1, _ = sample_data
    class Args:
        keep_decimal = True
        ignore_leading_zeros = False
        large_err = 10

    scored = score_rows(gt, pred1, Args())
    # img1: exact match (0012345 == 0012345)
    # img2: pred 1234.5 vs gt 01234.5 (mismatch due to leading zero / decimal formatting)
    # img3: pred 0009875 vs gt 0009876 (1 digit wrong, auto-confirmed incorrect)
    assert scored.loc[scored["image"] == "img1.jpg", "exact"].values[0] == True
    assert scored.loc[scored["image"] == "img3.jpg", "wrong_auto"].values[0] == True

    summary = summarize(scored, Args())
    assert summary["이미지 수"] == 3
    assert summary["자동 확정 건수"] == 3
    assert summary["자동 확정 중 오답 건수 (가장 중요)"] == 2

def test_process_detail():
    base_dir = os.path.dirname(__file__)
    detail_path = os.path.join(base_dir, "detail_sample.csv")
    with open(detail_path, "w", encoding="utf-8") as f:
        f.write("image,elapsed_ms,warmup\n")
        f.write("img1.jpg,25000,true\n")
        f.write("img2.jpg,3000,false\n")
        f.write("img3.jpg,5000,false\n")

    stats = process_detail(detail_path)
    assert stats["처리시간_중앙값_ms"] == 4000.0
    assert stats["처리시간_최댓값_ms"] == 5000.0
    assert stats["20초초과_건수"] == 0

def test_by_source(sample_data):
    gt, pred1, _ = sample_data
    class Args:
        keep_decimal = True
        ignore_leading_zeros = False
        large_err = 10

    scored = score_rows(gt, pred1, Args())
    source_df = pd.DataFrame({
        "image": ["img1.jpg", "img2.jpg", "img3.jpg"],
        "source": ["screen", "device", "field"]
    })
    res = by_source(scored, source_df)
    assert "screen" in res.index
    assert res.loc["screen", "이미지수"] == 1
