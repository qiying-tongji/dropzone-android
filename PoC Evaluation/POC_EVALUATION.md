# Assignment 3 · PoC Evaluation

## 1. 实验设计总览

| 实验 | 数据与查询 | 比较与目的 |
| --- | --- | --- |
| 1. 标签生成查询 | Corel-10k 分层抽样 1,000 张，每类选一张示例图 | OCR＋基础标签基线，观察预测标签能否找回同类图片 |
| 2. 固定中文查询 | 同一批图片，25 类各两种表述，共 50 条 | OCR＋基础标签与叠加 Chinese-CLIP 配对比较 |
| 3. 独立查询人工复核 | 同一批图片，50 条人工指定内容的查询 | 两方案配对，逐张判断返回图片是否符合描述 |
| 4. 跨来源字段检索 | 1,000 条合成混合资料，50 条有答案及 5 条无答案查询 | 检查 OCR 和标签对跨来源找回的贡献 |
| 5. 实际搜索页面 | 100 条混合资料，5 条查询各重复 4 次 | 观察普通检索与画面匹配的端到端延迟 |
| 6. 当前 EmbeddingGemma 反例对照 | 1,000 张 Corel 固定样本，8 条反例各跑基线及优化版，首次+2 次重复 | 检查子条件重排对否定、属性和组合查询的影响，并记录各阶段查询耗时 |

实验 1 的现有记录没有同一组自动生成查询的 CLIP 对照，不能用实验 2 的结果充当该对照。实验 2 的查询由助手根据类别预览编写，实验 3 的查询由助手编写、用户复核返回图片。两者的相关性定义不同。

## 2. Corel-10k 样本与共同设置

