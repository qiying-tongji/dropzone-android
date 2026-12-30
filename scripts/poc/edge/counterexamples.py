"""按问题和重复序号还原模拟器三轮反例排名，检查优化版复跑一致性。"""
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[3]


def load(tag):
    path=ROOT/'PoC Evaluation/data'/f'counterexample-{tag}.jsonl'
    rows=[json.loads(line) for line in path.read_bytes().splitlines()]
    queries=[r for r in rows if r['type']=='query']
    values={(r['query'],r['repeat']):[hit['id'] for hit in r['hits'][:5]] for r in queries}
    if len(values)!=24 or len(queries)!=24 or len({k[0] for k in values})!=8:
        raise ValueError(path)
    return values


if __name__=='__main__':
    base,first,second=map(load,['baseline8','optimized8-run1','optimized8-run2'])
    if not base.keys()==first.keys()==second.keys():
        raise ValueError('反例题目与重复轮次未对齐')
    for key in base:
        print(key,base[key],first[key],second[key])
    print('复跑前五顺序一致',sum(first[k]==second[k] for k in first),'/',len(first))
