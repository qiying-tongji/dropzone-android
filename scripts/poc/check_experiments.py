"""CI 离线入口。只读取公开样本，重算历史结果时使用临时副本。"""
import csv
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]
POC = ROOT / 'scripts/poc'


def run(*args, profile='v1'):
    subprocess.run([sys.executable, *args], cwd=ROOT, check=True,
                   env=dict(os.environ, DZ_LIFESTYLE=profile, PYTHONUTF8='1'))


def main():
    run('-m', 'unittest', 'discover', '-s', 'scripts/poc/edge')
    run(POC/'edge/counterexamples.py')
    run(POC/'edge/report_edge.py')
    for name in ('v1', 'contrast'):
        run(POC/'lifestyle/test_lifestyle.py', profile=name)
    source = ROOT/'experiments/模拟器/05_生活化检索/results'
    with tempfile.TemporaryDirectory() as folder:
        temp = Path(folder)/'replay'
        shutil.copytree(source, temp)
        run(POC/'lifestyle/compare.py', temp/'field', temp/'hybrid')
        for mode in ('field','hybrid'):
            def summary(root):
                return json.loads((root/mode/'summary.json').read_bytes())
            if summary(source) != summary(temp):
                raise ValueError('历史评分不一致 '+mode)
        with (temp/'hybrid/paired.csv').open(encoding='utf-8-sig') as stream:
            rows=list(csv.DictReader(stream))
        if (len(rows),sum(int(r['field_hit5']) for r in rows),sum(int(r['hybrid_hit5']) for r in rows)) != (40,20,26):
            raise ValueError('历史对照分母或结果发生变化')
    print('公开数据与历史评分通过')


if __name__ == '__main__':
    main()
