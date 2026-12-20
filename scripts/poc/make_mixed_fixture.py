# -*- coding: utf-8 -*-
"""Generate a deterministic cross-source retrieval fixture with explicit relevance."""
import json
from pathlib import Path

TOPICS = [
    '咖啡豆', '音乐会', '西湖', '登山', '图书馆', '生日蛋糕', '植物园', '火车站', '海边', '博物馆',
    '滑雪', '羽毛球', '读书会', '毕业典礼', '樱花', '露营', '摄影展', '游泳池', '面包店', '动物园',
    '自行车', '灯塔', '瀑布', '城堡', '烟花', '彩虹', '桥梁', '沙漠', '雪山', '森林',
    '火锅', '饺子', '茶馆', '冰川', '古镇', '游乐园', '音乐厅', '画展', '樱桃', '葡萄',
    '熊猫', '海豚', '蝴蝶', '企鹅', '孔雀', '长颈鹿', '考古', '天文台', '水族馆', '运动场',
]
ROOT = Path(__file__).resolve().parents[2]


def main():
    items, queries = [], []
    kinds = ('text', 'link', 'journal', 'event', 'photo')
    for topic_index, topic in enumerate(TOPICS):
        relevant = []
        for offset in range(20):
            ident = topic_index * 20 + offset + 1
            kind = kinds[offset % 5]
            row = dict(id=ident, kind=kind, title=f'归档 {ident}', body='归档说明',
                       uri=f'https://example.com/item/{ident}' if kind == 'link' else '',
                       date='2026-05-12', tags='', ocr='', labels='', labelsEn='')
            if offset < 5:
                relevant.append(ident)
                if kind == 'photo':
                    row['ocr' if topic_index % 2 == 0 else 'labels'] = topic
                elif kind == 'text':
                    row['title'] = topic
                else:
                    row['body'] = topic
            items.append(row)
        queries.append(dict(id=f'q{topic_index+1:02}', text=topic, relevant=relevant))
    for i, term in enumerate(('月球咖啡馆', '火星草莓园', '海底火车站', '紫色企鹅园', '木星博物馆')):
        queries.append(dict(id=f'n{i+1:02}', text=term, relevant=[]))
    output = ROOT / 'scripts/poc/mixed-fixture.json'
    output.write_text(json.dumps({'version': 1, 'items': items, 'queries': queries},
                                 ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
    print(f'{len(items)} items, {len(queries)} queries')


if __name__ == '__main__':
    main()
