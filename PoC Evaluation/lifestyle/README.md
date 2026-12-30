# DropZone 生活化检索评测

阶段 19–23 按 [真机协议](../../experiments/真机/README.md) 运行，使用 contrast 和本机可选的 private。下方模拟器说明仅用于历史 v1。扩展版的 version.json 固定输入文件指纹和人工确认范围。公开版确认 18 道优先题，私有版确认 40 道截图题。其余保留初标。经确认的默认选项没有改动。

同一轮实验开始后请保持标注版本不变。新运行会记录标注指纹。变更后旧运行禁止与新版混算，复核旧结果需使用原标注。N03 和 N05 不纳入空检索统计，按 [Agent 复核规则](../../experiments/真机/05_Agent可靠性/README.md) 检查。

让同一组图片、问题在不同检索模式下可重复比较。约定从仓库根目录执行。无需训练，应用仅收到图片和问题，答案留在电脑上评分。

## 图库与题目

- manifest.csv 固定 300 张图片的编号、来源与 SHA-256。前 240 张取自 [COCO 2017 验证集](https://cocodataset.org/#download)，按 48 个主类别各选 5 张，优先选择目标面积至少占图像 3.5% 的样本。种子 20261230。每张图可有多个标签。原图按需下载，licenses.json 与清单记录许可和来源，使用或转发前逐图核对。
- synthetic/ 收录 60 张虚构中文图片，覆盖聊天、攻略、名片、通知、活动和二维码等 12 个模板。二维码使用 example.invalid。模板内布局相似，不能代表真实截图的难度。
- queries.json 共 60 个独立问题和 5 条追问。dev 用于调试，test 用于报告，同一对问答在同一组。两组共享图库，仅按问题拆分。
- ground_truth.json 中 coco 是类别标注，fixture 来自合成内容，pending 暂不计分，human 为人工确认。COCO 未标出某目标不能证明它不存在。检索结果不能反过来当标准答案。

## 复现

准备 Python 3.10+、项目 Android 构建环境和 adb。先运行以下命令。

~~~powershell
python -m pip install -r scripts/poc/lifestyle/requirements.txt
python scripts/poc/lifestyle/prepare.py
python scripts/poc/lifestyle/test_lifestyle.py
python scripts/poc/lifestyle/review.py
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
~~~

准备独立的测试模拟器，以下序列号仅作示例。先核对设备，再安装同签名调试包。签名不同请换空白模拟器，切勿卸载有数据的应用。

~~~powershell
adb -s emulator-5572 emu avd name
adb -s emulator-5572 install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5572 install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
python scripts/poc/lifestyle/run.py --serial emulator-5572 --mode field
python scripts/poc/lifestyle/run.py --serial emulator-5572 --mode hybrid
~~~

每次会打印一个独立目录。把下方的 RUN_ID 换成实际目录名，分别评分。可先在 run.py 后加 --smoke 验证四图流程，冒烟子集禁止计分。

~~~powershell
python scripts/poc/lifestyle/score.py dev/lifestyle/RUN_ID
~~~

- field 使用 ML Kit 中文 OCR、图像标签和基础字段检索。hybrid 在同样输入上加入真实 EmbeddingGemma 图文索引，需提前启用本地 AI 并准备好模型。两者均不生成 VLM 描述。
- 可选 --mode agent 还需设备支持对话和视觉推理、两个模型均就绪。该模式增加图片描述和 MemoryAgent，按父题传递追问上下文，单独评估，不能直接归因到单一模块。
- LifestylePocTest 使用隔离库和固定日期，直接解码 JPEG，跳过相册导入、后台调度和 UI。常规测试无运行令牌时跳过。真实手机性能、权限变化、跨日期推理需要另测。
- output.jsonl 保留建库、查询时间与逐题结果。details.csv 便于核查前五名，summary.json 按题型和分组汇总。Hit@5 为前五至少命中一个相关项的题目比例，P@5 固定除以 5，Recall@5 除以该题相关项总数，MRR@5 取首个正确名次的倒数，未命中计零。失败计入分母。人工确认的无答案题单列 empty_ok，Agent 追问仅算保守处理。Agent 的 literal_all 仅检查日期、地点等字面片段，还需人工核实时间、来源与是否编造。

## 人工复核

浏览器打开 dev/lifestyle/review.html。先核对 Q31–Q40，逐题点击图片切换选择，点击编号看原图，点“确认本题”后再切换。确认空集前检查全部图片。关闭前点“导出已确认题”。将导出文件复制到 dev/lifestyle/reviewed.json。以下命令会更新标准答案，请先核对文件版本，操作后检查差异，再对各模式重新评分。

~~~powershell
python scripts/poc/lifestyle/review.py dev/lifestyle/reviewed.json
git diff -- "PoC Evaluation/lifestyle/ground_truth.json"
~~~

日常复现只运行上面的命令。维护者重新抽样才需要将 COCO instances_val2017.json 放到 dev/lifestyle/instances.json 并运行 prepare.py --sample、fixtures.py 和 questions.py。重新绘图需要微软雅黑或设置 DZ_FONT。重建会改变清单，需独立版本并重新标注，questions.py 会保护已有答案。

## 成对比较

运行 `python scripts/poc/lifestyle/compare.py dev/lifestyle/FIELD_ID dev/lifestyle/HYBRID_ID`，按当前答案重算两次结果。在混合检索目录生成 paired.csv，change 为 1 表示新增命中，-1 表示丢失命中。只比较测试组中已标注且存在相关图片的独立问题。无答案题另看 summary.json。

## 扩展评测版本

在同一个 PowerShell 会话设置环境变量，然后按上文运行下载、核对、打包和评分脚本。无需改动原来的 300 张基准。

~~~powershell
$env:DZ_LIFESTYLE = 'contrast'
python scripts/poc/lifestyle/prepare.py
python scripts/poc/lifestyle/test_lifestyle.py
python scripts/poc/lifestyle/review.py
~~~

| 版本 | 图片 | 题数（含追问） | 用途 |
|---|---:|---:|---|
| v1（默认） | 300 | 65 | 保留历史结果 |
| contrast | 320 | 92 | 公开清单、15 组条件对照、6 道事实问答、5 道新增待核实无答案题 |
| private | 本地扩展 | 依本机清单 | 仅在拥有已授权本地素材和 private/ 标注时使用 |

执行 `$env:DZ_LIFESTYLE = 'v1'` 切回。核对页按版本保存到 dev/lifestyle/review-contrast.html 或 review-private.html。合并人工答案和重新评分时必须选择同一版本，各版本独立维护。两版沿用父目录的 synthetic/ 和 licenses.json。不要跨版本对比总分或将历史分数用作扩展版结论。

补充图片取自 COCO 2017 的 val（17 张）与 train（3 张独立滑板）。后者按原始 caption 检索后看图标注，未用于训练。每张均保留原始链接和许可编号。配对按场景缺口挑选，有针对性抽样偏差。visual 表示基于原标签和视觉核对的初标，尚未经人工最终确认。小目标、反射及远景仍可能存在歧义。以可辨认的人体局部为有人，玩偶不计真人，玩具滑板不计实体滑板。对比组的“没有”仅排除指定对象。

pairs.json 记录基础、同框和排除三题。三题共享候选全集。基础真值为正反两题的不相交并集，编辑答案时须同步。score.py 额外输出 contrast.json。每组的 violation_rate 为正反两题前五中落入反向集合的条数除以实际返回条数，两边都空时无值。无关图片单看该指标会漏判，因此另报 strict_success，要求两问都返回结果且前五各自全部正确。paired_success 是严格成功组占比。此项为跨题诊断，复用部分 dev 问题，不视作独立留出测试。人工确认前的 pending 题不评分。
