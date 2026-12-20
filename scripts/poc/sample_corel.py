"""Select 10 files per class from a locally licensed, class-folder dataset."""
import argparse
import csv
import hashlib
import random
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path, help="Directory containing one folder per class")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--seed", type=int, default=20261219)
    args = parser.parse_args()
    classes = sorted(p for p in args.root.iterdir() if p.is_dir())
    if len(classes) != 100:
        raise ValueError(f"Expected 100 class folders, found {len(classes)}")
    rng = random.Random(args.seed)
    rows = []
    for folder in classes:
        files = sorted(p for p in folder.iterdir()
                       if p.is_file() and p.suffix.lower() in {".jpg", ".jpeg", ".png"})
        if len(files) != 100:
            raise ValueError(f"{folder.name}: expected 100 images, found {len(files)}")
        for image in sorted(rng.sample(files, 10)):
            rows.append((folder.name, image.relative_to(args.root).as_posix(),
                         hashlib.sha256(image.read_bytes()).hexdigest()))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow(["class", "path", "sha256"])
        writer.writerows(rows)
    print(f"Selected {len(rows)} images, seed={args.seed}: {args.output}")


if __name__ == "__main__":
    main()
