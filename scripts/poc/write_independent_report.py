# -*- coding: utf-8 -*-
"""Verify human judgments against Android rankings and write summary data."""
import argparse
import csv
import json
from collections import Counter
from pathlib import Path
from statistics import mean

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'PoC Evaluation/data'
METHODS = ('OCR+标签', 'OCR+标签+CLIP')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('review', type=Path)
    args = parser.parse_args()
    raw = [json.loads(s) for s in (DATA / 'independent-results.jsonl').read_text(encoding='utf-8').splitlines()]
    expected = [r for r in raw if r['type'] == 'query' and r['repeat'] == 1]
    with args.review.open(encoding='utf-8-sig', newline='') as f:
        rows = list(csv.DictReader(f))
    groups = {}
    notes = {}
    for r in rows:
        key = (int(r['查询编号']) - 1, r['方案'])
        if key[1] not in METHODS or not 0 <= key[0] < len(expected):
            raise ValueError(f'Invalid query or method: {key}')
        ref = expected[key[0]]
        if r['备注']:
            notes[key[0]] = r['备注']
        if r['查询'] != ref['query'] or r['类型'] != ref['category']:
            raise ValueError(f'Query mismatch: {key}')
        entries = groups.setdefault(key, {})
        rank = int(r['排名']) if r['排名'] else 0
        if rank in entries:
            raise ValueError(f'Duplicate rank: {key}, {rank}')
        if rank:
            if not r['判断'] in ('0', '1', '2'):
                raise ValueError(f'Missing judgment: {key}, {rank}')
            entries[rank] = (int(r['图片ID']), int(r['判断']))
        else:
            entries[0] = (None, None)
    scores = {}
    for i, ref in enumerate(expected):
        for method, field in zip(METHODS, ('baseline', 'combined')):
            entries = groups.get((i, method))
            if entries is None:
                raise ValueError(f'Missing method: {i}, {method}')
            actual = [entries[k][0] for k in sorted(entries) if k]
            if actual != ref[field] or (not actual and set(entries) != {0}):
                raise ValueError(f'Ranking mismatch: {i}, {method}')
            scores[i, method] = [entries[k][1] for k in sorted(entries) if k]
    def metrics(indices, method):
        values = [scores[i, method] for i in indices]
        return (sum(2 in v for v in values), sum(v.count(2) for v in values),
                sum(v.count(1) for v in values), sum(v.count(0) for v in values))
    eligible = [i for i, r in enumerate(expected) if r['category'] != '可能无结果']
    excluded = [i for i, r in enumerate(expected) if r['category'] == '可能无结果']
    totals = [metrics(eligible, m) for m in METHODS]
    n, k = len(eligible), 5 * len(eligible)
    wins = sum(2 not in scores[i, METHODS[0]] and 2 in scores[i, METHODS[1]] for i in eligible)
    losses = sum(2 in scores[i, METHODS[0]] and 2 not in scores[i, METHODS[1]] for i in eligible)
    (DATA / 'human-review-summary.json').write_text(json.dumps({
        'eligible_queries': n, 'excluded_queries': len(excluded),
        'baseline': {'hit_queries': totals[0][0], 'fully_relevant': totals[0][1],
                     'partial': totals[0][2], 'irrelevant': totals[0][3]},
        'combined': {'hit_queries': totals[1][0], 'fully_relevant': totals[1][1],
                     'partial': totals[1][2], 'irrelevant': totals[1][3]},
        'new_hit_queries': wins, 'lost_hit_queries': losses,
    }, ensure_ascii=False, indent=2), encoding='utf-8')
    with (ROOT / 'PoC Evaluation' / 'COREL_INDEPENDENT_SUMMARY.csv').open('w', encoding='utf-8-sig', newline='') as f:
        writer = csv.writer(f)
        writer.writerow(['查询编号', '类型', '查询', '纳入相关性指标', '基线完全', '基线部分', '基线不符',
                         'CLIP完全', 'CLIP部分', 'CLIP不符', '备注'])
        for i, ref in enumerate(expected):
            a, b = (scores[i, m] for m in METHODS)
            writer.writerow([i+1, ref['category'], ref['query'], '是' if i in eligible else '否',
                             a.count(2), a.count(1), a.count(0), b.count(2), b.count(1), b.count(0), notes.get(i, '')])
    print(json.dumps({'queries': len(expected), 'baseline': totals[0], 'combined': totals[1], 'wins': wins, 'losses': losses}))


if __name__ == '__main__':
    main()
