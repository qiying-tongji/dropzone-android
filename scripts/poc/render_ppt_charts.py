# -*- coding: utf-8 -*-
"""Create editable SVG charts from measured PoC summaries."""
import json
from html import escape
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'PoC Evaluation/data'
OUT = ROOT / 'PoC Evaluation/charts'
BLUE, GREEN = '#476b9b', '#16856a'


def chart(filename, title, subtitle, rows, maximum, unit):
    height = 130 + 105 * len(rows)
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="960" height="{height}" viewBox="0 0 960 {height}">',
             f'<rect width="960" height="{height}" fill="#ffffff"/>',
             '<g font-family="Microsoft YaHei, Noto Sans CJK SC, sans-serif" fill="#1d3045">',
             f'<text x="32" y="40" font-size="25" font-weight="bold">{escape(title)}</text>',
             f'<text x="32" y="70" font-size="15" fill="#52677d">{escape(subtitle)}</text>']
    for i, (label, a, b) in enumerate(rows):
        y = 100 + i * 105
        parts.append(f'<text x="32" y="{y+17}" font-size="16">{escape(label)}</text>')
        for j, (value, color) in enumerate(((a, BLUE), (b, GREEN))):
            yy = y + j * 29
            width = 520 * value / maximum
            parts.append(f'<rect x="250" y="{yy}" width="{width:.2f}" height="20" rx="3" fill="{color}"/>')
            parts.append(f'<text x="{260+width:.2f}" y="{yy+15}" font-size="15">{value:g}{escape(unit)}</text>')
    parts.append(f'<rect x="32" y="{height-28}" width="14" height="14" fill="{BLUE}"/><text x="53" y="{height-16}" font-size="14">基线</text>')
    parts.append(f'<rect x="135" y="{height-28}" width="14" height="14" fill="{GREEN}"/><text x="156" y="{height-16}" font-size="14">增强方案</text></g></svg>')
    (OUT / filename).write_text(''.join(parts), encoding='utf-8')


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    human = json.loads((DATA / 'human-review-summary.json').read_text(encoding='utf-8'))
    n = human['eligible_queries']
    a, b = human['baseline'], human['combined']
    chart('01-human-relevance.svg', '独立查询人工复核', 'Corel 1,000 张 · 45 条相关性查询 · 完全符合',
          [('Top-5 查询命中率', round(100*a['hit_queries']/n, 1), round(100*b['hit_queries']/n, 1)),
           ('Precision@5', round(100*a['fully_relevant']/(5*n), 1), round(100*b['fully_relevant']/(5*n), 1))], 100, '%')
    mixed = json.loads((DATA / 'mixed-summary.json').read_text(encoding='utf-8'))
    chart('02-mixed-recall.svg', '混合资料检索', '1,000 条合成资料 · 50 条有相关资料的查询 · 原始字段 / 加 OCR 和标签',
          [('Recall@5', round(100*mixed['text']['recall_at_5'], 1), round(100*mixed['ocr_labels']['recall_at_5'], 1))], 100, '%')
    page = json.loads((DATA / 'page-latency-summary.json').read_text(encoding='utf-8'))
    chart('03-page-latency.svg', '实际搜索页面延迟', 'API 35 模拟器 · 100 条混合资料 · 后续各 19 次 · 普通 / 开启 CLIP',
          [('p95', page['text']['warm_p95_ms'], page['visual']['warm_p95_ms']),
           ('中位数', page['text']['warm_median_ms'], page['visual']['warm_median_ms'])], 2600, ' ms')


if __name__ == '__main__':
    main()
