# -*- coding: utf-8 -*-
"""Validate and summarize the Android mixed-source search run."""
import csv
import json
import math
from pathlib import Path
from statistics import mean

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'PoC Evaluation/data'


def main():
    fixture = json.loads((ROOT / 'scripts/poc/mixed-fixture.json').read_text(encoding='utf-8'))
    raw = [json.loads(s) for s in (DATA / 'mixed-results.jsonl').read_text(encoding='utf-8').splitlines()]
    queries = {q['id']: q for q in fixture['queries']}
    runs = [r for r in raw if r['type'] == 'query']
    if len(runs) != len(queries) * 2 * 10:
        raise ValueError('Incomplete query runs')
    by_key = {}
    for r in runs:
        key = r['mode'], r['query_id']
        by_key.setdefault(key, []).append(r)
    positive = [q for q in queries.values() if q['relevant']]
    negative = [q for q in queries.values() if not q['relevant']]
    summary = {'items': len(fixture['items']), 'positive_queries': len(positive),
               'negative_queries': len(negative), 'environment': raw[0],
               'sampled_peak_pss_kb': next(r['sampled_peak_pss_kb'] for r in raw if r['type'] == 'memory')}
    for mode in ('text', 'ocr_labels'):
        first = {}
        for q in queries:
            group = by_key[mode, q]
            if sorted(r['repeat'] for r in group) != list(range(1, 11)):
                raise ValueError(f'Invalid repeats: {mode}, {q}')
            if len({tuple(r['results']) for r in group}) != 1:
                raise ValueError(f'Unstable rankings: {mode}, {q}')
            first[q] = group[0]['results']
        times = sorted(r['query_ms'] for r in runs if r['mode'] == mode)
        summary[mode] = {
            'recall_at_5': mean(len(set(first[q['id']]) & set(q['relevant'])) / len(q['relevant']) for q in positive),
            'hit_at_5': mean(bool(set(first[q['id']]) & set(q['relevant'])) for q in positive),
            'negative_false_return': sum(bool(first[q['id']]) for q in negative),
            'p95_ms': times[math.ceil(.95 * len(times)) - 1],
        }
    added = lost = wrong = 0
    with (ROOT / 'PoC Evaluation' / 'MIXED_SEARCH_RESULTS.csv').open('w', encoding='utf-8-sig', newline='') as f:
        writer = csv.writer(f)
        writer.writerow(['查询ID', '查询', '相关ID', '原始字段Top5', 'OCR标签Top5', '新增相关', '新增不相关'])
        for q in queries.values():
            ranked_a = by_key['text', q['id']][0]['results']
            ranked_b = by_key['ocr_labels', q['id']][0]['results']
            a, b = set(ranked_a), set(ranked_b)
            gold = set(q['relevant'])
            added += len((b - a) & gold)
            lost += len((a - b) & gold)
            wrong += len((b - a) - gold)
            writer.writerow([q['id'], q['text'], ' '.join(map(str, q['relevant'])),
                             ' '.join(map(str, ranked_a)), ' '.join(map(str, ranked_b)),
                             len((b - a) & gold), len((b - a) - gold)])
    summary.update(added_relevant=added, lost_relevant=lost, added_nonrelevant=wrong)
    (DATA / 'mixed-summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(summary, ensure_ascii=True))


if __name__ == '__main__':
    main()
