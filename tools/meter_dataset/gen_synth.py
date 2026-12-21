#!/usr/bin/env python3
import os
import sys
import argparse
import random
import math
import numpy as np
import cv2
import pandas as pd
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance

# 7-segment definition
# Segments: 0:top, 1:top-left, 2:top-right, 3:middle, 4:bottom-left, 5:bottom-right, 6:bottom
SEGMENTS = {
    0: [(2, 0), (18, 0), (16, 3), (4, 3)],
    1: [(0, 2), (3, 5), (3, 20), (0, 22)],
    2: [(18, 2), (20, 3), (20, 22), (17, 20), (17, 5)],
    3: [(2, 21), (18, 21), (16, 24), (4, 24)],
    4: [(0, 26), (3, 28), (3, 43), (0, 46)],
    5: [(17, 28), (20, 26), (20, 46), (17, 43)],
    6: [(2, 45), (18, 45), (16, 48), (4, 48)]
}

DIGIT_SEGMENTS = {
    '0': [0, 1, 2, 4, 5, 6],
    '1': [2, 5],
    '2': [0, 2, 3, 4, 6],
    '3': [0, 2, 3, 5, 6],
    '4': [1, 2, 3, 5],
    '5': [0, 1, 3, 5, 6],
    '6': [0, 1, 3, 4, 5, 6],
    '7': [0, 2, 5],
    '8': [0, 1, 2, 3, 4, 5, 6],
    '9': [0, 1, 2, 3, 5, 6]
}

def draw_digit(draw, char, x, y, w, h, color, inactive_color=None, slant=0.0):
    # w, h bounding box for a digit (standard box ~20x50)
    scale_x = w / 20.0
    scale_y = h / 50.0

    for seg_idx in range(7):
        pts = SEGMENTS[seg_idx]
        active = (char in DIGIT_SEGMENTS) and (seg_idx in DIGIT_SEGMENTS[char])

        c = color if active else inactive_color
        if c is None:
            continue

        transformed_pts = []
        for px, py in pts:
            # apply slant
            nx = px + py * slant
            tx = x + nx * scale_x
            ty = y + py * scale_y
            transformed_pts.append((tx, ty))
        draw.polygon(transformed_pts, fill=c)

def draw_decimal_point(draw, x, y, size, color):
    draw.ellipse([x, y, x + size, y + size], fill=color)

def generate_gt(decimal_ratio, rng):
    # 7 digits total structure
    # 30% chance of 1~4 leading zeros
    has_leading_zeros = rng.random() < 0.3
    num_zeros = rng.choice([1, 2, 3, 4]) if has_leading_zeros else 0

    digits = []
    if num_zeros > 0:
        digits.extend(['0'] * num_zeros)
        rem = 7 - num_zeros
        for _ in range(rem):
            digits.append(str(rng.randint(0, 9)))
    else:
        # Repeating digits 20%
        if rng.random() < 0.2:
            base_digit = str(rng.randint(1, 9))
            rep_count = rng.randint(3, 6)
            digits = [base_digit] * rep_count
            while len(digits) < 7:
                digits.append(str(rng.randint(0, 9)))
        else:
            for _ in range(7):
                digits.append(str(rng.randint(0, 9)))

    gt_list = digits.copy()
    has_decimal = rng.random() < decimal_ratio
    dec_pos = -1
    if has_decimal:
        # decimal point after 4th or 5th digit
        dec_pos = rng.choice([3, 4, 5])

    return gt_list, dec_pos, has_leading_zeros, (len(set(gt_list)) <= 2)

