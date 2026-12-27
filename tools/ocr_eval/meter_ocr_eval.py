#!/usr/bin/env python3
"""
계량기(미터기) OCR 판독 성능 평가 스크립트

정답 CSV와 하나 이상의 OCR 판독 결과 CSV를 받아
판독 정확도, 자릿수 정확도, 값 오차, 조건별 정확도, 신뢰도별 자동처리율 등을 계산하고
개선 전후 비교 엑셀 리포트를 만듭니다.

사용 예:
  python meter_ocr_eval.py --gt gt.csv --pred 기존=pred_before.csv --pred 개선=pred_after.csv --out report.xlsx --detail pred_after_detail.csv --source source.csv
"""
import argparse
import re
import sys
import pandas as pd
from openpyxl.utils import get_column_letter

BOX = ["x1", "y1", "x2", "y2"]


def normalize(v, keep_decimal: bool, strip_zeros: bool) -> str:
    if v is None or (isinstance(v, float) and pd.isna(v)):
        return ""
    s = str(v).strip()
    # MeterPhotoOcr accepts either decimal separator; never erase it during exact-match scoring.
    if keep_decimal:
        s = s.replace(",", ".")
    s = re.sub(r"[^0-9.]" if keep_decimal else r"[^0-9]", "", s)
    if strip_zeros:
        s = s.lstrip("0") or ("0" if s else "")
    return s


def levenshtein(a: str, b: str) -> int:
    if a == b:
        return 0
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def to_num(s: str):
    try:
        return float(s) if s not in ("", ".") else None
    except ValueError:
        return None


def read_csv(path):
    for enc in ("utf-8-sig", "cp949"):
        try:
            return pd.read_csv(path, dtype=str, encoding=enc)
        except UnicodeDecodeError:
            continue
    sys.exit(f"CSV 인코딩을 읽을 수 없습니다: {path}")


def score_rows(gt: pd.DataFrame, pred: pd.DataFrame, args) -> pd.DataFrame:
    df = gt.merge(pred, on="image", how="left", suffixes=("", "_pred"))
    rows = []
    for _, r in df.iterrows():
        g = normalize(r["gt"], args.keep_decimal, args.ignore_leading_zeros)
        p = normalize(r.get("pred"), args.keep_decimal, args.ignore_leading_zeros)
        dist = levenshtein(g, p)
        if len(g) == len(p) and g:
            digit_ok = sum(a == b for a, b in zip(g, p))
        else:
            digit_ok = max(0, len(g) - dist)
        gn, pn = to_num(g), to_num(p)
        abs_err = abs(gn - pn) if gn is not None and pn is not None else None

        row = {
            "image": r["image"],
            "conditions": r.get("conditions", "") if isinstance(r.get("conditions", ""), str) else "",
            "gt": g,
            "pred": p,
            "no_read": p == "",
            "exact": bool(p) and g == p,
            "wrong_auto": bool(p) and g != p,
            "digits_total": len(g),
            "digits_ok": digit_ok,
            "edit_dist": dist,
            "abs_err": abs_err,
            "large_err": abs_err is not None and abs_err > args.large_err,
        }
        if "confidence" in df.columns:
            row["confidence"] = pd.to_numeric(r.get("confidence"), errors="coerce")
        if "prev" in df.columns:
            pv = to_num(normalize(r.get("prev"), args.keep_decimal, False))
            row["backward"] = pv is not None and pn is not None and pn < pv
        rows.append(row)
    return pd.DataFrame(rows)


