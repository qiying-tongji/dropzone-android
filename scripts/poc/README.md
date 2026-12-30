# 评测脚本索引

按 [实验总览](../../experiments/README.md) 选择环境和实验编号。从仓库根目录运行。

| 路径 | 用途 |
|---|---|
| 本层的 corel、clip、mixed、page_latency 相关脚本 | 历史模拟器采样、转换、汇总和图表 |
| edge/experiments.gradle、RouteBench.java、EdgeBench.java | 主机合成实验 |
| edge/report_edge.py、counterexamples.py | 历史证据复算和排名核对 |
| edge/perf.py、score.py | 真机资源采样、人工回答评分 |
| lifestyle/prepare.py、review.py | 校验与下载、人工标注 |
| lifestyle/run.py、score.py、compare.py、report.py | 隔离运行、分组评分、逐题对照、真机汇总 |
| lifestyle/fixtures.py、questions.py | 维护初始数据，仅用于重建 v1 |
| check_experiments.py | 公共离线回归 |

环境依赖见 [requirements.txt](lifestyle/requirements.txt)。私有数据只在本机使用。旧统计脚本可能重新生成历史汇总，复查时优先用离线回归入口。
