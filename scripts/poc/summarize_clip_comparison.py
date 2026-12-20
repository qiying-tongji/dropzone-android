"""Summarize paired Android OCR/label and Chinese-CLIP benchmark runs."""
import csv
import json
import math
from pathlib import Path
from statistics import mean

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'PoC Evaluation/data'


def percentile(values, p):
    return sorted(values)[math.ceil(len(values) * p) - 1]


def main():
    rows = [json.loads(line) for line in (DATA / 'clip-results.jsonl').read_text(encoding='utf-8').splitlines() if line]
    index = [r for r in rows if r['type'] == 'index']
    runs = [r for r in rows if r['type'] == 'query']
    first = [r for r in runs if r['repeat'] == 1]
    if len(index) != 1 or len(first) != 50 or len(runs) != 500:
        raise ValueError('Expected one index, 50 queries and 500 timed runs')
    summary = {'images': index[0]['count'], 'queries': len(first), 'timed_runs': len(runs),
               'index_ms': index[0]['index_ms'], 'clip_index_ms': index[0]['clip_index_ms'],
               'new_relevant': sum(r['new_relevant'] for r in first), 'new_wrong': sum(r['new_wrong'] for r in first)}
    for mode, key, timing in [('baseline', 'baseline_hits', 'text_ms'), ('combined', 'combined_hits', 'clip_ms')]:
        summary[mode] = {'hit_rate': mean(r[key] > 0 for r in first),
                         'precision_at_5': mean(r[key] / 5 for r in first),
                         'recall_at_5': mean(r[key] / 10 for r in first),
                         'p95_ms': percentile([r[timing] for r in runs], .95)}
    with (ROOT / 'PoC Evaluation' / 'COREL_CLIP_COMPARISON.csv').open('w', encoding='utf-8-sig', newline='') as f:
        writer = csv.writer(f)
        writer.writerow(['类别', '查询', '基线Top5', '加入CLIP Top5', '基线同类数', '组合同类数', '新增同类数', '新增异类数'])
        for r in first:
            writer.writerow([r['class'], r['query'], ' '.join(map(str, r['baseline'])), ' '.join(map(str, r['combined'])),
                             r['baseline_hits'], r['combined_hits'], r['new_relevant'], r['new_wrong']])
    (DATA / 'clip-summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
