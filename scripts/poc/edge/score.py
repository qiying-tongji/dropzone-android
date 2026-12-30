"""按人工判定统计检索和回答结果，空白行视为待测，不把缺失值当成零。"""
import csv
import json
import sys
from pathlib import Path


def evaluate(rows):
    counts = dict(pending=0, failures=0, answered_set=0, empty_set=0, hits=0,
                  observed=0, refused=0, correct_refusal=0, false_yes=0,
                  facts=0, supported=0, correct=0,citations=0,valid_citations=0)
    seen = set()
    for row in rows:
        key = row["id"].strip()
        if not key or key in seen:
            raise ValueError(f"题号为空或重复 {key}")
        seen.add(key)
        truth = row["truth"].strip()
        result = row["result"].strip()
        if not result:
            counts["pending"] += 1
            continue
        if truth not in ("yes", "no") or result not in ("correct", "wrong", "ask", "fail"):
            raise ValueError(f"{key} 真值或结论无效")
        hit = row["hit5"].strip()
        if hit and (truth != "yes" or hit not in ("0", "1")):
            raise ValueError(f"{key} 仅有答案且能观察候选时填写 0 或 1")
        if truth == "no" and result == "correct":
            raise ValueError(f"{key} 无答案题正确拒答请填 ask")
        if hit:
            counts["observed"] += 1
            counts["hits"] += int(hit)
        if result == "fail":
            counts["failures"] += 1
        if truth == "yes":
            counts["answered_set"] += 1
            counts["refused"] += result == "ask"
            counts["correct"] += result == "correct"
        else:
            counts["empty_set"] += 1
            counts["correct_refusal"] += result == "ask"
            counts["false_yes"] += result == "wrong"
        facts, supported = row["facts"].strip(), row["supported"].strip()
        if bool(facts) != bool(supported) or not 0 <= int(supported or 0) <= int(facts or 0):
            raise ValueError(f"{key} 事实标注无效")
        counts["facts"] += int(facts or 0)
        counts["supported"] += int(supported or 0)
        refs, valid = row.get("citations","").strip(), row.get("valid_citations","").strip()
        if bool(refs)!=bool(valid) or not 0<=int(valid or 0)<=int(refs or 0):
            raise ValueError(f"{key} 引用计数无效")
        counts["citations"] += int(refs or 0)
        counts["valid_citations"] += int(valid or 0)

    def ratio(a, b):
        return round(counts[a] / counts[b], 4) if counts[b] else None

    return dict(counts=counts, hit5=ratio("hits", "observed"),
                answer_accuracy=ratio("correct","answered_set"), false_refusal=ratio("refused", "answered_set"),
                correct_refusal=ratio("correct_refusal", "empty_set"),
                false_yes=ratio("false_yes", "empty_set"),
                citation_precision=ratio("valid_citations","citations"),
                fidelity=ratio("supported", "facts"))


if __name__ == "__main__":
    with Path(sys.argv[1]).open(encoding="utf-8-sig", newline="") as stream:
        print(json.dumps(evaluate(csv.DictReader(stream)), indent=2))
