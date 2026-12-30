"""在同一版标注下重算两次检索，按题型对照测试题并列出进退。"""
import csv
import hashlib
import json
import sys
from pathlib import Path
from prepare import DATA
from score import evaluate


def compare(field, hybrid):
    questions = json.loads((DATA/'queries.json').read_bytes())
    truth = json.loads((DATA/'ground_truth.json').read_bytes())
    tables = []
    if (json.loads((field/'meta.json').read_bytes()).get('device') !=
            json.loads((hybrid/'meta.json').read_bytes()).get('device')):
        raise ValueError('设备或安装包不同，请分开报告')
    for folder, mode in [(field, 'field'), (hybrid, 'hybrid')]:
        if json.loads((folder/'meta.json').read_bytes())['mode'] != mode:
            raise ValueError('请依次提供 field 和 hybrid 运行目录')
        evaluate(folder)
        with (folder/'details.csv').open(encoding='utf-8-sig') as src:
            tables.append({r['id']:r for r in csv.DictReader(src)})
    rows = []
    for q in questions:
        key = q['id']
        if q['split'] != 'test' or 'parent' in q or truth[key]['basis'] == 'pending' or not truth[key]['ids']:
            continue
        a, b = (t[key] for t in tables)
        ha, hb = int(a['first_rank'] != '0'), int(b['first_rank'] != '0')
        rows.append([key,q['group'],q['text'],ha,hb,hb-ha,a['top5'],b['top5'],a['failed'],b['failed']])
    with (hybrid/'paired.csv').open('w', encoding='utf-8-sig', newline='') as out:
        writer = csv.writer(out)
        writer.writerow(['id','group','question','field_hit5','hybrid_hit5','change','field_top5','hybrid_top5','field_failed','hybrid_failed'])
        writer.writerows(rows)
    print('ground_truth',hashlib.sha256((DATA/'ground_truth.json').read_bytes()).hexdigest())
    for group in sorted({r[1] for r in rows}) + ['all']:
        subset = [r for r in rows if group in ('all',r[1])]
        print(group, 'n', len(subset), 'field', sum(r[3] for r in subset), 'hybrid', sum(r[4] for r in subset),
              'gained', [r[0] for r in subset if r[5]>0], 'lost', [r[0] for r in subset if r[5]<0])


if __name__ == '__main__':
    compare(Path(sys.argv[1]), Path(sys.argv[2]))
