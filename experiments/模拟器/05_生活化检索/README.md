# 05 · 生活化 v1 历史对照

DropZone2 临时只读实例，API 37、x86_64、Google Play、约 3.8 GiB 可见内存。核数和完整宿主状态未留档。使用 [隔离测试入口](../../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt) 的历史版本。240 张 COCO 加 60 张合成中文图，ML Kit 识别后分别执行 [字段](results/field/output.jsonl) 和 [图文混合](results/hybrid/output.jsonl)。未启用 VLM、Agent。原始日志来自 c85b4a5d30c6、344802e3805a。

1. 执行 `python scripts/poc/check_experiments.py`。脚本复制归档到临时目录，按 v1 清单、题面和初始答案重算。
2. 每组 60 个独立问题，均无执行异常。去掉 12 个调试问题、8 个待确认测试问题，40 个 test 正例题计分。5 条追问未运行。
3. [逐题对照](results/hybrid/paired.csv) 显示前五命中 20/40 → 26/40。单目标 8→11，双目标 0→2，中文关键词 12→12，活动海报 0→1。建库含 OCR 分别为 100.375 和 265.318 秒。旧标签有误差，这一结果仅作历史参照。320 与 355 张扩展版在真机独立评估。
