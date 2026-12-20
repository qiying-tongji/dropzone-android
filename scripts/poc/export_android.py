"""Export completed DropZone debug recognition results from a selected device."""
import argparse
from contextlib import closing
import csv
import re
import sqlite3
import subprocess
import tempfile
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()

    def adb(*command):
        return subprocess.check_output([args.adb, "-s", args.serial, *command])

    args.output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.output.parent) as temp:
        snapshot = Path(temp) / "memories.db"
        snapshot.write_bytes(adb("exec-out", "run-as", "com.bitocean.dropzone", "cat", "databases/memories.db"))
        with closing(sqlite3.connect(snapshot)) as db:
            db.row_factory = sqlite3.Row
            rows = db.execute("SELECT uri,state,ocr_state,label_state,ocr,labels,labels_en FROM memory WHERE kind='photo'").fetchall()
    if any(row["ocr_state"] == "pending" or row["label_state"] == "pending" for row in rows):
        raise RuntimeError("Recognition is still pending; wait for processing to finish")
    names = {}
    for row in rows:
        key = row["uri"].split("/")[-1]
        if not key.isdigit() or not row["uri"].startswith("content://media/picker/"):
            continue
        media = adb("shell", f"content query --uri content://media/external/images/media/{key} --projection _display_name")
        match = re.search(r"_display_name=(.*)", media.decode("utf-8", "replace"))
        if match:
            names[key] = match[1].strip()
    with args.output.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["文件名","状态","OCR状态","标签状态","OCR原文","中文标签","英文标签及置信度","人工判断"])
        for row in rows:
            key = row["uri"].split("/")[-1]
            writer.writerow([names.get(key,row["uri"]),row["state"],row["ocr_state"],row["label_state"],
                             row["ocr"],row["labels"],row["labels_en"],""])
    print(f"Exported {len(rows)} photos to {args.output}")


if __name__ == "__main__":
    main()
