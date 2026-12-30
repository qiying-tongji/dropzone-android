"""端侧 PoC 只读采样器；只写本机聚合数值，不收集问题、图片、日志或设备序列号。"""
import argparse
import json
import re
import subprocess
import threading
import time
from datetime import datetime
from pathlib import Path

APP = "com.bitocean.dropzone"


def number(text, pattern):
    match = re.search(pattern, text, re.M)
    return int(match[1]) if match else None


def parse(pss, mem, battery):
    """兼容新旧 dumpsys 版式；缺失不填零，电池温度不是 CPU 温度。"""
    value = number(pss, r"TOTAL PSS:\s*(\d+)")
    if value is None:
        value = number(pss, r"^\s*TOTAL\s+(\d+)\s")
    return dict(pss_kib=value, rss_kib=number(pss, r"TOTAL RSS:\s*(\d+)"),
                available_kib=number(mem, r"^MemAvailable:\s*(\d+)"),
                battery_deci_c=number(battery, r"^\s*temperature:\s*(-?\d+)"),
                battery_level=number(battery, r"^\s*level:\s*(\d+)"))


def summary(rows):
    """按有效样本统计峰值，单独标记采样失败和主进程更换。"""
    valid = [r["pss_kib"] for r in rows if r.get("pss_kib") is not None]
    available = [r["available_kib"] for r in rows if r.get("available_kib") is not None]
    temps = [r["battery_deci_c"] for r in rows if r.get("battery_deci_c") is not None]
    return dict(samples=len(rows), valid=len(valid), peak_pss_kib=max(valid, default=None),
                min_available_kib=min(available, default=None),
                battery_delta_c=(temps[-1] - temps[0]) / 10 if len(temps) >= 2 else None,
                pid_changed=len({r["pid"] for r in rows if r.get("pid")}) > 1)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--serial", required=True)
    p.add_argument("--case", required=True, choices="idle field semantic assistant describe background release".split())
    p.add_argument("--round", type=int, required=True, choices=range(1, 101))
    p.add_argument("--seconds", type=int, default=180, choices=range(10, 901), metavar="10..900")
    args = p.parse_args()

    def shell(*cmd):
        result = subprocess.run(["adb", "-s", args.serial, "shell", *cmd], capture_output=True, timeout=8)
        if result.returncode:
            raise RuntimeError("ADB 连接失败，请核对授权和设备")
        return result.stdout.decode("utf-8", "replace").strip()

    def pid():
        value = shell("pidof", APP).split()
        if len(value) != 1 or not value[0].isdigit():
            raise RuntimeError("请确认主应用正在运行")
        return value[0]

    initial = pid()
    # Android 主包的版本编号可能不变，另在手记核对 APK 或构建提交。
    package = shell("dumpsys", "package", APP)
    meta = {key: shell("getprop", prop) for key, prop in
            [("model", "ro.product.model"), ("sdk", "ro.build.version.sdk"), ("abi", "ro.product.cpu.abi")]}
    meta.update(case=args.case, round=args.round, version_code=number(package, r"versionCode=(\d+)"),
                total_kib=number(shell("cat", "/proc/meminfo"), r"MemTotal:\s*(\d+)"))
    print(meta)
    root = Path(__file__).resolve().parents[3] / "dev/lifestyle/runs"
    root.mkdir(parents=True,exist_ok=True)
    path = root / (datetime.now().strftime("%Y%m%d-%H%M%S-%f") + ".jsonl")
    input("准备好后回车，随即开始操作。完成时再次回车。")
    stop = threading.Event()
    start = time.monotonic()
    marks = []

    def finish():
        try:
            input()
            marks.append(time.monotonic() - start)
        finally:
            stop.set()

    rows = []
    with path.open("x", encoding="utf-8") as out:
        def record(row):
            print(json.dumps(row, ensure_ascii=False), file=out, flush=True)
        record(meta)
        threading.Thread(target=finish, daemon=True).start()
        while not stop.is_set() and time.monotonic() - start < args.seconds:
            begin = time.monotonic()
            row = dict(t_s=begin - start)
            try:
                current = pid()
                row["pid"] = current
                data = shell("dumpsys", "meminfo", current)
                if APP not in data or pid() != current:
                    raise RuntimeError("进程身份变化")
                row.update(parse(data, shell("cat", "/proc/meminfo"), shell("dumpsys", "battery")))
            except (RuntimeError, subprocess.TimeoutExpired) as exc:
                row["error"] = type(exc).__name__
            # 和结束标记保持相同精度，避免毫秒取整将最后一条有效读数排除。
            row["end_s"] = time.monotonic() - start
            record(row)
            rows.append(row)
            stop.wait(max(0, min(2 - (time.monotonic() - begin), args.seconds - (time.monotonic() - start))))
        elapsed = marks[0] if marks and marks[0] <= args.seconds else None
        stats = summary([r for r in rows if r["end_s"] <= (elapsed if elapsed is not None else args.seconds)])
        stats.update(manual_seconds=elapsed, first_pid_changed=any(r.get("pid", initial) != initial for r in rows))
        record(stats)
        print(stats, path)
        if elapsed is None:
            print("到达时限，未记录完整人工耗时。请按回车退出。")
            stop.wait()


if __name__ == "__main__":
    main()
