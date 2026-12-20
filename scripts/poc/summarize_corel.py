"""Summarize the debug Android Corel benchmark JSONL."""
import argparse
import json
import math
from pathlib import Path
from statistics import mean


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("results", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    rows = [json.loads(line) for line in args.results.read_text(encoding="utf-8").splitlines() if line.strip()]
    index = [r for r in rows if r["type"] == "index"]
    if len(index) != 1:
        raise ValueError("Expected exactly one index record")
    queries = [r for r in rows if r["type"] == "query"]
    skipped = [r["class"] for r in rows if r["type"] == "skipped"]
    if not queries:
        raise ValueError("No queries completed")
    first = {}
    for row in queries:
        first.setdefault(row["class"], row)
    times = sorted(r["query_ms"] for r in queries)
    examples = list(first.values())
    summary = {
        "images": index[0]["count"],
        "index_ms": index[0]["index_ms"],
        "evaluated_classes": len(examples),
        "skipped_classes": skipped,
        "timed_runs": len(queries),
        "precision_at_5": mean(r["relevant_hits"] / 5 for r in examples),
        "recall_at_5": mean(r["relevant_hits"] / r["relevant_total"] for r in examples),
        "top5_query_hit_rate": mean(r["relevant_hits"] > 0 for r in examples),
        "p95_query_ms": times[math.ceil(.95 * len(times)) - 1],
        "mean_query_ms": mean(times),
        "zero_hit_examples": [r for r in examples if r["relevant_hits"] == 0],
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in summary.items() if k != "zero_hit_examples"}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
