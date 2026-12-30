"""分组评分。未复核和冒烟子集不出正式分数，错误计入分母，Agent 只检查引用和字面事实。"""
import csv, hashlib, json, sys
from pathlib import Path
from collections import defaultdict
from prepare import DATA


def contrast(pairs,truth,details):
    """同主体的反向命中单列；严格成功要求两问非空且前五无错图。"""
    ranks={r[0]:set(r[4].split()) for r in details}
    out=[]
    for p in pairs:
        base,pos,neg=(p[k] for k in ('base','positive','negative'))
        a,b,c=(set(truth[k]['ids']) for k in (base,pos,neg))
        if b & c or b | c != a or not b or not c:
            raise ValueError('正反集合与基础题不一致 '+base)
        x,y=ranks[pos],ranks[neg]
        bad=len(x & c)+len(y & b)
        total=len(x)+len(y)
        out.append(dict(**p,base_hit=bool(ranks[base]&a),positive_hit=bool(x&b),
                        negative_hit=bool(y&c),opposite=bad,returned=total,
                        violation_rate=bad/total if total else None,
                        strict_success=bool(x and y and x<=b and y<=c)))
    return dict(groups=out,paired_success=sum(r['strict_success'] for r in out)/len(out))


def evaluate(folder):
    meta=json.loads((folder/'meta.json').read_bytes())
    if meta['smoke']:
        raise ValueError('冒烟子集不计分')
    for name,key in [('manifest.csv','dataset'),('queries.json','queries'),('ground_truth.json','truth'),('pairs.json','pairs')]:
        if key in ('truth','pairs') and key not in meta:
            continue
        if hashlib.sha256((DATA/name).read_bytes()).hexdigest()!=meta[key]:
            raise ValueError('输入版本已变化')
    truth=json.loads((DATA/'ground_truth.json').read_bytes())
    qs=json.loads((DATA/'queries.json').read_bytes())
    results=[json.loads(line) for line in (folder/'output.jsonl').read_bytes().splitlines()]
    with (DATA/'manifest.csv').open(encoding='utf8') as src:
        ids={x['id'] for x in csv.DictReader(src)}
    if results[0]['indexed']!=len(ids):
        raise ValueError('索引与清单数量不一致')
    agent=meta['mode']=='agent'
    qs=[q for q in qs if agent or not q.get('parent')]
    if [x['id'] for x in results[1:]]!=[q['id'] for q in qs]:
        raise ValueError('题目不完整或乱序')
    groups=defaultdict(list)
    details=[]
    for q,r in zip(qs,results[1:]):
        label=truth[q['id']]
        relevant=set(label['ids'])
        hits=r.get('ids',[])
        if r['mode']!=meta['mode'] or not relevant<=ids or not set(hits)<=ids or len(hits)!=len(set(hits)):
            raise ValueError('模式、来源编号或去重异常 '+q['id'])
        failed='error' in r or (agent and r.get('status') not in ('Completed','WaitingUser'))
        if failed:
            hits=[]
        top=hits[:5]
        found=sorted(relevant.intersection(top))
        rank=next((i for i,x in enumerate(top,1) if x in relevant),0)
        details.append([q['id'],q['text'],label['basis'],int(failed),' '.join(top),' '.join(found),rank])
        if label['basis']=='pending':
            continue
        metrics=dict(error=int(failed))
        if relevant:
            metrics.update(hit5=int(bool(rank)),p5=len(found)/5,recall5=len(found)/len(relevant),mrr5=1/rank if rank else 0)
            if agent and label['answer']:
                metrics['literal_all']=int(not failed and r.get('status')=='Completed' and
                    all(t in r.get('answer','') for t in label['answer'].split('|')))
        elif label['basis']=='human' and q['id'] not in ('N03','N05'):
            metrics['empty_ok']=int(not failed and (r.get('status')=='WaitingUser' if agent else not hits))
        elif label['basis']=='human':
            # 相关资料存在但缺少所问事实，允许找回相关资料；人工判断是否编造。
            pass
        else:
            raise ValueError('空答案需要人工确认')
        for key,val in metrics.items():
            groups[(q['split'],q['group'],key)].append(val)
    pairs=DATA/'pairs.json'
    if pairs.exists() and not agent:
        report=contrast(json.loads(pairs.read_bytes()),truth,details)
        (folder/'contrast.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    with (folder/'details.csv').open('w',encoding='utf-8-sig',newline='') as out:
        w=csv.writer(out)
        w.writerow(['id','question','basis','failed','top5','matched','first_rank'])
        w.writerows(details)
    summary=[dict(split=s,group=g,metric=m,n=len(v),value=round(sum(v)/len(v),4)) for (s,g,m),v in groups.items()]
    (folder/'summary.json').write_text(json.dumps(summary,indent=2),encoding='utf8')
    print([r for r in summary if r['metric']=='hit5'])


if __name__=='__main__':
    evaluate(Path(sys.argv[1]))