def summarize(s: pd.DataFrame, args) -> dict:
    n = len(s)
    if n == 0:
        return {"이미지 수": 0}
    auto_confirmed = (~s["no_read"]).sum()
    wrong_auto = s["wrong_auto"].sum()
    exact_match = s["exact"].sum()
    review_needed = s["no_read"].sum()

    out = {
        "이미지 수": n,
        "자동 확정 건수": auto_confirmed,
        "자동 확정 중 오답 건수 (가장 중요)": wrong_auto,
        "7자리 완전일치율 %": round(100 * exact_match / n, 2),
        "검토 필요 비율(미판독율) %": round(100 * review_needed / n, 2),
        "자릿수 정확도 %": round(100 * s["digits_ok"].sum() / max(1, s["digits_total"].sum()), 2),
        "CER %": round(100 * s["edit_dist"].sum() / max(1, s["digits_total"].sum()), 2),
        "평균 절대오차": round(s["abs_err"].mean(), 2) if not s["abs_err"].isna().all() else 0.0,
        f"큰 오차(>{args.large_err}) %": round(100 * s["large_err"].mean(), 2),
    }
    return out


def by_condition(s: pd.DataFrame) -> pd.DataFrame:
    t = s.assign(cond=s["conditions"].fillna("").replace("", "일반").str.split(";")).explode("cond")
    t["cond"] = t["cond"].str.strip()
    g = t.groupby("cond").agg(
        이미지수=("exact", "size"),
        자동확정수=("no_read", lambda x: (~x).sum()),
        오답수=("wrong_auto", "sum"),
        완전일치율=("exact", "mean"),
        검토필요율=("no_read", "mean"),
        오판독자동확정률=("wrong_auto", "mean"),
        digits_ok=("digits_ok", "sum"),
        digits_total=("digits_total", "sum"),
    )
    for column in ("완전일치율", "검토필요율", "오판독자동확정률"):
        g[column] *= 100
    g["자릿수정확도"] = 100 * g["digits_ok"] / g["digits_total"].clip(lower=1)
    g.index.name = "조건"
    return g[["이미지수", "자동확정수", "오답수", "완전일치율", "자릿수정확도", "검토필요율", "오판독자동확정률"]].round(2)


def by_source(s: pd.DataFrame, source_df: pd.DataFrame) -> pd.DataFrame:
    merged = s.merge(source_df, on="image", how="inner")
    if merged.empty:
        return pd.DataFrame()
    g = merged.groupby("source").agg(
        이미지수=("exact", "size"),
        자동확정수=("no_read", lambda x: (~x).sum()),
        오답수=("wrong_auto", "sum"),
        완전일치율=("exact", "mean"),
        검토필요율=("no_read", "mean"),
    )
    g["완전일치율"] *= 100
    g["검토필요율"] *= 100
    g.index.name = "소스"
    return g.round(2)


def process_detail(detail_path: str) -> dict:
    df = pd.read_csv(detail_path)
    if "elapsed_ms" not in df.columns:
        return {}
    # Exclude warmup=true (case-insensitive or boolean)
    if "warmup" in df.columns:
        warmup_mask = df["warmup"].astype(str).str.lower() == "true"
        valid_df = df[~warmup_mask]
    else:
        valid_df = df

    if valid_df.empty:
        valid_df = df  # fallback

    times = pd.to_numeric(valid_df["elapsed_ms"], errors="coerce").dropna()
    if times.empty:
        return {}

    return {
        "처리시간_중앙값_ms": round(times.median(), 2),
        "처리시간_95퍼센트_ms": round(times.quantile(0.95), 2),
        "처리시간_최댓값_ms": round(times.max(), 2),
        "20초초과_건수": int((times > 20000).sum()),
    }


