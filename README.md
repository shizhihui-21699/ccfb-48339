# 酒庄混酿方案服务（Winery Blend Service）

酿酒师每年调配前在几十个酒罐之间反复试算的 Kotlin 实现：输入各罐的品种、年份、产区、
酒精度、总酸、残糖和存量，服务用**混合整数线性规划（MILP）**给出几款成品酒各取哪些罐、
各取多少升，并自动处理酒标标注门槛与老年份底酒限量。

## 解决什么问题

| 业务规则 | 建模方式 |
| --- | --- |
| 标单一品种，该品种占比必须 ≥ 85% | 0/1 变量 + big-M 软约束，门槛可配置 |
| 两个品种并标，合计占比 ≥ 85%，酒标按占比从大到小写 | 品种对 0/1 变量，求解后按实际占比排序输出 |
| 年份/产区标注有各自占比门槛 | 同上，默认均 85%，可在 `LabelThresholds` 调整 |
| 酒精度、总酸、残糖必须落在该款风格区间 | 体积加权平均的**硬约束** |
| 留给明年的老年份底酒罐不能动太多 | 全局动用总量上限 + 单款酒内占比上限 |
| 哪款酒放弃标注换取口感 | 标注为软约束、风格为硬约束；求解器在目标函数里自动取舍并在报告中解释 |
| 多款酒争抢同一批罐 | 所有酒款放进**同一个 MILP** 联立，罐容量约束天然防超用 |

## 建模摘要

连续变量 `x[w][t]`：第 `w` 款酒从第 `t` 个罐取用的升数。

- 罐容量：`Σ_w x[w][t] ≤ 罐 t 存量`
- 目标产量：`Σ_t x[w][t] = 酒款 w 目标产量`
- 风格区间（以酒精度为例）：`abvLo·V_w ≤ Σ_t x[w][t]·abv_t ≤ abvHi·V_w`，总酸/残糖同理
- 标注门槛（以单品种 v 为例）：`Σ_{t:品种=v} x[w][t] − 0.85·V_w·b ≥ 0`，`b ∈ {0,1}`；
  `b=1` 强制达标，`b=0` 约束松弛
- 单品种与双品种标注互斥：同一款酒两类 0/1 变量之和 `≤ 1`
- 目标（最小化）：标注奖励取负权重。层次为主品种单标 > 主品种参与的双标 >
  其他单标 > 其他双标 > 偏好年份 > 其他年份 > 产区，保证"美乐干红"不会被贴成赤霞珠标

求解器：[ojAlgo](https://www.ojalgo.org/) 纯 JVM LP/MILP，无需本地原生依赖。

## 运行

需要 JDK 21（本机 Homebrew 的 `openjdk@21` 即可）：

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21

# 用内置示例酒庄（33 罐、约 112.5 kL、5 款成品酒）跑一遍
gradle run

# 结构化方案写 JSON
gradle run --args="--json build/sample-plan.json"

# 用自己的请求文件
gradle run --args="--req src/main/resources/sample-request.json --json build/plan.json"

# 测试
gradle test
```

## 输入输出

输入 `BlendRequest`（见 `src/main/resources/sample-request.json`）：

- `tanks`：罐号、品种、年份、产区、abv、ta、rs、存量、是否 reserve 底酒罐
- `styles`：酒款名、目标产量、三个风格区间、品种/产区准入名单、`primaryVariety` 主品种、偏好年份
- `thresholds`：四类标注门槛
- `reservePolicy`：底酒全局升数上限与单款比例上限

输出 `BlendPlan`：每款酒的取罐明细、体积加权指标、采用/放弃的标注及实际占比、
调配决策说明，以及全庄罐位去向。无可行解（如风格区间脱离物料现实）时抛出明确异常。

## 代码结构

```
src/main/kotlin/com/winery/blend/
├── domain/      领域模型与请求/结果数据类（kotlinx.serialization）
├── data/        示例中型酒庄数据
├── solver/      BlendSolver：MILP 建模与结果解读
├── report/      终端文本报告
└── Main.kt      CLI 入口
src/test/kotlin/ 11 个测试：门槛、互斥、排序、区间、罐容、底酒限量、准入名单、JSON 往返
```
