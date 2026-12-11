#!/usr/bin/env python3
"""
계량기(미터기) OCR 판독 성능 평가 스크립트

정답 CSV와 하나 이상의 OCR 판독 결과 CSV를 받아
판독 정확도, 자릿수 정확도, 값 오차, 조건별 정확도, 신뢰도별 자동처리율 등을 계산하고
개선 전후 비교 엑셀 리포트를 만듭니다.

사용 예:
  python meter_ocr_eval.py --gt gt.csv --pred 기존=pred_before.csv --pred 개선=pred_after.csv --out report.xlsx

정답 CSV 컬럼 (gt.csv)
  image       (필수) 이미지 파일명
  gt          (필수) 정답 검침값. 예: 01234, 1234.5
  conditions  (선택) 촬영 조건 태그. 여러 개면 ; 로 구분. 예: 반사;저조도
  prev        (선택) 이전 검침값. 판독값이 이보다 작으면 '역행'으로 집계
  x1,y1,x2,y2 (선택) 숫자 영역 정답 박스. 있으면 검출 IoU 평가

판독 CSV 컬럼 (pred.csv)
  image       (필수) 이미지 파일명
  pred        (필수) OCR 판독값. 판독 실패는 빈 칸
  confidence  (선택) 0~1 신뢰도. 있으면 자동처리율/오류율 표 생성
  x1,y1,x2,y2 (선택) 검출한 숫자 영역 박스
"""
import argparse
import re
import sys

import pandas as pd
from openpyxl.utils import get_column_letter

BOX = ["x1", "y1", "x2", "y2"]


# ---------------------------------------------------------------- 기본 함수
def normalize(v, keep_decimal: bool, strip_zeros: bool) -> str:
    """판독값에서 숫자(와 선택적으로 소수점)만 남김."""
    if v is None or (isinstance(v, float) and pd.isna(v)):
        return ""
    s = str(v).strip()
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


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    ua = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / ua if ua > 0 else 0.0


def read_csv(path):
    for enc in ("utf-8-sig", "cp949"):
        try:
            return pd.read_csv(path, dtype=str, encoding=enc)
        except UnicodeDecodeError:
            continue
    sys.exit(f"CSV 인코딩을 읽을 수 없습니다: {path}")


# ---------------------------------------------------------------- 이미지별 채점
def score_rows(gt: pd.DataFrame, pred: pd.DataFrame, args) -> pd.DataFrame:
    df = gt.merge(pred, on="image", how="left", suffixes=("", "_pred"))
    rows = []
    for _, r in df.iterrows():
        g = normalize(r["gt"], args.keep_decimal, args.ignore_leading_zeros)
        p = normalize(r.get("pred"), args.keep_decimal, args.ignore_leading_zeros)
        dist = levenshtein(g, p)
        # 자릿수 정확도: 같은 길이면 위치별 비교(오른쪽 정렬), 다르면 편집거리 기반
        if len(g) == len(p) and g:
            digit_ok = sum(a == b for a, b in zip(g, p))
        else:
            digit_ok = max(0, len(g) - dist)
        gn, pn = to_num(g), to_num(p)
        abs_err = abs(gn - pn) if gn is not None and pn is not None else None
        # 처음 틀린 자리가 오른쪽에서 몇 번째인지 (1=끝자리)
        wrong_pos = None
        if p and len(g) == len(p) and g != p:
            for k in range(len(g)):
                if g[k] != p[k]:
                    wrong_pos = len(g) - k
                    break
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
            "first_wrong_pos_from_right": wrong_pos,
        }
        if "confidence" in df.columns:
            row["confidence"] = pd.to_numeric(r.get("confidence"), errors="coerce")
        if "prev" in df.columns:
            pv = to_num(normalize(r.get("prev"), args.keep_decimal, False))
            row["backward"] = pv is not None and pn is not None and pn < pv
        if all(c in df.columns for c in BOX) and all(c + "_pred" in df.columns for c in BOX):
            try:
                gb = [float(r[c]) for c in BOX]
                pb = [float(r[c + "_pred"]) for c in BOX]
                row["iou"] = iou(gb, pb)
            except (TypeError, ValueError):
                row["iou"] = 0.0
        rows.append(row)
    return pd.DataFrame(rows)


# ---------------------------------------------------------------- 지표 요약
def summarize(s: pd.DataFrame, args) -> dict:
    n = len(s)
    if n == 0:
        return {"이미지 수": 0}
    out = {
        "이미지 수": n,
        "판독 정확도(완전일치) %": 100 * s["exact"].mean(),
        "자릿수 정확도 %": 100 * s["digits_ok"].sum() / max(1, s["digits_total"].sum()),
        "CER %": 100 * s["edit_dist"].sum() / max(1, s["digits_total"].sum()),
        "판독 실패(빈값) %": 100 * s["no_read"].mean(),
        "오판독 자동 확정 건수": s["wrong_auto"].sum(),
        "오판독 자동 확정(전체 대비) %": 100 * s["wrong_auto"].mean(),
        "평균 절대오차": s["abs_err"].mean(),
        f"큰 오차(>{args.large_err}) %": 100 * s["large_err"].mean(),
    }
    if "backward" in s:
        out["이전값보다 작은 판독(역행) %"] = 100 * s["backward"].mean()
    if "iou" in s:
        out["검출 성공(IoU≥0.5) %"] = 100 * (s["iou"] >= 0.5).mean()
        out["평균 IoU"] = s["iou"].mean()
    return out


