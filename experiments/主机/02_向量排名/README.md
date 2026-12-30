# 02 · 向量规模与精确排名开销

Windows 主机，OpenJDK 17，最大 Java 堆 1 GiB。使用 [独立 Gradle 任务](../../../scripts/poc/edge/experiments.gradle) 加载项目和单测编译产物，原始文件写入 dev/experiments/edge。先运行基准再执行 [统计程序](../../../scripts/poc/edge/report_edge.py)。正式归档保持原始测量，复跑耗时会随主机状态变化。

[EdgeBench.java](../../../scripts/poc/edge/EdgeBench.java) 生成 768 维 Float32，种子为 20261219 加规模，控制达标率 1% 与 80%。每组预热 8 对，计时 40 对，交替顺序，检查前 50 编号、顺序和分数。

~~~powershell
.\gradlew.bat -I scripts/poc/edge/experiments.gradle :app:edgeExperiments
python scripts/poc/edge/report_edge.py
~~~

[原始计时](results/11-pairs.csv) 和 [汇总](results/11-summary.csv) 中 5 万向量、80% 达标时，历史全排序与堆选中位数分别为 78.323 和 67.704 ms。扫描仍为线性，未计 SQLite、模型、手机温控和页面耗时。
