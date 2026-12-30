# 03 · 组件消融（阶段 21A、21B）

按 [真机配置](../README.md) 准备设备。沿用 [运行脚本](../../../scripts/poc/lifestyle/run.py) 和 [Android 测试入口](../../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt)。[结果占位](results/README.md) 当前待测。

以同设备、同图库的 [实验 01](../01_检索有效性/README.md) hybrid 作为参照。[AiSearchGateway](../../../app/src/main/java/com/bitocean/dropzone/ai/AiSearchGateway.kt) 仅在评测时显式选通道，应用默认图文和条件重排均开启。

## 21A · 保留字段，逐次关闭一个组件

~~~powershell
python $runner --serial $sn --physical --mode image
$image = Read-Host 'image 运行目录'
python $runner --serial $sn --physical --mode text
$text = Read-Host 'text 运行目录'
python $runner --serial $sn --physical --mode no_rerank
$off = Read-Host 'no_rerank 运行目录'
python scripts/poc/lifestyle/report.py $hybrid $image $text $off
~~~

| 差值 | 解释 |
|---|---|
| hybrid − image | 文本向量带来的增量 |
| hybrid − text | 图像向量带来的增量 |
| hybrid − no_rerank | 子条件编码和候选重排的共同影响 |

两路向量仍全部建库，仅检索时过滤被关闭的模态，避免影响原图指纹检查。不能用这里的建库耗时推算单模态节省。比较 test 的 Hit@5、MRR@5、配对成功率及条件违反率。保留负增益。

## 21B · 增加本机图片描述

~~~powershell
python $runner --serial $sn --physical --mode vlm --smoke
python $runner --serial $sn --physical --mode vlm
$vlm = Read-Host 'vlm 运行目录'
python scripts/poc/lifestyle/report.py $field $hybrid $image $text $off $vlm
~~~

需要两款模型。冒烟失败先核对视觉能力，禁止回退后记为成功。全量 descriptions 应等于图片数。vlm 与 hybrid 的差异包括描述文本匹配和描述参与文本向量编码，二者共同计入描述增益。只跑检索，不让 Agent 改写问题。记录描述任务总耗时和索引额外成本。多次执行 [汇总](../../../scripts/poc/lifestyle/report.py) 时先保存上一份 comparison.json。
