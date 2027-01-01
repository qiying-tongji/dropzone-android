# 02 · 检索鲁棒性（阶段 20）

按 [真机配置](../README.md) 准备设备。沿用 [运行脚本](../../../scripts/poc/lifestyle/run.py) 和 [Android 测试入口](../../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt)。[V2364A 首轮实测结果](results/README.md)。

直接复用 [实验 01](../01_检索有效性/README.md) 的两份真机记录，不重复推理。按 [配对清单](../../../PoC%20Evaluation/lifestyle/contrast/pairs.json) 检查 15 组基础、正向和排除条件。

~~~powershell
python scripts/poc/lifestyle/score.py $field
python scripts/poc/lifestyle/score.py $hybrid
Get-Content -Raw "$hybrid/contrast.json" | ConvertFrom-Json | Select-Object -ExpandProperty groups | Format-Table
~~~

1. [配对评分](../../../scripts/poc/lifestyle/score.py) 校验正反集合互斥且并集等于主体集合。先看 Q07 能否找到狗，再看 Q22 与 Q31 能否分别命中有人的狗和无人的狗。421455 采用可辨认反射算有人规则。
2. 条件违反率为正反查询前五中落入对方集合的条数除以实际返回条数。两问都空时该值缺失。严格成功要求两问均有返回且前五全对。若两次都返回同一批混合图片，即使各有命中也失败。
3. 汇总严格成功组数 / 15，并检查 base_hit 为假的组。逐题核对“完全无关”“方向相反”“主体漏召回”“无返回”“运行失败”。该专项复用调试题，不与 test 命中率相加。N03、N05 有相关资料但缺少所问数值或细节，交由实验 05 判断。
4. 配合 [实验 03](../03_组件消融/README.md) 的 no_rerank 结果归因。重点检查“没有”是否进入 [条件解析](../../../app/src/main/java/com/bitocean/dropzone/ai/QueryConditions.kt)，不能把低命中率一概归因于向量。
