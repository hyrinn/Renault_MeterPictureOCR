#!/usr/bin/env python3
import os
import sys
import argparse
import re
import pandas as pd
from PIL import Image
from PIL.ExifTags import TAGS

def get_exif_time(img_path):
    try:
        with Image.open(img_path) as img:
            exif = img.getexif()
            if exif:
                for tag_id, val in exif.items():
                    tag = TAGS.get(tag_id, tag_id)
                    if tag == 'DateTimeOriginal':
                        return val
    except Exception:
        pass
    return os.path.getmtime(img_path)

def extract_idx_from_filename(filename):
    match = re.search(r'(?:idx|num|seq|_)?(\d{1,4})', filename, re.IGNORECASE)
    if match:
        return int(match.group(1))
    return None

def main():
    parser = argparse.ArgumentParser(description="Match captured photos with sequence list to create ground truth CSV.")
    parser.add_argument("--photos", type=str, required=True, help="Directory containing captured photos")
    parser.add_argument("--csv", type=str, required=True, help="Sequence CSV file from screen display")
    parser.add_argument("--out", type=str, default="matched_labels.csv", help="Output CSV file")
    parser.add_argument("--conditions", type=str, default="", help="Semicolon-separated extra conditions to add")
    args = parser.parse_args()

    if not os.path.isdir(args.photos):
        print(f"Error: Photos directory '{args.photos}' not found.")
        sys.exit(1)

    if not os.path.isfile(args.csv):
        print(f"Error: Sequence CSV file '{args.csv}' not found.")
        sys.exit(1)

    seq_df = pd.read_csv(args.csv)
    image_extensions = {".jpg", ".jpeg", ".png", ".bmp"}

    photo_files = [f for f in os.listdir(args.photos) if os.path.splitext(f)[1].lower() in image_extensions]

    if len(photo_files) != len(seq_df):
        print(f"Error: Photo count ({len(photo_files)}) does not match sequence list count ({len(seq_df)}).")
        sys.exit(1)

    # Sort photos: try extracting index from filename first, else sort by exif/mtime time
    indexed_photos = []
    for f in photo_files:
        idx = extract_idx_from_filename(f)
        full_path = os.path.join(args.photos, f)
        t = get_exif_time(full_path)
        indexed_photos.append((idx, t, f))

    if all(item[0] is not None for item in indexed_photos):
        indexed_photos.sort(key=lambda x: x[0])
    else:
        indexed_photos.sort(key=lambda x: x[1])

    extra_conds = [c.strip() for c in args.conditions.split(';') if c.strip()]

    matched_records = []
    for i, (_, _, filename) in enumerate(indexed_photos):
        row = seq_df.iloc[i]
        gt = str(row['gt'])
        style = str(row.get('style', 'lcd')).upper()

        conds = [style] + extra_conds
        if '.' in gt and "소수점" not in conds:
            conds.append("소수점")
        if gt.startswith('0') and "앞자리0" not in conds:
            conds.append("앞자리0")

        matched_records.append({
            "image": filename,
            "gt": gt,
            "conditions": ";".join(conds)
        })

    out_df = pd.DataFrame(matched_records)
    out_df.to_csv(args.out, index=False, encoding="utf-8")
    print(f"Successfully matched {len(out_df)} photos and saved to '{args.out}'.")

if __name__ == '__main__':
    main()