def main():
    ap = argparse.ArgumentParser(description="계량기 OCR 판독 성능 평가")
    ap.add_argument("--gt", required=True, help="정답 CSV")
    ap.add_argument("--pred", required=True, action="append",
                    help="판독 결과 CSV. '이름=경로' 형식, 여러 번 지정 가능")
    ap.add_argument("--out", default="meter_ocr_report.xlsx", help="엑셀 리포트 경로")
    ap.add_argument("--detail", help="상세 처리 시간 CSV (image, elapsed_ms, warmup)")
    ap.add_argument("--source", help="소스 분류 CSV (image, source)")
    decimal = ap.add_mutually_exclusive_group()
    decimal.add_argument("--keep-decimal", dest="keep_decimal", action="store_true",
                         help="소수점까지 비교 (기본값)")
    decimal.add_argument("--ignore-decimal", dest="keep_decimal", action="store_false",
                         help="숫자만 비교하는 진단용 옵션 (검침 정확도 평가에는 사용하지 않음)")
    ap.set_defaults(keep_decimal=True)
    ap.add_argument("--ignore-leading-zeros", action="store_true", help="앞자리 0 무시")
    ap.add_argument("--large-err", type=float, default=10, help="큰 오차 기준")
    args = ap.parse_args()

    gt = read_csv(args.gt)
    for c in ("image", "gt"):
        if c not in gt.columns:
            sys.exit(f"정답 CSV에 '{c}' 컬럼이 필요합니다.")

    runs = {}
    for spec in args.pred:
        name, path = spec.split("=", 1) if "=" in spec else (spec, spec)
        pred = read_csv(path)
        if "image" not in pred.columns or "pred" not in pred.columns:
            sys.exit(f"판독 CSV({path})에 'image', 'pred' 컬럼이 필요합니다.")
        runs[name] = score_rows(gt, pred, args)

    summary = pd.DataFrame({n: summarize(s, args) for n, s in runs.items()})
    names = list(runs)
    if len(names) >= 2:
        summary[f"변화({names[0]}→{names[-1]})"] = summary[names[-1]] - summary[names[0]]
    summary = summary.round(2)

    cond = pd.concat({n: by_condition(s) for n, s in runs.items()}, axis=1)

    source_stats = pd.DataFrame()
    if args.source:
        source_df = read_csv(args.source)
        if "image" in source_df.columns and "source" in source_df.columns:
            source_stats = pd.concat({n: by_source(s, source_df) for n, s in runs.items()}, axis=1)

    detail_stats = {}
    if args.detail:
        detail_stats = process_detail(args.detail)

    print("\n=== 요약 ===")
    print(summary.to_string())
    if detail_stats:
        print("\n=== 처리 시간 통계 (warmup 제외) ===")
        for k, v in detail_stats.items():
            print(f"  {k}: {v}")

    # Side-by-side comparison table if multiple preds
    comparison_df = pd.DataFrame()
    if len(names) >= 2:
        comp_rows = []
        for img in gt["image"]:
            row = {"image": img, "gt": normalize(gt[gt["image"] == img]["gt"].values[0], args.keep_decimal, args.ignore_leading_zeros)}
            for n in names:
                sub = runs[n]
                val = sub[sub["image"] == img]["pred"].values
                row[n] = val[0] if len(val) > 0 else ""
            comp_rows.append(row)
        comparison_df = pd.DataFrame(comp_rows)

    with pd.ExcelWriter(args.out, engine="openpyxl") as xw:
        summary.to_excel(xw, sheet_name="요약")
        cond.to_excel(xw, sheet_name="조건별")
        if not source_stats.empty:
            source_stats.to_excel(xw, sheet_name="소스별")
        if not comparison_df.empty:
            comparison_df.to_excel(xw, sheet_name="모델비교", index=False)
        for n, s in runs.items():
            s.to_excel(xw, sheet_name=f"전체_{n}"[:31], index=False)
            incorrect_auto = s[s["wrong_auto"]]
            incorrect_auto.to_excel(xw, sheet_name=f"오류목록_{n}"[:31], index=False)

        for ws in xw.book.worksheets:
            for col in ws.columns:
                width = max(len(str(c.value)) if c.value is not None else 0 for c in col)
                ws.column_dimensions[get_column_letter(col[0].column)].width = min(40, max(10, width * 1.6))
    print(f"\n리포트 저장: {args.out}")


if __name__ == "__main__":
    main()
