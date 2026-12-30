"""从 COCO val2017 按主要目标抽样，或按仓库固定清单校验并下载原图。"""
import csv, hashlib, io, json, random, sys, time, os
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from collections import defaultdict
import requests
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
LIBRARY = ROOT / 'PoC Evaluation/lifestyle'
PROFILE = os.getenv('DZ_LIFESTYLE','v1')
if PROFILE not in ('v1','contrast','private'):
    raise ValueError('DZ_LIFESTYLE 应为 v1、contrast 或 private')
DATA = LIBRARY if PROFILE == 'v1' else LIBRARY / PROFILE
WORK = ROOT / 'dev/lifestyle'
CACHE = WORK / 'coco'
BASE = 'https://s3.amazonaws.com/images.cocodataset.org/val2017/'


def local_image(row):
    """截图仅供本机评测，文件路径不得越出相应图库。"""
    if row['url']:
        return CACHE/(str(int(row['id']))+'.jpg')
    folder = 'real' if PROFILE=='private' and row['group']=='real' else 'synthetic'
    path = (LIBRARY/row['source']).resolve()
    if not path.is_relative_to((LIBRARY/folder).resolve()):
        raise ValueError(row['id'])
    return path
GROUPS = {
    'food': 'pizza sandwich cake donut banana apple orange broccoli carrot hot_dog',
    'animal': 'cat dog bird horse sheep cow',
    'transport': 'car bicycle motorcycle bus train boat',
    'sport': 'skateboard surfboard sports_ball tennis_racket skis kite',
    'daily': 'laptop cell_phone book chair couch bed clock umbrella',
    'street': 'traffic_light stop_sign backpack suitcase handbag truck',
    'other': 'vase scissors teddy_bear toilet refrigerator microwave',
}


def dump(name, value):
    (DATA/name).write_text(json.dumps(value, ensure_ascii=False, indent=2)+'\n',encoding='utf8')


def sample():
    raw = json.loads((WORK/'instances.json').read_bytes())
    labels = {x['id']:x['name'] for x in raw['categories']}
    images = {x['id']:x for x in raw['images']}
    tags = defaultdict(dict)
    for a in raw['annotations']:
        i = a['image_id']
        name = labels[a['category_id']]
        frac = a['area']/(images[i]['width']*images[i]['height'])
        tags[i][name] = max(tags[i].get(name,0),frac)
    rng = random.Random(20261230)
    ids = sorted(tags)
    rng.shuffle(ids)
    chosen = {}
    for group,names in GROUPS.items():
        for key in names.split():
            name = key.replace('_',' ')
            pool = [i for i in ids if i not in chosen and name in tags[i]]
            pool.sort(key=lambda i:tags[i][name] < .035)
            for i in pool[:5]:
                chosen[i] = (group,name)
    rows = []
    for i,(group,subject) in chosen.items():
        im = images[i]
        rows.append(dict(id=str(i),group=group,subject=subject,tags='|'.join(sorted(tags[i])),
                         url=BASE+im['file_name'],source=im['flickr_url'],license_id=im['license'],sha256=''))
    dump('licenses.json',raw['licenses'])
    return rows


def fetch(row):
    i = int(row['id'])
    path = CACHE/f'{i}.jpg'
    url = row['url']
    if url not in [BASE.replace('val2017', split)+f'{i:012d}.jpg' for split in ('val2017','train2017')]:
        raise ValueError(i)
    for k in range(4):
        try:
            if path.exists():
                b = path.read_bytes()
            else:
                r = requests.get(url,timeout=(8,25))
                r.raise_for_status()
                b = r.content
            h = hashlib.sha256(b).hexdigest()
            if row['sha256'] and h != row['sha256']:
                raise ValueError('hash mismatch '+str(i))
            with Image.open(io.BytesIO(b)) as im:
                if im.format != 'JPEG':
                    raise ValueError(i)
                im.verify()
            if not path.exists():
                path.write_bytes(b)
            row['sha256'] = h
            return
        except requests.RequestException:
            time.sleep(k+1)
    raise RuntimeError(i)


if __name__ == '__main__':
    CACHE.mkdir(exist_ok=True,parents=True)
    DATA.mkdir(exist_ok=True,parents=True)
    new = '--sample' in sys.argv
    if new and PROFILE!='v1':
        raise ValueError('仅 v1 可重新抽样')
    if new:
        rows = sample()
    else:
        with (DATA/'manifest.csv').open(encoding='utf8') as f:
            rows = [r for r in csv.DictReader(f) if r['url']]
    with ThreadPoolExecutor(12) as pool:
        list(pool.map(fetch,rows))
    if len({r['sha256'] for r in rows}) != len(rows):
        raise ValueError('duplicate')
    if new:
        (WORK/'rows.json').write_text(json.dumps(rows),encoding='utf8')
    print('COCO verified:',len(rows))
