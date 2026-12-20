# -*- coding: utf-8 -*-
"""Summarize measured Android search page latency."""
import json
import math
from pathlib import Path
from statistics import median

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'PoC Evaluation/data/page-latency.json'


def main():
    rows = json.loads(DATA.read_text(encoding='utf-8'))
    if len(rows) != 40:
        raise ValueError('Expected 40 page measurements')
    result = {}
    for mode in ('text', 'visual'):
        runs = [r for r in rows if r['mode'] == mode]
        if len(runs) != 20:
            raise ValueError(f'Expected 20 measurements for {mode}')
        warm = sorted(r['elapsed_ms'] for r in runs[1:])
        result[mode] = {'first_ms': round(runs[0]['elapsed_ms'], 2), 'warm_count': len(warm),
                        'warm_median_ms': round(median(warm), 2),
                        'warm_p95_ms': round(warm[math.ceil(.95 * len(warm)) - 1], 2),
                        'warm_max_ms': round(warm[-1], 2),
                        'result_counts': [r['count'] for r in runs[:5]]}
    (DATA.parent / 'page-latency-summary.json').write_text(json.dumps(result, indent=2), encoding='utf-8')
    print(json.dumps(result))


if __name__ == '__main__':
    main()
