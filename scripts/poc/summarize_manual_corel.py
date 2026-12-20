"""Summarize the manual-query Android baseline using class membership as a proxy."""
import csv
import json
import math
from pathlib import Path
from statistics import mean

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'PoC Evaluation/data'


def main():
    rows = [json.loads(line) for line in (DATA / 'manual-results.jsonl').read_text(encoding='utf-8').splitlines() if line]
    index = [r for r in rows if r['type'] == 'index']
    queries = [r for r in rows if r['type'] == 'query']
    first = [r for r in queries if r['repeat'] == 1]
    if len(index) != 1 or len(first) != 50 or len(queries) != 500:
        raise ValueError('Expected one index, 50 queries and 500 timed runs')
    times = sorted(r['query_ms'] for r in queries)
    summary = dict(images=index[0]['count'], queries=len(first), timed_runs=len(queries),
                   index_ms=index[0]['index_ms'], hit_rate=mean(r['relevant_hits'] > 0 for r in first),
                   precision_at_5=mean(r['relevant_hits'] / 5 for r in first),
                   recall_at_5=mean(r['relevant_hits'] / r['relevant_total'] for r in first),
                   p95_ms=times[math.ceil(.95 * len(times)) - 1],
                   empty_results=sum(not r['results'] for r in first))
    with (ROOT / 'PoC Evaluation' / 'COREL_MANUAL_BASELINE.csv').open('w', encoding='utf-8-sig', newline='') as f:
        writer = csv.writer(f)
        writer.writerow(['类别', '查询', 'Top5同类数', '同类总数', '返回ID', '首次计时ms'])
        for r in first:
            writer.writerow([r['class'], r['query'], r['relevant_hits'], r['relevant_total'],
                             ' '.join(map(str, r['results'])), r['query_ms']])
    (DATA / 'manual-summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(summary, indent=2))


if __name__ == '__main__':
    main()
