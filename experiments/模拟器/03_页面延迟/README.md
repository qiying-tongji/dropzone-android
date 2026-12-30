# 03 · 页面提交到返回结果的时间

环境为 Android API 35、x86_64、Debug。历史记录缺少分配内存、核数及宿主机完整配置。复算无需启动模拟器。重新采集时参考 [历史协议](../../../PoC%20Evaluation/POC_EVALUATION.md)，另存输出，保留原始证据。

1. [独立页面](../../../app/src/debug/java/com/bitocean/dropzone/SearchLatencyActivity.kt) 使用 60 条文字、20 条链接与 20 张照片，固定文字和预建画面向量。会议、旅行、桥梁、海边、照片各重复四次，两种模式各 20 次。
2. 从 [原始记录](../../../PoC%20Evaluation/data/page-latency.json) 分离每种模式的首次和后续 19 次。用 [统计脚本](../../../scripts/poc/summarize_page_latency.py) 执行 `python scripts/poc/summarize_page_latency.py`，会更新历史汇总。
3. [后续中位数](../../../PoC%20Evaluation/data/page-latency-summary.json) 分别为 1028.16 与 1782.63 ms，P95 为 1395.34 与 2165.90 ms。19 次最近秩 P95 等于最大值。普通模式先跑，首次样本不足以评估冷启动。
