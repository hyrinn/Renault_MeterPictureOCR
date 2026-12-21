#!/usr/bin/env python3
import os
import sys
import argparse
import hashlib
import pandas as pd
import numpy as np

def compute_image_hash(img_path):
    hasher = hashlib.md5()
    with open(img_path, 'rb') as f:
        buf = f.read()
        hasher.update(buf)
    return hasher.hexdigest()

def main():
    parser = argparse.ArgumentParser(description="Split dataset into train, val, and test sets with group awareness and leakage check.")
    parser.add_argument("--csv", type=str, required=True, help="Input labels CSV file")
    parser.add_argument("--image-dir", type=str, required=True, help="Directory containing images")
    parser.add_argument("--out-dir", type=str, default="split_out", help="Output directory for split CSVs")
    parser.add_argument("--train-ratio", type=float, default=0.7, help="Train ratio")
    parser.add_argument("--val-ratio", type=float, default=0.15, help="Validation ratio")
    parser.add_argument("--test-groups", type=str, default="", help="Comma-separated group names for test set")
    parser.add_argument("--seed", type=int, default=42, help="Random seed")
    args = parser.parse_args()

    if not os.path.isfile(args.csv):
        print(f"Error: CSV file '{args.csv}' not found.")
        sys.exit(1)

    df = pd.read_csv(args.csv)
    rng = np.random.default_rng(args.seed)

    os.makedirs(args.out_dir, exist_ok=True)

    # Check image hashes for leakage
    print("Checking image integrity and computing hashes...")
    image_hashes = {}
    valid_rows = []
    for _, row in df.iterrows():
        img_name = row['image']
        img_path = os.path.join(args.image_dir, img_name)
        if not os.path.exists(img_path):
            print(f"Warning: Image {img_name} not found in {args.image_dir}. Skipping.")
            continue
        h = compute_image_hash(img_path)
        if h in image_hashes:
            print(f"Error: Duplicate image detected! '{img_name}' is identical to '{image_hashes[h]}'.")
            sys.exit(1)
        image_hashes[h] = img_name
        valid_rows.append(row)

    df_valid = pd.DataFrame(valid_rows)

    # Group splitting
    if 'group' not in df_valid.columns:
        df_valid['group'] = 'default'

    groups = df_valid['group'].unique()
    test_groups_list = [g.strip() for g in args.test_groups.split(',') if g.strip()]

    if test_groups_list:
        test_df = df_valid[df_valid['group'].isin(test_groups_list)]
        rem_df = df_valid[~df_valid['group'].isin(test_groups_list)]
    else:
        group_list = list(groups)
        rng.shuffle(group_list)
        n_test = max(1, int(len(group_list) * (1.0 - args.train_ratio - args.val_ratio)))
        n_val = max(1, int(len(group_list) * args.val_ratio))

        test_g = group_list[:n_test]
        val_g = group_list[n_test:n_test+n_val]
        train_g = group_list[n_test+n_val:]

        test_df = df_valid[df_valid['group'].isin(test_g)]
        val_df = df_valid[df_valid['group'].isin(val_g)]
        train_df = df_valid[df_valid['group'].isin(train_g)]

    if test_groups_list:
        group_list = list(rem_df['group'].unique())
        rng.shuffle(group_list)
        n_val = max(1, int(len(group_list) * (args.val_ratio / (1.0 - (len(test_df)/len(df_valid))))))
        val_g = group_list[:n_val]
        train_g = group_list[n_val:]

        val_df = rem_df[rem_df['group'].isin(val_g)]
        train_df = rem_df[rem_df['group'].isin(train_g)]

    # Final leakage check between train and test
    train_hashes = set(compute_image_hash(os.path.join(args.image_dir, row['image'])) for _, row in train_df.iterrows())
    test_hashes = set(compute_image_hash(os.path.join(args.image_dir, row['image'])) for _, row in test_df.iterrows())
    overlap = train_hashes.intersection(test_hashes)
    if overlap:
        print(f"Error: Data leakage detected! {len(overlap)} images overlap between train and test sets.")
        sys.exit(1)

    train_path = os.path.join(args.out_dir, "train.csv")
    val_path = os.path.join(args.out_dir, "val.csv")
    test_path = os.path.join(args.out_dir, "test.csv")

    train_df.to_csv(train_path, index=False, encoding="utf-8")
    val_df.to_csv(val_path, index=False, encoding="utf-8")
    test_df.to_csv(test_path, index=False, encoding="utf-8")

    print(f"\n--- Dataset Split Summary ---")
    print(f"Train samples: {len(train_df)} (saved to {train_path})")
    print(f"Val samples:   {len(val_df)} (saved to {val_path})")
    print(f"Test samples:  {len(test_df)} (saved to {test_path})")
    print("No data leakage detected between train and test sets.")

if __name__ == '__main__':
    main()
