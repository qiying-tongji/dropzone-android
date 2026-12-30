"""按原始逐图复核重算历史消融，并汇总同输入配对的本机排名实验。"""
import csv
import json
from pathlib import Path
from statistics import median
from math import ceil

PROJECT = Path(__file__).resolve().parents[3]
ROOT = PROJECT / "dev/experiments/edge"
ROOT.mkdir(exist_ok=True,parents=True)
DATA = PROJECT / "PoC Evaluation" / "data"


def read(path):
    with path.open(encoding="utf-8-sig", newline="") as src:
        return list(csv.DictReader(src))


def historical():
    rankings = {x["query"]: x for x in map(json.loads, (DATA/"independent-results.jsonl")
                .read_text(encoding="utf-8-sig").splitlines()) if x.get("repeat") == 1}
    assert len(rankings) == 50
    review = read(DATA/"human-review.csv")
    groups = {}
    for row in review:
        key = int(row["查询编号"]), row["查询"], row["方案"]
        groups.setdefault(key, [])
        if row["排名"]:
            assert int(row["排名"]) == len(groups[key])+1 <= 5 and row["判断"] in {"0","1","2"}
            groups[key].append((int(row["图片ID"]), int(row["判断"])))
    assert len(groups) == 100
    results = []
    for (i, query, mode), hits in sorted(groups.items()):
        route = "combined" if "CLIP" in mode else "baseline"
        assert rankings[query][route] == [x for x, _ in hits]
        good = [rank for rank, (_, label) in enumerate(hits, 1) if label == 2]
        tag = "待核实" if i > 45 else "无答案" if i in (20,27) else "有答案"
        if tag == "无答案":
            assert query in ("水边的鸟","黑白照片中的人物") and not good
        results.append([i, query, tag, mode, len(hits), len(good), 1/good[0] if good else 0])
    with (ROOT/"10-history.csv").open("w",encoding="utf-8-sig",newline="") as out:
        w = csv.writer(out)
        w.writerow(["编号","查询","分组","通道","返回数","完全符合","首个完全符合的倒数排名"])
        w.writerows(results)
    for mode in sorted({r[3] for r in results}):
        sample = [r for r in results if r[3] == mode and r[2] == "有答案"]
        assert len(sample) == 43
        print(mode, sum(bool(r[5]) for r in sample), sum(r[5] for r in sample),
              round(sum(r[6] for r in sample)/len(sample),4))


def routes():
    records = read(ROOT/"10-routes.csv")
    assert len(records) == 1400
    with (ROOT/"10-route-summary.csv").open("w",encoding="utf-8",newline="") as out:
        writer = csv.writer(out)
        writer.writerow(["mode","hits","hit5","p5","mrr5","new_hits_vs_fields","lost_vs_fields"])
        baseline = {r["query"] for r in records if r["mode"] == "fields" and int(r["rank"]) > 0}
        for mode in sorted({r["mode"] for r in records}):
            rows = [r for r in records if r["mode"] == mode]
            assert sorted(int(r["query"]) for r in rows) == list(range(200))
            found = {r["query"] for r in rows if int(r["rank"]) > 0}
            mrr = sum(1/int(r["rank"]) for r in rows if int(r["rank"]) > 0)/len(rows)
            row = [mode,len(found),len(found)/200,len(found)/1000,round(mrr,4),
                   len(found-baseline),len(baseline-found)]
            writer.writerow(row)
            print(*row)


def summarize():
    pairs = read(ROOT/"11-pairs.csv")
    assert len(pairs) == 320
    with (ROOT/"11-summary.csv").open("w",encoding="utf-8",newline="") as out:
        writer = csv.writer(out)
        writer.writerow(["n","pass_pct","float_MiB","full_p50_ms","full_p95_ms","topk_p50_ms","topk_p95_ms"])
        for n in [1000,5000,10000,50000]:
            for p in [1,80]:
                values = [x for x in pairs if int(x["n"])==n and int(x["pass_pct"])==p]
                assert sorted(int(x["pair"]) for x in values)==list(range(40))
                row = [n,p,round(n*768*4/2**20,2)]
                for key in ("full_ns","topk_ns"):
                    times = sorted(int(x[key])/1e6 for x in values)
                    row.extend([round(median(times),3),round(times[ceil(.95*len(times))-1],3)])
                writer.writerow(row)
                print(*row)


if __name__ == "__main__":
    historical()
    if (ROOT/"10-routes.csv").exists():
        routes()
    if (ROOT/"11-pairs.csv").exists():
        summarize()
