"""Summarize the CSV exported by COREL_INDEPENDENT_REVIEW.html."""
import argparse
import csv
import json
from collections import defaultdict
from pathlib import Path
from statistics import mean


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('review', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    with args.review.open(encoding='utf-8-sig', newline='') as f:
        rows = list(csv.DictReader(f))
    queries = defaultdict(dict)
    metadata = {}
    votes = {}
    for r in rows:
        q, method = int(r['查询编号']), r['方案']
        if method not in ('OCR+标签', 'OCR+标签+CLIP'):
            raise ValueError(f'Unknown method: {method}')
        metadata[q] = (r['类型'], r['查询'])
        results = queries[q].setdefault(method, {})
        if not r['图片ID']:
            continue
        rank, image, vote = int(r['排名']), r['图片ID'], r['判断']
        if vote not in ('0', '1', '2'):
            raise ValueError(f'Unreviewed image: query {q}, image {image}')
        if rank in results or not 1 <= rank <= 5:
            raise ValueError(f'Invalid rank: query {q}, {method}, {rank}')
        if (q, image) in votes and votes[q, image] != vote:
            raise ValueError(f'Conflicting judgment: query {q}, image {image}')
        votes[q, image] = vote
        results[rank] = int(vote)
    if len(queries) != 50 or any(len(v) != 2 for v in queries.values()):
        raise ValueError('Expected both methods for all 50 queries')
    summary = {}
    for method in ('OCR+标签', 'OCR+标签+CLIP'):
        scores = [q[method] for q in queries.values()]
        summary[method] = {'queries': len(scores),
                           'strict_hit_at_5': mean(2 in s.values() for s in scores),
                           'strict_precision_at_5': mean(sum(v == 2 for v in s.values()) / 5 for s in scores),
                           'partial_results': sum(v == 1 for s in scores for v in s.values()),
                           'irrelevant_results': sum(v == 0 for s in scores for v in s.values())}
    args.output.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
