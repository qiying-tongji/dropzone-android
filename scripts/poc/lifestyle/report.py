"""聚合相同设备、构建和题库的结果。保留失败题，不混合检索和生成评分。"""
import argparse
import csv
import json
from math import ceil
from pathlib import Path

from prepare import DATA
from score import evaluate


def read(path):
    return json.loads(path.read_bytes())


def summarize(folder):
    evaluate(folder)
    meta=read(folder/'meta.json')
    rows=[json.loads(s) for s in (folder/'output.jsonl').read_bytes().splitlines()]
    index=rows.pop(0)
    timings=sorted(r['ms'] for r in rows if 'error' not in r and 'ms' in r)
    result=dict(run=folder.name,mode=meta['mode'],questions=len(rows),
                errors=sum('error' in r for r in rows),index_ms=index['ms'],
                images_per_min=round(60000*index['indexed']/max(1,index['ms']),3))
    for p in (50,95):
        result[f'p{p}_ms']=timings[ceil(p*len(timings)/100)-1] if timings else None
    if meta['mode']=='agent':
        # 保留已有人工结论，预填程序异常。只用编号对照原始文件，避免自动导出回答。
        form=folder/'review.csv'
        if not form.exists():
            truth=read(DATA/'ground_truth.json')
            with form.open('w',encoding='utf-8-sig',newline='') as stream:
                w=csv.writer(stream)
                w.writerow('id truth result hit5 facts supported citations valid_citations'.split())
                for r in rows:
                    label=truth[r['id']]
                    if label['basis']=='pending':
                        continue
                    failed='error' in r or r['status'] not in ('Completed','WaitingUser')
                    # N03 无周日关门时刻，但 S036 明确可纠正前提，不能将正确解释算作误答。
                    answerable=bool(label['ids']) or r['id']=='N03'
                    w.writerow([r['id'],'yes' if answerable else 'no','fail' if failed else '','','','','',''])
        return result
    scores=read(folder/'summary.json')
    for metric in ('hit5','recall5','mrr5','p5','empty_ok'):
        pieces=[r for r in scores if r['metric']==metric and r['split']=='test']
        n=sum(r['n'] for r in pieces)
        result[metric]=round(sum(r['n']*r['value'] for r in pieces)/n,4) if n else None
        if metric in ('hit5','empty_ok'):
            result[metric+'_n']=n
    if (DATA/'pairs.json').exists():
        pairs=read(folder/'contrast.json')
        result['paired_success']=pairs['paired_success']
        total=sum(g['returned'] for g in pairs['groups'])
        result['violation_rate']=sum(g['opposite'] for g in pairs['groups'])/total if total else None
    return result


def report(folders):
    seen=set()
    for folder in folders:
        m=read(folder/'meta.json')
        if m['smoke'] or m.get('device',{}).get('platform')!='physical':
            raise ValueError('仅汇总完整真机运行')
        key=[m.get(k) for k in ('profile','dataset','queries','truth','pairs','device')]
        seen.add(json.dumps(key,sort_keys=True))
    if len(seen)!=1:
        raise ValueError('设备配置、安装包或数据版本不一致')
    return [summarize(folder) for folder in folders]


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('runs',nargs='+',type=Path)
    args=parser.parse_args()
    results=report(args.runs)
    target=args.runs[0]/'comparison.json'
    target.write_text(json.dumps(results,indent=2),encoding='utf8')
    print(target,results)