def by_condition(s: pd.DataFrame) -> pd.DataFrame:
    t = s.assign(cond=s["conditions"].fillna("").replace("", "일반").str.split(";")).explode("cond")
    t["cond"] = t["cond"].str.strip()
    g = t.groupby("cond").agg(
        이미지수=("exact", "size"),
        판독정확도=("exact", "mean"),
        판독실패율=("no_read", "mean"),
        오판독자동확정률=("wrong_auto", "mean"),
        digits_ok=("digits_ok", "sum"),
        digits_total=("digits_total", "sum"),
    )
    for column in ("판독정확도", "판독실패율", "오판독자동확정률"):
        g[column] *= 100
    g["자릿수정확도"] = 100 * g["digits_ok"] / g["digits_total"].clip(lower=1)
    g.index.name = "조건"
    return g[["이미지수", "판독정확도", "자릿수정확도", "판독실패율", "오판독자동확정률"]].round(2)


def by_confidence(s: pd.DataFrame) -> pd.DataFrame:
    if "confidence" not in s or s["confidence"].isna().all():
        return pd.DataFrame()
    rows = []
    for th in [0.0, 0.5, 0.6, 0.7, 0.8, 0.9, 0.95, 0.99]:
        auto = s[s["confidence"] >= th]
        rows.append({
            "신뢰도 기준": th,
            "자동처리율 %": round(100 * len(auto) / len(s), 2),
            "자동처리 중 오류율 %": round(100 * (1 - auto["exact"].mean()), 2) if len(auto) else None,
            "사람 확인 필요 건수": len(s) - len(auto),
        })
    return pd.DataFrame(rows)


# ---------------------------------------------------------------- 메인
def main():
    ap = argparse.ArgumentParser(description="계량기 OCR 판독 성능 평가")
    ap.add_argument("--gt", required=True, help="정답 CSV")
    ap.add_argument("--pred", required=True, action="append",
                    help="판독 결과 CSV. '이름=경로' 형식, 여러 번 지정 가능 (예: 기존=a.csv)")
    ap.add_argument("--out", default="meter_ocr_report.xlsx", help="엑셀 리포트 경로")
    ap.add_argument("--keep-decimal", action="store_true", help="소수점까지 비교")
    ap.add_argument("--ignore-leading-zeros", action="store_true", help="앞자리 0 무시 (00123 = 123)")
    ap.add_argument("--large-err", type=float, default=10, help="'큰 오차'로 볼 절대오차 기준 (기본 10)")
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
        missing = set(gt["image"]) - set(pred["image"])
        if missing:
            print(f"[경고] {name}: 판독 결과가 없는 이미지 {len(missing)}건은 판독 실패로 처리합니다.")
        runs[name] = score_rows(gt, pred, args)

    summary = pd.DataFrame({n: summarize(s, args) for n, s in runs.items()})
    names = list(runs)
    if len(names) >= 2:
        summary[f"변화({names[0]}→{names[-1]})"] = summary[names[-1]] - summary[names[0]]
    summary = summary.round(2)

    cond = pd.concat({n: by_condition(s) for n, s in runs.items()}, axis=1)
    if len(names) >= 2:
        cond[("변화", "판독정확도")] = cond[(names[-1], "판독정확도")] - cond[(names[0], "판독정확도")]

    pos_rows = []
    for n, s in runs.items():
        vc = s["first_wrong_pos_from_right"].dropna().astype(int).value_counts().sort_index()
        for pos, cnt in vc.items():
            pos_rows.append({"실행": n, "처음 틀린 자리(오른쪽부터)": pos, "건수": cnt})
    pos_df = pd.DataFrame(pos_rows)

    pd.set_option("display.width", 200)
    pd.set_option("display.max_columns", 30)
    print("\n=== 요약 ===")
    print(summary.to_string())
    print("\n=== 조건별 판독 정확도 (%) ===")
    print(cond.to_string())
    for n, s in runs.items():
        conf = by_confidence(s)
        if not conf.empty:
            print(f"\n=== 신뢰도별 자동처리 ({n}) ===")
            print(conf.to_string(index=False))

    with pd.ExcelWriter(args.out, engine="openpyxl") as xw:
        summary.to_excel(xw, sheet_name="요약")
        cond.to_excel(xw, sheet_name="조건별")
        if not pos_df.empty:
            pos_df.to_excel(xw, sheet_name="틀린자리분포", index=False)
        for n, s in runs.items():
            conf = by_confidence(s)
            if not conf.empty:
                conf.to_excel(xw, sheet_name=f"신뢰도_{n}"[:31], index=False)
            s[~s["exact"]].to_excel(xw, sheet_name=f"오류목록_{n}"[:31], index=False)
            s.to_excel(xw, sheet_name=f"전체_{n}"[:31], index=False)
        for ws in xw.book.worksheets:
            for col in ws.columns:
                width = max(len(str(c.value)) if c.value is not None else 0 for c in col)
                ws.column_dimensions[get_column_letter(col[0].column)].width = min(40, max(10, width * 1.6))
    print(f"\n리포트 저장: {args.out}")


if __name__ == "__main__":
    main()
