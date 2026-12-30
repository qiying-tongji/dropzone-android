# 05 · Agent 可靠性（阶段 23）

按 [真机配置](../README.md) 准备设备。沿用 [运行脚本](../../../scripts/poc/lifestyle/run.py) 和 [Android 测试入口](../../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt)。[结果占位](results/README.md) 当前待测。

使用两款本地模型，关闭云端。所有独立任务新建会话，追问继承父题。先测四图子集，通过后再运行完整题库。

~~~powershell
python $runner --serial $sn --physical --mode agent --smoke
python $runner --serial $sn --physical --mode agent
$agent = Read-Host 'agent 运行目录'
python scripts/poc/lifestyle/report.py $agent
~~~

1. 用 [生成的复核表](../../../scripts/poc/lifestyle/report.py) review.csv 对照 output.jsonl、标准答案与原图。每题记录正确 correct、错误 wrong、合理追问或拒答 ask、执行失败 fail。无答案题合理拒答填 ask。空白为待评，不进入已评题分母。执行异常已预填 fail。
2. facts / supported 填可验证事实数与证据支持的事实数。citations / valid_citations 填实际引用数与可打开且能支撑对应陈述的引用数。hit5 无可见检索候选时留空。不要把模型最终引用当作原始检索排名。
3. 检查海报追问是否引用上一张正确海报并准确给出日期、时间和地点。N03 只有周日关门时刻为空，S036 写了周末休息，正确指出不营业应记 correct。N05 缺少停车信息，应说明证据不足。截图里的购物车不能证明已付款。字面匹配和 WaitingUser 仅提供核对线索。
4. 运行 [人工评分](../../../scripts/poc/edge/score.py)，报告可回答题正确率、错误拒答率、无答案题正确拒答率、事实支持率和引用正确率。无分母记缺失，注明待评数。人工表包含所有非 pending 题，含调试题，如需正式留出结果按 queries.json 的 test 单独筛表。

~~~powershell
python scripts/poc/edge/score.py "$agent/review.csv"
~~~