[Corel-10k 仓库](https://github.com/gabrieldgf4/corel-10k-dataset) 的下载包包含 10,000 张 JPG，按 100 个数字类别目录组织，每类 100 张。固定随机种子 20261219，每类抽 10 张，共 1,000 张。清单记录图片路径和 SHA-256，见 [manifest.csv](data/manifest.csv)。样本清单 SHA-256 为 510a10f18655f6a877bbab4159e178e2e2057dd96687304c7630dbbe5d2b1bad。原压缩包 SHA-256 为 5a950c9667603ccfae0dbc48971c2067eefcb04b31c48fdd5ba5152814f9e22d。

在 Android API 35、x86_64 模拟器的 debug 应用中运行。图片经 ML Kit 中文 OCR 和基础标签处理，搜索调用应用的 Search.find。Chinese-CLIP 使用 RN50 图像与文本编码器。图片向量提前建立，查询时将达到 0.35 阈值的画面结果按相似度追加在文字命中之后，最多补充 10 条，最终取前 5 条。模型文件来自 [OFA-Sys Chinese-CLIP RN50](https://huggingface.co/OFA-Sys/chinese-clip-rn50)，转换为 ONNX 后使用。

各查询先预热一次，再计时 10 次。基准的 CLIP 文本编码会话复用，查询计时不含会话启动。ID 使用固定种子打散，避免同分时类别编号影响排序。基准计时与页面端到端计时分别报告。

## 3. 实验一 · OCR＋基础标签生成查询

### 设计问题与假设

图片的预测标签能否作为搜索词找回同类图片？假设同类图片共享足够的标签词。

### 方法

每类选一张示例图，取其首个英文预测标签作为查询词，搜索时排除示例图。该类其余 9 张为相关图片。图片原始标题统一为 image，避免标题暴露类别。示例图没有标签时跳过该类，并单独报告。

### 结果

| 指标 | 实测 |
| --- | ---: |
| 样本图片 | 1,000 |
| 有查询类别 | 93/100 |
| 无标签而跳过 | 7 类 |
| Top-5 查询命中率 | 40/93，43.01% |
| 按全部类别计命中 | 40/100，40.0% |
| Precision@5 | 17.63% |
| Recall@5 | 9.80% |
| 查询 p95 | 170.57 ms |
| 解码、识别与内存构建 | 267.211 s |

查询命中指前 5 条至少有一张同类图片。Precision@5 以 5 个位置为分母，Recall@5 以每类剩余 9 张为分母，再对有效查询求平均。索引时间包含 ZIP 解码、OCR、标签和内存资料构建，不含数据库写入及页面绘制。

### 失败与影响

预测词可能过于宽泛、与类别不一致，或者无法区分类别；7 类没有可用示例标签。不同类别可能共享标签，同类图片也可能获得不同标签。查询生成和检索依赖同一个识别流程，这个实验适合观察标签驱动检索的局限，无法代表独立中文查询的准确率。后续用固定中文查询减少查询词依赖。

原始排名与计时见 [android-results.jsonl](data/android-results.jsonl)，汇总见 [summary.json](data/summary.json)，可视化见 [标签检索报告](COREL_LOCAL_REPORT.html)。

## 4. 实验二 · 固定中文查询的两方案对照

### 设计问题与假设

叠加画面匹配能否提高中文查询的同类图片找回率？假设画面向量可以补充 OCR 和基础标签未覆盖的描述。

### 方法

选取 25 类，每类写两种中文表述，共 50 条。两方案使用同一批图片和查询，按查询指定的数字类别判断相关，每类 10 张。查询词不取自模型预测。此处没有排除示例图。

### 配对结果

| 指标 | OCR＋基础标签 | 加 Chinese-CLIP | 变化 |
| --- | ---: | ---: | ---: |
| Top-5 查询命中率 | 18/50，36.0% | 49/50，98.0% | +62.0 个百分点 |
| Precision@5 | 26.8% | 80.8% | +54.0 个百分点 |
| Recall@5 | 13.4% | 40.4% | +27.0 个百分点 |
| 查询 p95 | 173.61 ms | 478.67 ms | +305.06 ms |

50 条查询的前 5 个位置中，加入画面匹配后新增 135 次同类命中和 23 次异类命中。同一图片在不同查询中出现时分别计数。Recall@5 的分母为每类 10 张。较早的单独基线运行记录为 p95 208.98 ms、识别与内存构建 395.601 s，配对比较使用上表同轮基线。

### 成本、失败与影响

联合索引耗时 584.582 s，其中逐图画面向量处理累计 291.154 s。模型文件合计约 308 MB，1,000 个 1,024 维 float32 向量的原始数据约 4.096 MB，未计数据库开销。索引计时不含数据库写入、界面绘制和图像模型会话初始化。文字命中优先，画面结果用于补充。

按类别计分会把类外但符合描述的图片算作异类，也可能把类内不满足具体描述的图片算作相关。两种表述共享类别，50 条查询不能视作 50 个独立场景。因此本轮的提升需要结合下一轮人工复核理解。

固定查询见 [corel_manual_queries.json](../scripts/poc/corel_manual_queries.json)，逐查询结果见 [对照 CSV](COREL_CLIP_COMPARISON.csv) 和 [图片对照页](COREL_CLIP_GALLERY.html)，原始记录见 [clip-results.jsonl](data/clip-results.jsonl)。

## 5. 实验三 · 独立查询与人工复核

### 设计问题与假设

当查询包含场景、属性和组合条件时，画面匹配能否提高人工判断的相关性？假设画面匹配可补充基础字段，但可能遗漏组合或否定条件。

### 方法

为减少类别作为相关性答案的偏差，编写 50 条对象、场景、属性、组合、易混淆和可能无结果的中文查询。用户逐张复核两方案返回的图片，评分 2 表示完全符合，1 表示部分符合，0 表示不符合。查询命中要求至少一张完全符合；Precision@5 以 5 个位置为分母，未返回的位置计未命中。部分符合单列。

### 结果

| 指标 | OCR＋基础标签 | 加 Chinese-CLIP |
| --- | ---: | ---: |
| Top-5 查询命中率（旧口径，45 条） | 7/45，15.6% | 42/45，93.3% |
| Top-5 查询命中率（剔除现确认无答案的 2 条，43 条） | 7/43，16.3% | 42/43，97.7% |
| Precision@5（旧口径） | 34/225，15.1% | 182/225，80.9% |
| Precision@5（剔除 2 条无答案题的 10 个位置） | 34/215，15.8% | 182/215，84.7% |
| 部分符合次数（校正后） | 0 | 12 |
| 不符合次数（校正后） | 1 | 21 |
| 查询 p95（计时口径不变） | 203.68 ms | 492.53 ms |

按原 45 条口径，35 条由未命中变为命中，0 条由命中变为未命中。后来用户检查完整 1,000 张图库，确认“水边的鸟”和“黑白照片中的人物”均无完全符合图片；这两条原先被计为有效题，现应作为无答案反例单列。上表的校正值将它们从正例命中率分母及 Precision@5 分母中剔除；五条旧“可能无结果”题仍未全库核实。未返回的位置仍按原报告规则计为未命中。

| 查询类型 | 数量 | 基线命中 | CLIP 命中 | 基线 P@5 | CLIP P@5 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 对象 | 10 | 7 | 10 | 68% | 96% |
| 场景 | 10 | 0 | 9 | 0% | 86% |
| 属性 | 10 | 0 | 9 | 0% | 66% |
| 组合 | 10 | 0 | 10 | 0% | 82% |
| 易混淆 | 5 | 0 | 4 | 0% | 68% |
| 可能无结果 | 5 | 不计 | 不计 | 不计 | 不计 |

### 失败与影响

“水边的鸟”和“黑白照片中的人物”原先分别返回 5 张部分符合和 5 张不符合图片。后续全图库核验确认没有完全符合项，因此它们说明旧方案会对无精确匹配的查询返回近似结果，而非已知正例漏召回。黄色的花朵有 2 张完全符合、3 张不符合。花朵上的蝴蝶有 3 张完全符合、2 张缺少花朵。狗而不是猫的查询也出现猫，说明否定条件可能失效。

画面匹配在本批查询中明显提高了人工复核命中表现，尤其是场景和组合描述。除两条已核验无答案题外，正例图片没有全库相关性标注，仍无法计算全库 Recall@5。五条旧“可能无结果”题也尚未核实全库真值，不能据此报告总体拒答/误报率。

查看 [人工复核页](COREL_INDEPENDENT_REVIEW.html)、[逐查询汇总](COREL_INDEPENDENT_SUMMARY.csv)、[人工评分](data/human-review.csv) 与 [原始排名计时](data/independent-results.jsonl)。

## 6. 实验四 · 跨来源字段检索

### 设计问题与假设

OCR 和标签能否补回原始字段无法找到的跨来源资料？假设识别字段可以补充照片内容。

### 方法

固定合成 1,000 条资料，文字、链接、日记、事件、照片各 200 条。50 条有答案查询各有 5 条标注相关资料，每种来源各 1 条；另设 5 条无答案查询。调用实际 Search.find，比较原始字段与原始字段加 OCR、标签。每条预热 1 次、计时 10 次。

| 指标 | 原始字段 | 加 OCR 与标签 |
| --- | ---: | ---: |
| Recall@5 | 80.0% | 100.0% |
| Top-5 查询命中率 | 100.0% | 100.0% |
| 无答案查询返回结果 | 0/5 | 0/5 |
| 查询 p95 | 219.65 ms | 174.44 ms |

加入 OCR 和标签增加 50 次相关命中，未丢失相关命中，未增加不相关命中。两组执行顺序固定，延迟差异可能受运行时预热影响。进程采样最高 PSS 为 67,251 KiB，采样无法保证捕捉瞬时峰值。合成数据有意让图片内容仅出现在识别字段中，结果用于验证检索链路。真实资料仍可能受识别错误和排序影响。

固定样本见 [mixed-fixture.json](../scripts/poc/mixed-fixture.json)，逐查询结果见 [MIXED_SEARCH_RESULTS.csv](MIXED_SEARCH_RESULTS.csv)，原始记录见 [mixed-results.jsonl](data/mixed-results.jsonl)。

## 7. 实验五 · 搜索页面端到端延迟

### 设计问题与假设

实际页面开启画面匹配后，提交到显示结果的时间增加多少？假设模型推理和加载会增加页面等待时间。

### 方法与结果

在 API 35 x86_64 模拟器使用独立 debug 应用，测试库含 60 条文字、20 条链接和 20 张真实照片。照片的标题、正文、标签和 OCR 使用固定测试内容，20 张照片预建画面向量。通过实际输入框提交会议、旅行、桥梁、海边、照片，每种模式各 20 次。

计时从提交搜索到结果数量和首个列表项完成绘制，无结果时以结果数量绘制为终点。包含数据库读取、模型推理、页面绘制和观察器开销，应用进程启动与首次建索引未计入。

| 指标 | 普通字段检索 | 开启画面匹配 |
| --- | ---: | ---: |
| 首次提交 | 4.61 s | 27.71 s |
| 后续中位数 | 1.03 s | 1.78 s |
| 后续 p95 | 1.40 s | 2.17 s |
| 后续样本数 | 19 | 19 |

后续 p95 增加约 0.77 s。每组只有 19 个后续样本，最近秩法 p95 等于该组最大值。首次提交各只有一次，且普通模式先运行，不能代表独立冷启动分布。调试页面每次查询创建文本模型会话，可能是首次画面查询较慢的原因之一，尚未完成分阶段分析。真机和千条资料的页面延迟待测。

原始记录见 [page-latency.json](data/page-latency.json)。

## 8. 实验六 · 当前 EmbeddingGemma 反例与候选重排

### 设计问题与设置

旧实验 2、3 使用 Chinese-CLIP；本实验检查当前主应用的 EmbeddingGemma 检索路径，不与前述模型结果合并。使用同一份 Corel-10k 1,000 张固定样本和 8 条查询：`狗而不是猫`、`瀑布而不是海浪`、`公交车而不是火车`、`水边的鸟`、`花朵上的蝴蝶`、`正在转弯的赛车`、`黑白照片中的人物`、`月球上的咖啡馆`。模拟器 API 35 x86_64；每条查询先跑一次，再重复两次。最终 APK 复跑优化版 8 条，结果与优化记录逐条一致。

新增 `QueryConditionParser` 拆解属性、场景、动作与排除项；`QueryReranker` 在初始候选池中按子条件 Top-K 命中调整排序（主体 +0.10、其他条件 +0.05、排除项 -0.20）。基础相似度准入仍为 0.60，另用 `rank` 排序并保留 0.08 分差。排除项是软惩罚；重排只作用于已有融合候选，不负责扩展召回。

### 质量观察

| 查询 | 基线观察 | 优化版观察 | 结论 |
|---|---|---|---|
| 狗而不是猫 | 4 张狗、1 张复古狗明信片 | 5 张真实狗图 | 本组排除项改善；仍需更广的正反例检验是否漏删正确图 |
| 瀑布而不是海浪 | 对应类别 | 对应类别，无海浪 | 本组维持正确区分 |
| 公交车而不是火车 | 对应类别 | 对应类别，无火车 | 本组维持正确区分 |
| 水边的鸟 | 3 张鸟、1 张水中熊、1 个鸭子摆件 | 5 张鸟图，但都不满足水边 | 用户核验全图库无完全符合项；此题观察误召回/拒答，不算漏召回 |
| 花朵上的蝴蝶 | — | 4 张花上蝴蝶、1 张叶上蝴蝶 | 大体满足组合条件，仍有 1 张部分符合 |
| 正在转弯的赛车 | — | 全为赛车；`#726` 升至第 1，弯道图 `#831` 进入 Top-5 | 排序改善；动作条件还有逐图核验空间 |
| 黑白照片中的人物 | 5 条候选 | 缩为 3 条，均不是黑白人物 | 用户核验全图库无完全符合项；观察误召回/拒答，不算漏召回 |
| 月球上的咖啡馆 | — | 仍返回 5 条候选 | 暂无拒答校准证据；全图库真值也待核验 |

此为 8 条定向用例，不是随机查询集；未计算总体准确率、召回率或误报率。两条由用户确认无答案的题只支持“当前会返回近似项”的观察。五条其他旧无答案候选尚未完整核验。优化版仍需在真机和更多查询上复测。

### 阶段耗时与限制

| 数据 | 基线 | 优化运行 1 | 优化运行 2 |
|---|---:|---:|---:|
| 模型加载观察 | 2.503 s | 2.159 s | 2.293 s |
| Warm 查询中位数（16 个样本） | 1.126 s | 1.067 s | 0.819 s |
| Warm 查询最大值（16 个样本） | 1.923 s | 1.182 s | 1.774 s |

优化版重复查询命中条件向量缓存时，`condition_encode_ms` 约 0–5 ms，`rerank_ms` 约 2–8 ms。首次子条件编码约 0.47–0.96 s；一条冷查询总计约 10.306 s。`score_ms` 在暖查询约 0.73–1.65 s，是当前计时里较大的阶段，但它仍包含向量读取/解码缓存、图像和文本打分及融合，不能直接归因为 cosine 计算。每组 warm 只有 16 个样本，本文列中位数和最大值。

原始数据：[基线](data/counterexample-baseline8.jsonl)、[优化运行 1](data/counterexample-optimized8-run1.jsonl)、[优化运行 2/最终 APK](data/counterexample-optimized8-run2.jsonl)。完整逐图对照和优化假设见[反例测试用例核验表](反例测试用例核验表.md)。

## 9. 端侧识别观察与技术取舍

Corel 样本中 928/1,000 张产生基础标签，72 张在 0.6 阈值下无标签。标签产出率不能直接作为识别准确率。早期 40 张照片中，OCR 有文字 21 张、无文字 19 张，标签有结果 38 张、无结果 2 张。该批未建立逐字 OCR 真值，OCR 准确率待测。

保留 release 版字段检索。结果应展示原始文字、用户备注、OCR 或视觉标签的命中依据。画面匹配在本次调试版实验中改善了相关性，同时增加模型安装体积、建索引时间和查询延迟。正式启用前应评估按需加载与会话复用，并验证低相关结果的处理。

## 10. PoC 验收对照

按 SRS 第 7 页和 Part II 第 10 页的指标口径对照实测。
| 目标 | 实测证据 | 判断 |
| --- | --- | --- |
| 至少 50 条标注查询，Top-5 查询命中率 ≥80% | 固定中文查询 50 条，基线 36.0%，叠加 CLIP 98.0%；按数字类别判断 | 固定查询的 CLIP 组达到该数值目标|
| 同上，人工相关性补充验证 | 50 条独立查询中 45 条纳入评分，基线 15.6%，叠加 CLIP 93.3% | 45 条有效查询的 CLIP 组超过 80% |
| 1,000 条资料暖启动 p95 ≤3 s | 1,000 条合成资料的内存查询 p95 为 219.65 / 174.44 ms。100 条资料页面后续 p95 为 1.40 / 2.17 s | 内存查询低于目标 |
| 至少 50 条命中依据抽查，忠实度 ≥95% | 待测 |



## 11. 指标解释与复跑

- Top-5 查询命中率是至少有一条相关结果的查询数除以有效查询数。
- Precision@5 是相关结果数除以查询数乘以 5。Recall@5 是每条查询找回的相关数除以该查询已知相关总数，再按查询平均。
- p95 按计时样本排序取最近秩的第 95 百分位。内存基准与页面计时范围不同，不可直接互换。
- Corel 类别授权范围仍需核实。图片及人工复核资料外发前确认授权。

设备、构建和安装步骤见 [Android 运行说明](../ANDROID_POC_RUNBOOK.md)。在项目根目录按以下步骤准备固定样本。图片目录需先按仓库来源下载并解压。

~~~powershell
python scripts/poc/sample_corel.py D:\DropZone\test-images\corel-download\extracted\corel-10k-dataset-main\dataset --seed 20261219 --output "PoC Evaluation/data/manifest.csv"
python scripts/poc/package_corel.py "PoC Evaluation/data/manifest.csv" --root D:\DropZone\test-images\corel-download\extracted\corel-10k-dataset-main\dataset --output test-images/corel-poc/corel-input.zip
~~~

将 ZIP 和固定查询复制到调试应用私有目录。以下设备号和工具路径对应本次模拟器。

~~~powershell
$adb = 'D:\Android\Sdk\platform-tools\adb.exe'
& $adb -s emulator-5554 push test-images/corel-poc/corel-input.zip /data/local/tmp/dropzone-corel-input.zip
& $adb -s emulator-5554 shell run-as com.bitocean.dropzone cp /data/local/tmp/dropzone-corel-input.zip files/corel-input.zip
& $adb -s emulator-5554 push scripts/poc/corel_manual_queries.json /data/local/tmp/corel-manual-queries.json
& $adb -s emulator-5554 shell run-as com.bitocean.dropzone cp /data/local/tmp/corel-manual-queries.json files/corel-manual-queries.json
& $adb -s emulator-5554 shell am start -S -n com.bitocean.dropzone/.CorelPocActivity
& $adb -s emulator-5554 logcat -s CorelPoC:I '*:S'
~~~

完成后以二进制方式导出应用私有目录中的结果，避免旧版 PowerShell 重定向改变编码。自动标签实验导出 files/corel-results.jsonl，固定中文查询用 --ez manualQueries true 并导出 files/corel-manual-results.jsonl。CLIP 对照需先安装模型，再用 --ez clipComparison true 并导出 files/corel-clip-results.jsonl。模型下载与转换使用 scripts/poc/download_chinese_clip.py 和 scripts/poc/export_chinese_clip.py，将四个模型文件放入应用私有目录 files/chinese-clip/。依赖包括 cn-clip、PyTorch、ONNX、ONNX Runtime、requests。

~~~powershell
python scripts/poc/summarize_corel.py "PoC Evaluation/data/android-results.jsonl" --output "PoC Evaluation/data/summary.json"
python scripts/poc/summarize_manual_corel.py
python scripts/poc/summarize_clip_comparison.py
python scripts/poc/render_clip_comparison.py
python scripts/poc/write_independent_report.py "PoC Evaluation/data/human-review.csv"
python scripts/poc/summarize_mixed.py
python scripts/poc/summarize_page_latency.py
~~~

人工复核汇总命令校验已有评分与排名。新一轮返回图片发生变化时，需要重新人工评分。混合资料与页面测试分别使用 -PmixedPoc 和 -PsearchLatency 构建；页面入口为 SearchLatencyActivity，先执行 seed，再重启测试应用执行 run，导出 files/search-latency.json，最后执行 cleanup。混合入口为 MixedSearchPocActivity，使用 mixed-fixture.json，导出 files/mixed-results.jsonl。

## 12. 证据与展示

原始结果、固定样本、运行脚本及说明统一见 [B 证据目录](README.md)。PPT 可使用 [人工复核效果](charts/01-human-relevance.svg)、[混合资料召回](charts/02-mixed-recall.svg) 和 [页面延迟](charts/03-page-latency.svg)。图表需保留样本数、模拟器环境和 debug 版范围说明。
