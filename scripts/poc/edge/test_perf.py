"""用合成样例验证采样器，测试过程中不启动 adb。"""
import json
import subprocess
import tempfile
import threading
import unittest
from pathlib import Path
from unittest.mock import patch
import perf
from perf import parse, summary


class ParseTest(unittest.TestCase):
    def test_modern(self):
        row = parse("TOTAL PSS: 123 TOTAL RSS: 579", "MemAvailable: 456 kB", "  temperature: 315\n  level: 78")
        self.assertEqual(row, dict(pss_kib=123, rss_kib=579, available_kib=456, battery_deci_c=315, battery_level=78))

    def test_legacy(self):
        self.assertEqual(parse("  TOTAL 100 30 123", "", "")["pss_kib"], 100)

    def test_no_result(self):
        self.assertIsNone(summary([parse("No process", "", "")])["peak_pss_kib"])

    def test_restart(self):
        self.assertEqual(summary([dict(pid="1", pss_kib=8), {}, dict(pid="2", pss_kib=5)]),
                         dict(samples=3, valid=2, peak_pss_kib=8, pid_changed=True,
                              min_available_kib=None, battery_delta_c=None))

    def test_environment(self):
        result = summary([dict(available_kib=150, battery_deci_c=313), {},
                          dict(available_kib=135, battery_deci_c=326)])
        self.assertEqual(135, result["min_available_kib"])
        self.assertEqual(1.3, result["battery_delta_c"])

    def test_simulated_session(self):
        """拦截全部子进程，验证设备选择、采样、落盘和敏感字段排除。"""
        ready = threading.Event()
        responses = {"pidof": "123", "dumpsys package": "versionCode=7 PRIVATE",
                     "dumpsys meminfo": "[com.bitocean.dropzone] TOTAL PSS: 1234",
                     "dumpsys battery": "temperature: 320", "cat": "MemTotal: 8192\nMemAvailable: 1200"}

        def fake_run(cmd, **kwargs):
            self.assertEqual(cmd[:4], ["adb", "-s", "SERIAL_TEST", "shell"])
            key = " ".join(cmd[4:6]) if cmd[4] == "dumpsys" else cmd[4]
            return subprocess.CompletedProcess(cmd, 0, responses.get(key, "fake").encode())

        def fake_input(prompt=""):
            if not prompt:
                ready.wait(3)

        original_print = print
        def emit(text, *args, **kwargs):
            if "file" in kwargs:
                original_print(text, *args, **kwargs)
                if '"end_s"' in text:
                    ready.set()

        with tempfile.TemporaryDirectory() as tmp, patch.object(perf, "__file__", str(Path(tmp)/"scripts/poc/edge/perf.py")), \
                patch("sys.argv", ["perf", "--serial", "SERIAL_TEST", "--case", "idle", "--round", "1"]), \
                patch("subprocess.run", fake_run), patch("builtins.input", fake_input), patch("builtins.print", emit):
            perf.main()
            raw = next((Path(tmp)/"dev/lifestyle/runs").glob("*.jsonl")).read_text(encoding="utf-8")
            self.assertNotIn("PRIVATE", raw)
            self.assertNotIn("SERIAL_TEST", raw)
            self.assertEqual(1234, json.loads(raw.splitlines()[-1])["peak_pss_kib"])
