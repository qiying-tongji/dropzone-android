# 02 · OCR 与标签能否补回跨来源资料

环境为 Android API 35、x86_64、Debug。历史记录缺少分配内存、核数及宿主机完整配置。复算无需启动模拟器。重新采集时参考 [历史协议](../../../PoC%20Evaluation/POC_EVALUATION.md)，另存输出，保留原始证据。

1. [固定输入](../../../scripts/poc/mixed-fixture.json) 含 1,000 条合成资料，50 条正例问题、5 条负例问题。识别字段预置，固定题面比较文本与文本加 OCR、标签。
2. 检查 [调试入口](../../../app/src/debug/java/com/bitocean/dropzone/MixedSearchPocActivity.kt) 与 [逐题原始结果](../../../PoC%20Evaluation/data/mixed-results.jsonl)。在干净工作区执行 [汇总脚本](../../../scripts/poc/summarize_mixed.py) 即 `python scripts/poc/summarize_mixed.py`，会重写对应汇总。
3. [结果](../../../PoC%20Evaluation/data/mixed-summary.json) 显示两组 Hit@5 均为 100%，Recall@5 从 80% 提高到 100%，新增 50 个相关项。适用于字段覆盖，无法推导真实 OCR 识别率。
