# 01 · 字段基线与历史视觉增益

环境为 Android API 35、x86_64、Debug。历史记录缺少分配内存、核数及宿主机完整配置。复算无需启动模拟器。重新采集时参考 [历史协议](../../../PoC%20Evaluation/POC_EVALUATION.md)，另存输出，保留原始证据。

[Corel 清单](../../../PoC%20Evaluation/data/manifest.csv) 使用种子 20261219，100 类各 10 张。按 [Android 入口](../../../app/src/debug/java/com/bitocean/dropzone/CorelPocActivity.kt) 依次考察标签自查询、50 条按类别设计的问题、50 条独立提问。旧视觉方案为 Chinese-CLIP RN50。

1. 检查 [标签基线](../../../PoC%20Evaluation/data/summary.json)，93 个可评类别中 40 个前五命中。不同题库不能直接对照。
2. 对照 [同轮类别结果](../../../PoC%20Evaluation/data/clip-summary.json)，50 条类别问题的前五命中从 18 提到 49。
3. 执行 `python scripts/poc/edge/report_edge.py`，以 [逐图人工复核](../../../PoC%20Evaluation/data/human-review.csv) 对齐 [原始排名](../../../PoC%20Evaluation/data/independent-results.jsonl)。按完全相关计，排除两道确认无答案和五道真值未知题，得 7/43 与 42/43。见 [重算明细](results/10-history.csv)。未核实全库不能计算召回率。
