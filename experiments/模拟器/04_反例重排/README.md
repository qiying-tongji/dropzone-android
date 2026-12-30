# 04 · 已知错误能否通过重排修复

环境为 Android API 35、x86_64、Debug。历史记录缺少分配内存、核数及宿主机完整配置。复算无需启动模拟器。重新采集时参考 [历史协议](../../../PoC%20Evaluation/POC_EVALUATION.md)，另存输出，保留原始证据。

1. 沿用 Corel 1,000 张。按 [核验表](../../../PoC%20Evaluation/反例测试用例核验表.md) 选择 8 个否定、属性、场景和无答案反例，每题三轮。模型为 EmbeddingGemma。检查 [条件解析与重排](../../../app/src/main/java/com/bitocean/dropzone/ai/QueryConditions.kt)。
2. 执行 [回放脚本](../../../scripts/poc/edge/counterexamples.py) `python scripts/poc/edge/counterexamples.py`，按问题和轮次比对 [基线](../../../PoC%20Evaluation/data/counterexample-baseline8.jsonl)、[优化版](../../../PoC%20Evaluation/data/counterexample-optimized8-run1.jsonl) 和 [复跑](../../../PoC%20Evaluation/data/counterexample-optimized8-run2.jsonl)。
3. 优化版两轮记录的前五顺序一致 24/24。狗的结果减少了明信片干扰，“水边的鸟”仍有鸟但不满足水边。顺序一致只验证可重复性，真假条件另看 [真机配对实验](../../真机/02_检索鲁棒性/README.md)。
