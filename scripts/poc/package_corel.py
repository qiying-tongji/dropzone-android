"""Package a verified sample manifest for the debug-only Android benchmark."""
import argparse
import csv
import hashlib
import random
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    with args.manifest.open(encoding="utf-8-sig", newline="") as f:
        rows = sorted(csv.DictReader(f), key=lambda r: (r["class"], r["path"]))
    if len(rows) != 1000:
        raise ValueError("Expected 1000 samples")
    random.Random(20261219).shuffle(rows)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    mapping = []
    with ZipFile(args.output, "w", ZIP_DEFLATED) as archive:
        for index, row in enumerate(rows, 1):
            path = args.root / row["path"]
            data = path.read_bytes()
            if hashlib.sha256(data).hexdigest() != row["sha256"]:
                raise ValueError(f"Hash mismatch: {path}")
            archive.writestr(f'{row["class"]}/{index:06}.jpg', data)
            mapping.append((index, row["class"], row["path"]))
    with args.output.with_suffix(".csv").open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["id", "class", "path"])
        writer.writerows(mapping)
    print(f"Packaged {len(mapping)} images to {args.output}")


if __name__ == "__main__":
    main()