def create_synth_image(gt_list, dec_pos, style, ghosting, width, height, rng):
    # Background
    if style == 'lcd':
        bg_color = (rng.randint(170, 190), rng.randint(190, 210), rng.randint(175, 195))
        active_color = (rng.randint(20, 40), rng.randint(35, 55), rng.randint(25, 45))
        inactive_color = (tuple(min(255, c + rng.randint(20, 40)) for c in bg_color) if ghosting else None)
    else: # led
        bg_color = (rng.randint(10, 25), rng.randint(10, 25), rng.randint(10, 25))
        led_type = rng.choice(['red', 'green', 'white'])
        if led_type == 'red':
            active_color = (rng.randint(230, 255), rng.randint(40, 80), rng.randint(40, 80))
        elif led_type == 'green':
            active_color = (rng.randint(40, 80), rng.randint(230, 255), rng.randint(40, 80))
        else:
            active_color = (rng.randint(230, 255), rng.randint(230, 255), rng.randint(230, 255))
        inactive_color = (tuple(max(0, c // 8) for c in active_color) if ghosting else None)

    img = Image.new("RGB", (width, height), bg_color)
    draw = ImageDraw.Draw(img)

    # Bezel / Meter box elements
    if rng.random() < 0.6:
        # border rectangle
        border_col = tuple(max(0, c - 50) for c in bg_color)
        draw.rectangle([10, 10, width - 10, height - 10], outline=border_col, width=3)
    if rng.random() < 0.4:
        # Unit label like kWh, m3
        unit_text = rng.choice(['kWh', 'm³', 'Nm³', 'V', 'A'])
        # draw unit label using simple shapes or text if available; we can draw simple dummy box or text
        pass

    # Screws in corners occasionally
    if rng.random() < 0.5:
        for sx, sy in [(20, 20), (width - 20, 20), (20, height - 20), (width - 20, height - 20)]:
            draw.ellipse([sx-5, sy-5, sx+5, sy+5], fill=(120, 120, 120))
            draw.line([sx-3, sy, sx+3, sy], fill=(50, 50, 50), width=2)

    # Digit layout
    total_len = len(gt_list)
    has_dec = dec_pos >= 0
    # Width allocation: digit box + spacing + optional decimal space
    digit_w = rng.randint(35, 55)
    digit_h = int(digit_w * 2.2)
    spacing = rng.randint(4, 10)
    dec_w = 12

    total_width = total_len * digit_w + (total_len - 1) * spacing + (dec_w if has_dec else 0)
    start_x = (width - total_width) // 2 + rng.randint(-20, 20)
    start_y = (height - digit_h) // 2 + rng.randint(-10, 10)

    slant = rng.uniform(-0.15, 0.15) if rng.random() < 0.4 else 0.0

    curr_x = start_x
    gt_str_builder = []

    for i, ch in enumerate(gt_list):
        draw_digit(draw, ch, curr_x, start_y, digit_w, digit_h, active_color, inactive_color, slant)
        gt_str_builder.append(ch)
        curr_x += digit_w + spacing

        if i == dec_pos:
            # Draw decimal point
            dp_x = curr_x - spacing // 2 - dec_w // 2
            dp_y = start_y + digit_h - 10
            dp_size = max(4, digit_w // 6)
            draw_decimal_point(draw, dp_x, dp_y, dp_size, active_color)
            gt_str_builder.append('.')
            curr_x += dec_w

    full_gt = "".join(gt_str_builder)
    return img, full_gt

def apply_augmentations(img, rng):
    conditions = []

    # Brightness / Darkness
    if rng.random() < 0.25:
        enhancer = ImageEnhance.Brightness(img)
        img = enhancer.enhance(rng.uniform(0.5, 0.75))
        conditions.append("어두움")
    elif rng.random() < 0.2:
        conditions.append("정상")

    # Gaussian Blur (흐림)
    if rng.random() < 0.25:
        img = img.filter(ImageFilter.GaussianBlur(radius=rng.uniform(0.8, 2.0)))
        conditions.append("흐림")

    # Motion Blur (흔들림)
    if rng.random() < 0.2:
        kernel_size = rng.choice([3, 5, 7])
        kernel = np.zeros((kernel_size, kernel_size))
        if rng.random() < 0.5:
            kernel[kernel_size // 2, :] = 1.0
        else:
            kernel[:, kernel_size // 2] = 1.0
        kernel /= kernel.sum()
        img_np = np.array(img)
        img_np = cv2.filter2D(img_np, -1, kernel)
        img = Image.fromarray(img_np)
        conditions.append("흔들림")

    # Perspective warp / Rotation (기울임)
    if rng.random() < 0.35:
        w, h = img.size
        angle = rng.uniform(-5, 5)
        img = img.rotate(angle, resample=Image.BICUBIC, expand=False, fillcolor=(128,128,128))

        # Perspective
        pts1 = np.float32([[0,0], [w,0], [0,h], [w,h]])
        dx = rng.uniform(-15, 15)
        dy = rng.uniform(-10, 10)
        pts2 = np.float32([[dx, dy], [w-dx, -dy], [-dx, h-dy], [w+dx, h+dy]])
        matrix = cv2.getPerspectiveTransform(pts1, pts2)
        img_np = np.array(img)
        img_np = cv2.warpPerspective(img_np, matrix, (w, h), borderValue=(128,128,128))
        img = Image.fromarray(img_np)
        conditions.append("기울임")

    # Gleam / Specular (빛번짐)
    if rng.random() < 0.3:
        w, h = img.size
        overlay = Image.new("RGBA", (w, h), (255, 255, 255, 0))
        draw_ov = ImageDraw.Draw(overlay)
        cx, cy = rng.randint(w//4, 3*w//4), rng.randint(h//4, 3*h//4)
        rx, ry = rng.randint(40, 120), rng.randint(20, 60)
        draw_ov.ellipse([cx-rx, cy-ry, cx+rx, cy+ry], fill=(255, 255, 255, rng.randint(40, 90)))
        img = img.convert("RGBA")
        img = Image.alpha_composite(img, overlay).convert("RGB")
        conditions.append("빛번짐")

    # Occlusion (부분가림)
    if rng.random() < 0.15:
        w, h = img.size
        draw_oc = ImageDraw.Draw(img)
        ox, oy = rng.randint(0, w-50), rng.randint(0, h-20)
        draw_oc.rectangle([ox, oy, ox + rng.randint(20, 60), oy + rng.randint(10, 30)], fill=(50, 50, 50))
        conditions.append("부분가림")

    if not conditions:
        conditions.append("정상")

    return img, list(set(conditions))

def main():
    parser = argparse.ArgumentParser(description="Generate synthetic 7-segment meter images.")
    parser.add_argument("--count", type=int, default=100, help="Number of images to generate")
    parser.add_argument("--seed", type=int, default=42, help="Random seed")
    parser.add_argument("--out", type=str, default="out", help="Output directory")
    parser.add_argument("--style", type=str, choices=["lcd", "led", "mix"], default="mix", help="Display style")
    parser.add_argument("--decimal-ratio", type=float, default=0.2, help="Ratio of images with decimal point")
    parser.add_argument("--width", type=int, default=768, help="Image width")
    parser.add_argument("--height", type=int, default=240, help="Image height")
    args = parser.parse_args()

    rng = random.Random(args.seed)
    np.random.seed(args.seed)

    os.makedirs(os.path.join(args.out, "images"), exist_ok=True)

    labels = []
    crnn_lines = []
    preview_samples = []

    for idx in range(args.count):
        style = args.style if args.style in ["lcd", "led"] else rng.choice(["lcd", "led"])
        ghosting = rng.random() < 0.4

        gt_list, dec_pos, has_leading_zeros, is_repeating = generate_gt(args.decimal_ratio, rng)
        img, full_gt = create_synth_image(gt_list, dec_pos, style, ghosting, args.width, args.height, rng)
        img, conds = apply_augmentations(img, rng)

        if style.upper() not in conds:
            conds.append(style.upper())
        if ghosting and "잔상" not in conds:
            conds.append("잔상")
        if has_leading_zeros and "앞자리0" not in conds:
            conds.append("앞자리0")
        if is_repeating and "반복숫자" not in conds:
            conds.append("반복숫자")
        if '.' in full_gt and "소수점" not in conds:
            conds.append("소수점")

        filename = f"synth_{idx:05d}.png"
        rel_path = f"images/{filename}"
        img_path = os.path.join(args.out, rel_path)
        img.save(img_path)

        cond_str = ";".join(conds)
        labels.append({"image": filename, "gt": full_gt, "conditions": cond_str})
        crnn_lines.append(f"{rel_path}\t{full_gt}")

        if len(preview_samples) < 20:
            preview_samples.append(img.resize((240, 75)))

    # Save labels.csv
    df = pd.DataFrame(labels)
    df.to_csv(os.path.join(args.out, "labels.csv"), index=False, encoding="utf-8")

    # Save crnn_list.txt
    with open(os.path.join(args.out, "crnn_list.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(crnn_lines))

    # Generate preview.png (grid of 20 samples)
    if preview_samples:
        grid_w, grid_h = 4, 5
        pw, ph = preview_samples[0].size
        preview_img = Image.new("RGB", (grid_w * pw, grid_h * ph), (255, 255, 255))
        for i, sample in enumerate(preview_samples):
            gx = (i % grid_w) * pw
            gy = (i // grid_w) * ph
            preview_img.paste(sample, (gx, gy))
        preview_img.save(os.path.join(args.out, "preview.png"))

    print(f"Successfully generated {args.count} synthetic images in '{args.out}/'.")
    print(f"- labels.csv saved")
    print(f"- crnn_list.txt saved")
    print(f"- preview.png saved")

    # Print statistics
    print("\n--- Dataset Statistics ---")
    print(f"Total samples: {len(df)}")
    print("Condition counts:")
    all_conds = [c for sublist in df['conditions'].str.split(';') for c in sublist]
    from collections import Counter
    c_counts = Counter(all_conds)
    for cond, cnt in c_counts.most_common():
        print(f"  {cond}: {cnt}")

if __name__ == '__main__':
    main()
