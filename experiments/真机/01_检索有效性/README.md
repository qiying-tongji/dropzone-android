# 01 · 检索有效性（阶段 19）

按 [真机配置](../README.md) 准备设备。沿用 [运行脚本](../../../scripts/poc/lifestyle/run.py) 和 [Android 测试入口](../../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt)。[V2364A 首轮实测结果](results/README.md)。

同一批 JPEG 分别通过基础检索和图文混合检索。两组均使用 ML Kit OCR 与标签，hybrid 额外启用 EmbeddingGemma 2 和条件重排。两组均关闭 VLM 描述。先跑 contrast，之后在私有环境可用时另跑 private。

~~~powershell
python $runner --serial $sn --physical --mode field
$field = Read-Host '粘贴 field 输出的完整运行目录'
python $runner --serial $sn --physical --mode hybrid
$hybrid = Read-Host '粘贴 hybrid 输出的完整运行目录'
python scripts/poc/lifestyle/compare.py $field $hybrid
python scripts/poc/lifestyle/report.py $field $hybrid
~~~

1. 核对两次首行 indexed 和混合组 images、text 均为图库总量，descriptions 为 0。异常题保留在分母。
2. [逐题比较](../../../scripts/poc/lifestyle/compare.py) 在 hybrid 目录写 paired.csv，新增和丢失命中分别为 +1、-1。只使用已标注、有相关项的 test 独立题。记录前五任一命中的题目比例、找回相关图的平均比例、首个相关名次倒数均值。全未命中记零。
3. [汇总脚本](../../../scripts/poc/lifestyle/report.py) 输出至第一个运行目录的 comparison.json，按各组有效题数加权。另列空结果题。单独检查截图和组合查询。记录失败题与两例改善、两例退化，若无退化如实写零。
