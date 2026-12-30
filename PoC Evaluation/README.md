# PoC Evaluation

按环境与实验编号查阅 [实验总览](../experiments/README.md)。本目录保留历史材料和固定输入，供现有统计脚本直接引用。

- [POC_EVALUATION.md](POC_EVALUATION.md) 为实验主报告，包含设计、结果与验收对照。
- `data/` 保存固定样本清单、原始排名与耗时、人工复核评分及汇总 JSON。
- `data/counterexample-baseline8.jsonl`、`counterexample-optimized8-run1.jsonl` 和 `counterexample-optimized8-run2.jsonl` 保存当前 EmbeddingGemma 8 条反例对照的模拟器原始查询和阶段计时；结论见主报告 §8。
- `charts/` 保存可用于 PPT 的 SVG 图表。
- 本目录的 CSV 保存逐查询汇总，HTML 用于本地图片对照和人工复核。
- `local-archive/` 是本机完整证据包，含图片和历史资料，已由 Git 忽略。

HTML 图片通过相对路径引用 `../test-images/corel-download/` 下的本地数据。没有该数据时，图片无法显示。共享图片前需确认授权。

实验脚本位于 [scripts/poc](../scripts/poc/README.md)，Android 环境说明见 [运行手册](../ANDROID_POC_RUNBOOK.md)。模型、图片与输入 ZIP 保留在本地。复跑说明见主报告。
