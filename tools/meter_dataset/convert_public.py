#!/usr/bin/env python3
import os
import sys
import argparse
import pandas as pd
import glob

def main():
    parser = argparse.ArgumentParser(description="Convert public dataset (YOLO bounding boxes or CSV) to standard image,gt,conditions CSV.")
    parser.add_argument("--image-dir", type=str, required=True, help="Directory containing images")
    parser.add_argument("--label-dir", type=str, required=True, help="Directory containing YOLO txt labels or annotation files")
    parser.add_argument("--out", type=str, default="converted_labels.csv", help="Output CSV file")
    args = parser.parse_args()

    if not os.path.isdir(args.image_dir) or not os.path.isdir(args.label_dir):
        print("Error: Image directory or label directory not found.")
        sys.exit(1)

    records = []
    label_files = glob.glob(os.path.join(args.label_dir, "*.txt"))

    excluded_count = 0
    for lf in label_files:
        basename = os.path.splitext(os.path.basename(lf))[0]
        # find corresponding image
        img_file = None
        for ext in [".jpg", ".jpeg", ".png", ".bmp"]:
            potential = os.path.join(args.image_dir, basename + ext)
            if os.path.exists(potential):
                img_file = basename + ext
                break
        if not img_file:
            continue

        with open(lf, 'r', encoding='utf-8') as f:
            lines = [line.strip().split() for line in f if line.strip()]

        if not lines:
            continue

        # YOLO format: class_id x_center y_center width height
        # Parse boxes
        boxes = []
        for parts in lines:
            if len(parts) >= 5:
                cls_id = parts[0]
                xc, yc, w, h = map(float, parts[1:5])
                boxes.append({'cls': str(cls_id), 'xc': xc, 'yc': yc, 'h': h})

        if not boxes:
            continue

        # Check if 2 lines of digits exist (vertical grouping check)
        y_centers = [b['yc'] for b in boxes]
        y_min, y_max = min(y_centers), max(y_centers)
        # If vertical span of centers is large compared to average box height, likely 2 lines
        avg_h = sum(b['h'] for b in boxes) / len(boxes)
        if (y_max - y_min) > (1.5 * avg_h):
            excluded_count += 1
            continue  # Exclude two-line digit images

        # Sort left to right by x_center
        boxes.sort(key=lambda x: x['xc'])
        gt_str = "".join([b['cls'] for b in boxes])

        records.append({
            "image": img_file,
            "gt": gt_str,
            "conditions": "정상;공개데이터"
        })

    df = pd.DataFrame(records)
    df.to_csv(args.out, index=False, encoding="utf-8")
    print(f"Successfully converted {len(df)} records (Excluded {excluded_count} multi-line images) and saved to '{args.out}'.")

if __name__ == '__main__':
    main()
