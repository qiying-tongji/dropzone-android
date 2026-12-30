"""离线检查库、题目、隔离输入和评分分母，不访问手机。"""
import csv, hashlib, json, tempfile, unittest, zipfile
from pathlib import Path
from unittest.mock import patch
import run
import score
import report
from prepare import DATA, CACHE, PROFILE, local_image


class LifestyleTest(unittest.TestCase):
    def test_comparison_rejects_incompatible_devices(self):
        with tempfile.TemporaryDirectory() as folder:
            paths=[Path(folder)/name for name in ('phone1','phone2')]
            for p in paths:
                p.mkdir()
                (p/'meta.json').write_text(json.dumps(dict(smoke=False,device=dict(platform='physical',model=p.name))))
            with self.assertRaises(ValueError):
                report.report(paths)

    def test_agent_form(self):
        with tempfile.TemporaryDirectory() as folder,patch.object(report,'DATA',Path(folder)),patch.object(report,'evaluate'):
            p=Path(folder)
            (p/'meta.json').write_text('{"mode":"agent"}')
            (p/'ground_truth.json').write_text(json.dumps({k:dict(ids=[],basis='human') for k in ('N03','N05')}))
            rows=[dict(indexed=2,ms=1000),dict(id='N03',status='Completed',ms=12),dict(id='N05',error='timeout',ms=180)]
            (p/'output.jsonl').write_text('\n'.join(map(json.dumps,rows)))
            data=report.summarize(p)
            self.assertEqual((data['p95_ms'],data['errors']),(12,1))
            with (p/'review.csv').open(encoding='utf-8-sig') as stream:
                a,b=csv.DictReader(stream)
            self.assertEqual((a['truth'],b['truth'],b['result']),('yes','no','fail'))
    def test_device_type_guard(self):
        def fake(*args,**kwargs):
            return b'1' if args[-1]=='ro.kernel.qemu' else b''
        with self.assertRaises(ValueError):
            run.device_info(fake,True)
        with self.assertRaises(ValueError):
            run.device_info(lambda *a,**k:b'',False)

    def test_version(self):
        if PROFILE=='v1':
            return
        version=json.loads((DATA/'version.json').read_bytes())
        self.assertEqual(set(version['files']),{'manifest.csv','queries.json','ground_truth.json','pairs.json'})
        for name,expected in version['files'].items():
            self.assertEqual(hashlib.sha256((DATA/name).read_bytes()).hexdigest(),expected,name)
        truth=json.loads((DATA/'ground_truth.json').read_bytes())
        self.assertEqual(set(version['reviewed']),{k for k,v in truth.items() if v['basis']=='human'})

    def test_opposite_hits_and_empty_are_not_success(self):
        pairs=[dict(base='A',positive='P',negative='N')]
        truth={k:dict(ids=v.split()) for k,v in [('A','1 2'),('P','1'),('N','2')]}
        for x,y,success,rate in [('1','2',1,0),('1 2','1 2',0,.5),('','',0,None),('3','2',0,0)]:
            result=score.contrast(pairs,truth,[[k,None,None,None,v] for k,v in [('A','1'),('P',x),('N',y)]])
            self.assertEqual(result['paired_success'],success)
            self.assertEqual(result['groups'][0]['violation_rate'],rate)

    def test_manifest_and_answers(self):
        with (DATA/'manifest.csv').open(encoding='utf8') as f:
            rows=list(csv.DictReader(f))
        ids={r['id'] for r in rows}
        self.assertEqual(len(ids),len(rows))
        if PROFILE=='v1':
            self.assertEqual(len(ids),300)
        self.assertEqual(len({r['sha256'] for r in rows}),len(rows))
        for r in rows:
            if not r['url']:
                self.assertEqual(hashlib.sha256(local_image(r).read_bytes()).hexdigest(), r['sha256'])
        questions=json.loads((DATA/'queries.json').read_bytes())
        truth=json.loads((DATA/'ground_truth.json').read_bytes())
        if (DATA/'pairs.json').exists():
            pairs=json.loads((DATA/'pairs.json').read_bytes())
            self.assertEqual(len(pairs),15)
            result=score.contrast(pairs,truth,[[k,None,None,None,' '.join(v['ids'][:5])] for k,v in truth.items()])
            self.assertEqual(result['paired_success'],1)
        self.assertEqual(len(questions),len(truth))
        self.assertEqual({q['id'] for q in questions},set(truth))
        previous={}
        for q in questions:
            label=truth[q['id']]
            self.assertTrue(set(label['ids'])<=ids)
            self.assertEqual(len(label['ids']),len(set(label['ids'])))
            self.assertIn(label['basis'],{'pending','coco','fixture','human','visual'})
            if 'parent' in q:
                self.assertEqual(previous[q['parent']],q['split'])
            previous[q['id']]=q['split']

    def test_answer_key_stays_off_device(self):
        # 离线 CI 只打包仓库自带的合成图，本机全量检查仍覆盖公开原图。
        with tempfile.TemporaryDirectory() as folder,patch.object(run,'DATA',Path(folder)):
            with (DATA/'manifest.csv').open(encoding='utf8') as f:
                rows=list(csv.DictReader(f))
            if not CACHE.exists():
                rows=[r for r in rows if r['group']=='synthetic']
            with (Path(folder)/'manifest.csv').open('w',encoding='utf8',newline='') as stream:
                w=csv.DictWriter(stream,fieldnames=list(rows[0]))
                w.writeheader()
                w.writerows(rows)
            (Path(folder)/'queries.json').write_bytes((DATA/'queries.json').read_bytes())
            path=Path(folder)/'input.zip'
            qs=run.pack(path,'agent',False)
            with zipfile.ZipFile(path) as z:
                self.assertEqual(len(z.namelist()),len(rows)+1)
                self.assertTrue(all(i.endswith('.jpg') or i=='run.json' for i in z.namelist()))
                sent=json.loads(z.read('run.json'))['queries']
                self.assertEqual(len(qs),len(sent))
                self.assertTrue(all(set(q)<={'id','text','parent'} for q in sent))

    def test_failures_and_pending_are_not_correct_refusals(self):
        with tempfile.TemporaryDirectory() as folder,patch.object(score,'DATA',Path(folder)):
            p=Path(folder)
            (p/'manifest.csv').write_text('id\n1\n',encoding='utf8')
            queries=[dict(id=str(i),group='g',split='test',text='x') for i in range(4)]
            (p/'queries.json').write_text(json.dumps(queries))
            truth={str(i):dict(ids=['1'] if i<2 else [],basis='human' if i<3 else 'pending',answer='') for i in range(4)}
            (p/'ground_truth.json').write_text(json.dumps(truth))
            meta=dict(smoke=False,mode='field',dataset=hashlib.sha256((p/'manifest.csv').read_bytes()).hexdigest(),
                      queries=hashlib.sha256((p/'queries.json').read_bytes()).hexdigest())
            (p/'meta.json').write_text(json.dumps(meta))
            results=[{'indexed':1}]+[dict(id=str(i),mode='field',ids=['1']) if i==0 else
                                      dict(id=str(i),mode='field',error='timeout') for i in range(4)]
            (p/'output.jsonl').write_text('\n'.join(map(json.dumps,results)))
            score.evaluate(p)
            summary={r['metric']:r for r in json.loads((p/'summary.json').read_bytes())}
            self.assertEqual(summary['hit5']['value'],.5)
            self.assertEqual(summary['error']['n'],3)
            self.assertEqual(summary['empty_ok']['value'],0)


if __name__=='__main__':
    unittest.main()
