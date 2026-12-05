package com.winery.blend.solver

import com.winery.blend.domain.BlendPlan
import com.winery.blend.domain.BlendRequest
import com.winery.blend.domain.LabelClaim
import com.winery.blend.domain.Range
import com.winery.blend.domain.Tank
import com.winery.blend.domain.TankAllocation
import com.winery.blend.domain.TankUsage
import com.winery.blend.domain.WinePlan
import com.winery.blend.domain.WineStyle
import org.ojalgo.optimisation.ExpressionsBasedModel
import org.ojalgo.optimisation.Variable
import kotlin.math.abs
import kotlin.time.measureTimedValue

/**
 * 混酿方案 MILP 求解器。
 *
 * 决策变量
 *  x[w][t]  第 w 款酒从第 t 个罐取用的升数（连续，非负，上限为罐存量）
 *  一系列 0/1 变量，分别对应每款酒"可选的"单品种、双品种、年份、产区标注
 *
 * 硬约束（口感与物料）
 *  - 每款酒产量等于目标产量；每个罐被各款酒取用之和不超过存量
 *  - 体积加权酒精度/总酸/残糖落在风格区间内
 *  - 老年份底酒罐：全局动用总量上限、单款酒内占比上限
 *  - 风格的品种/产区准入名单
 *
 * 软约束（酒标）
 *  - 标注 0/1 变量通过 big-M 与实际占比挂钩；达不到门槛则该标注无法置 1
 *  - 目标函数最大化标注收益，求解器自行决定放弃哪些标注来换取可行与口感
 */
class BlendSolver(
    private val request: BlendRequest,
    /** 数值容差，占比类约束使用 */
    private val eps: Double = 1e-6,
) {
    private val tanks: List<Tank> = request.tanks
    private val styles: List<WineStyle> = request.styles
    private val th = request.thresholds
    private val reserve = request.reservePolicy

    // 取用量变量：alloc[w][t]
    private lateinit var alloc: Array<Array<Variable>>

    // 每款酒的标注 0/1 变量登记，供求解后解读
    private class BinaryClaim(
        val type: String,
        val label: String,
        val variable: Variable,
        val required: Double,
        /** 计算该标注在成品中的实际占比 */
        val fractionOf: (Map<Tank, Double>) -> Double,
    )

    private lateinit var claimRegistry: Map<String, List<BinaryClaim>>

    fun solve(): BlendPlan {
        val timed = measureTimedValue { runModel() }
        return timed.value.copy(solverWallTimeMs = timed.duration.inWholeMilliseconds)
    }

    private fun runModel(): BlendPlan {
        val model = ExpressionsBasedModel()

        // ---------- 1. 取用量连续变量 ----------
        alloc = Array(styles.size) { w ->
            val style = styles[w]
            Array(tanks.size) { t ->
                val tank = tanks[t]
                val allowedByVariety = style.allowedVarieties == null || tank.variety in style.allowedVarieties
                val allowedByRegion = style.allowedRegions == null || tank.region in style.allowedRegions
                val v = model.newVariable("x_${style.id}_${tank.id}")
                    .lower(0.0)
                if (allowedByVariety && allowedByRegion) {
                    v.upper(tank.volume)
                } else {
                    // 准入名单之外的罐直接固定为 0
                    v.upper(0.0)
                }
                v
            }
        }

        // ---------- 2. 物料与风格硬约束 ----------
        tanks.forEachIndexed { t, tank ->
            val cap = model.newExpression("cap_${tank.id}").upper(tank.volume)
            styles.indices.forEach { w -> cap.set(alloc[w][t], 1.0) }
        }

        styles.forEachIndexed { w, style ->
            addVolumeEquality(model, w, style)
            addWeightedRange(model, w, style, "abv", { it.abv }, style.abvRange)
            addWeightedRange(model, w, style, "ta", { it.ta }, style.taRange)
            addWeightedRange(model, w, style, "rs", { it.rs }, style.rsRange)
            addReserveConstraints(model, w, style)
        }

        reserve.globalCapLitres?.let { globalCap ->
            val e = model.newExpression("reserve_global").upper(globalCap)
            styles.indices.forEach { w ->
                tanks.forEachIndexed { t, tank ->
                    if (tank.reserve) e.set(alloc[w][t], 1.0)
                }
            }
        }

        // ---------- 3. 酒标软约束（0/1 决策） ----------
        claimRegistry = buildClaims(model)
        addLabelConstraints(model)

        // ---------- 4. 求解 ----------
        val result = model.minimise()
        val state = result.state
        check(!state.isFailure) {
            "在当前风格区间与存量下模型无可行解（state=$state）：请放宽某款酒的酒精度/酸度区间或目标产量"
        }

        // 变量在结果数组中的位置按 model.getVariables() 顺序排列
        val indexByName = model.variables.mapIndexed { i, v -> v.name to i }.toMap()
        val valueByName = indexByName.mapValues { (_, i) -> result.doubleValue(i) }
        return interpret(valueByName)
    }

    private fun addVolumeEquality(model: ExpressionsBasedModel, w: Int, style: WineStyle) {
        val e = model.newExpression("vol_${style.id}").level(style.targetVolumeLitres)
        tanks.indices.forEach { t -> e.set(alloc[w][t], 1.0) }
    }

    /** 体积加权指标区间：lo*V <= Σ x_t * p_t <= hi*V */
    private fun addWeightedRange(
        model: ExpressionsBasedModel,
        w: Int,
        style: WineStyle,
        metric: String,
        prop: (Tank) -> Double,
        range: Range,
    ) {
        val v = style.targetVolumeLitres
        val lo = model.newExpression("${metric}_lo_${style.id}").lower(range.lo * v)
        val hi = model.newExpression("${metric}_hi_${style.id}").upper(range.hi * v)
        tanks.forEachIndexed { t, tank ->
            val c = prop(tank)
            lo.set(alloc[w][t], c)
            hi.set(alloc[w][t], c)
        }
    }

    private fun addReserveConstraints(model: ExpressionsBasedModel, w: Int, style: WineStyle) {
        val frac = reserve.perWineFraction ?: return
        // Σ reserve x <= frac * V
        val e = model.newExpression("reserve_${style.id}")
            .upper(frac * style.targetVolumeLitres)
        tanks.forEachIndexed { t, tank ->
            if (tank.reserve) e.set(alloc[w][t], 1.0)
        }
    }

    // ---------- 标注候选 ----------

    private fun buildClaims(model: ExpressionsBasedModel): Map<String, List<BinaryClaim>> {
        val registry = LinkedHashMap<String, MutableList<BinaryClaim>>()
        styles.forEach { style ->
            val list = mutableListOf<BinaryClaim>()
            val varieties = candidateVarieties(style)
            val regions = candidateRegions(style)
            val vintages = candidateVintages(style)
            val primary = style.primaryVariety

            // 单品种：主品种权重最高，其余品种显著低一档，避免"美乐干红"被贴赤霞珠标
            varieties.forEach { variety ->
                val weight = when {
                    variety == primary -> W_SINGLE
                    primary != null -> W_SINGLE_OTHER
                    else -> W_SINGLE
                }
                val bin = newBinary(model, "b_sv_${style.id}_$variety", weight)
                list += BinaryClaim("singleVariety", variety, bin, th.singleVariety) { used ->
                    fraction(used) { it.variety == variety }
                }
            }
            // 双品种（无序对，标签顺序求解后按实际占比排）
            // 含主品种的对子是"主品种单标够不到时"的首选退路，权重高于不含主品种的对子
            varieties.pairs().forEach { (a, b) ->
                val involvesPrimary = primary != null && (a == primary || b == primary)
                val weight = when {
                    involvesPrimary -> W_DUAL
                    primary != null -> W_DUAL_OTHER
                    else -> W_DUAL
                }
                val bin = newBinary(model, "b_dv_${style.id}_${a}_$b", weight)
                list += BinaryClaim("dualVariety", "$a·$b", bin, th.dualVarietyCombined) { used ->
                    fraction(used) { it.variety == a || it.variety == b }
                }
            }
            // 年份：偏好年份优先
            vintages.forEach { vintage ->
                val weight = if (vintage == style.preferredVintage) W_VINTAGE else W_VINTAGE_OTHER
                val bin = newBinary(model, "b_vt_${style.id}_$vintage", weight)
                list += BinaryClaim("vintage", vintage.toString(), bin, th.vintage) { used ->
                    fraction(used) { it.vintage == vintage }
                }
            }
            // 产区：无指定偏好，统一权重
            regions.forEach { region ->
                val bin = newBinary(model, "b_rg_${style.id}_$region", W_REGION)
                list += BinaryClaim("region", region, bin, th.region) { used ->
                    fraction(used) { it.region == region }
                }
            }
            registry[style.id] = list
        }
        return registry
    }

    private fun newBinary(model: ExpressionsBasedModel, name: String, reward: Double): Variable {
        // 最小化目标：采用标注给负权重（奖励）
        return model.newVariable(name).binary().weight(-reward)
    }

    private fun candidateVarieties(style: WineStyle): List<String> {
        val pool = style.allowedVarieties
            ?: tanks.map { it.variety }.distinct()
        // 只保留手上确实有货、且理论上能凑进门边的品种，控制 0/1 变量规模
        return pool.filter { v -> tanks.any { it.variety == v && it.volume > 0 } }
    }

    private fun candidateRegions(style: WineStyle): List<String> {
        val pool = style.allowedRegions ?: tanks.map { it.region }.distinct()
        return pool.filter { r -> tanks.any { it.region == r && it.volume > 0 } }
    }

    private fun candidateVintages(style: WineStyle): List<Int> {
        val preferred = style.preferredVintage
        val recent = tanks.map { it.vintage }.distinct().sortedDescending().take(4)
        val all = (if (preferred != null) (recent + preferred).distinct() else recent)
        return all.filter { y -> tanks.any { it.vintage == y && it.volume > 0 } }
    }

    private fun <T> List<T>.pairs(): List<Pair<T, T>> {
        val out = mutableListOf<Pair<T, T>>()
        for (i in indices) for (j in i + 1 until size) out += this[i] to this[j]
        return out
    }

    // ---------- big-M 标注约束 ----------

    private fun addLabelConstraints(model: ExpressionsBasedModel) {
        styles.forEachIndexed { w, style ->
            val claims = claimRegistry.getValue(style.id)
            val v = style.targetVolumeLitres
            claims.forEach { claim ->
                val e = model.newExpression("claim_${claim.variable.name}")
                tanks.forEachIndexed { t, tank ->
                    val belongs = when (claim.type) {
                        "singleVariety" -> tank.variety == claim.label
                        "dualVariety" -> claim.label.split("·").let { (a, b) ->
                            tank.variety == a || tank.variety == b
                        }
                        "vintage" -> tank.vintage.toString() == claim.label
                        "region" -> tank.region == claim.label
                        else -> false
                    }
                    if (belongs) e.set(alloc[w][t], 1.0)
                }
                // 实际量 >= 门槛*V*b；b=1 时强制达标，b=0 时约束松弛
                // 等价：实际量 - 门槛*V*b >= 0
                e.set(claim.variable, -claim.required * v)
                e.lower(0.0)
            }

            // 单品种与双品种互斥：一款酒最多采用一种品种标注方式
            val varietyClaims = claims.filter { it.type == "singleVariety" || it.type == "dualVariety" }
            if (varietyClaims.size > 1) {
                val mutex = model.newExpression("variety_mutex_${style.id}").upper(1.0)
                varietyClaims.forEach { mutex.set(it.variable, 1.0) }
            }
        }
    }

    // ---------- 结果解读 ----------

    private fun interpret(valueByName: Map<String, Double>): BlendPlan {
        val usedByWine = Array(styles.size) { HashMap<Tank, Double>() }
        styles.indices.forEach { w ->
            tanks.indices.forEach { t ->
                val x = valueByName.getValue(alloc[w][t].name)
                if (x > FLOW_EPS) usedByWine[w][tanks[t]] = x
            }
        }

        val winePlans = styles.mapIndexed { w, style ->
            buildWinePlan(style, usedByWine[w], valueByName)
        }

        val tankUsages = tanks.mapIndexed { t, tank ->
            val used = styles.indices.sumOf { w ->
                val x = valueByName.getValue(alloc[w][t].name)
                if (x > FLOW_EPS) x else 0.0
            }
            TankUsage(
                tankId = tank.id,
                initialLitres = round1(tank.volume),
                usedLitres = round1(used),
                remainingLitres = round1(tank.volume - used),
                reserve = tank.reserve,
            )
        }

        val reserveUsed = tankUsages.filter { it.reserve }.sumOf { it.usedLitres }
        val notes = mutableListOf<String>()
        reserve.globalCapLitres?.let {
            notes += "老年份底酒罐全局动用上限 ${round1(it)} 升，实际动用 ${round1(reserveUsed)} 升"
        }

        return BlendPlan(
            winePlans = winePlans,
            tankUsages = tankUsages,
            reserveTotalUsedLitres = round1(reserveUsed),
            solverWallTimeMs = 0,
            notes = notes,
        )
    }

    private fun buildWinePlan(
        style: WineStyle,
        used: Map<Tank, Double>,
        valueByName: Map<String, Double>,
    ): WinePlan {
        val total = used.values.sum()
        val decisions = mutableListOf<String>()

        val allocations = used.entries
            .sortedByDescending { it.value }
            .map { (tank, litres) ->
                TankAllocation(
                    tankId = tank.id,
                    variety = tank.variety,
                    vintage = tank.vintage,
                    region = tank.region,
                    litres = round1(litres),
                    fractionOfWine = round4(litres / total),
                    reserve = tank.reserve,
                )
            }

        val abv = weighted(used, total) { it.abv }
        val ta = weighted(used, total) { it.ta }
        val rs = weighted(used, total) { it.rs }

        // 品种标注实际占比（用于双品种排序与放弃解释）
        val varietyShares = used.entries
            .groupBy({ it.key.variety }, { it.value })
            .mapValues { (_, ls) -> ls.sum() / total }
            .toList()
            .sortedByDescending { it.second }

        val labels = claimRegistry.getValue(style.id).mapNotNull { claim ->
            val adopted = valueByName.getValue(claim.variable.name) > 0.5
            val achieved = claim.fractionOf(used)
            when (claim.type) {
                "dualVariety" -> {
                    val (a, b) = claim.label.split("·")
                    val sa = varietyShares.firstOrNull { it.first == a }?.second ?: 0.0
                    val sb = varietyShares.firstOrNull { it.first == b }?.second ?: 0.0
                    // 双品种标签按实际占比从大到小重排
                    val ordered = if (sa >= sb) "$a·$b" else "$b·$a"
                    val note = if (adopted) {
                        "两品种合计 ${pct(achieved)}，按占比排序：$ordered（${pct(maxOf(sa, sb))} / ${pct(minOf(sa, sb))}）"
                    } else {
                        ""
                    }
                    LabelClaim("dualVariety", ordered, adopted, round4(achieved), claim.required, note)
                }
                else -> LabelClaim(
                    type = claim.type,
                    label = claim.label,
                    adopted = adopted,
                    achievedFraction = round4(achieved),
                    requiredFraction = claim.required,
                    note = if (adopted) "实际占比 ${pct(achieved)}，达标" else "",
                )
            }
        }.let { raw ->
            // 未采用的候选标注分三类：
            //  - 已达标但因单/双品种互斥落选：不进报告，统一在决策说明里交代
            //  - 没够到门槛但占比 ≥ REPORT_CUTOFF：有讨论价值，保留并解释
            //  - 占比极小（接近 0）：纯噪音，过滤
            raw.filter { c ->
                when {
                    c.adopted -> true
                    c.achievedFraction + eps >= c.requiredFraction -> false
                    c.achievedFraction < REPORT_CUTOFF -> false
                    else -> true
                }
            }.sortedWith(compareByDescending<LabelClaim> { it.adopted }.thenByDescending { it.achievedFraction })
        }

        // 放弃标注的解释：只针对真正没够到门槛的标注
        labels.filter { !it.adopted }.forEach { c ->
            val gap = c.requiredFraction - c.achievedFraction
            decisions += "放弃${typeName(c.type)}标注「${c.label}」：实际 ${pct(c.achievedFraction)}，" +
                "门槛 ${pct(c.requiredFraction)}，差 ${pct(gap)}；该部分物料用于保证风格区间与产量"
        }
        // 互斥落选说明：品种标注已达标但未采用（因为采用了另一种品种标注方式）
        val droppedButQualified = claimRegistry.getValue(style.id)
            .filter { c -> c.type in setOf("singleVariety", "dualVariety") }
            .filter { c ->
                val adopted = valueByName.getValue(c.variable.name) > 0.5
                !adopted && c.fractionOf(used) + eps >= c.required
            }
        if (droppedButQualified.isNotEmpty() &&
            labels.any { it.adopted && (it.type == "singleVariety" || it.type == "dualVariety") }
        ) {
            val names = droppedButQualified.joinToString("、") {
                val name = if (it.type == "singleVariety") "单品种「${it.label}」" else "双品种「${it.label}」"
                name
            }
            decisions += "$names 同样达标，但一款酒只能采用一种品种标注方式，已选择价值更高的标注"
        }
        if (labels.none { it.adopted && (it.type == "singleVariety" || it.type == "dualVariety") }) {
            decisions += "本款未做品种标注，以调和更多来源罐换取口感平衡"
        }

        if (!style.abvRange.contains(abv, 1e-4) ||
            !style.taRange.contains(ta, 1e-4) ||
            !style.rsRange.contains(rs, 1e-4)
        ) {
            decisions += "警告：成品指标超出风格区间（不应发生，请检查求解器容差）"
        }

        val reserveUsed = used.entries.filter { it.key.reserve }.sumOf { it.value }
        reserve.perWineFraction?.let { frac ->
            if (reserveUsed / total > frac + eps) {
                decisions += "警告：底酒罐占比 ${pct(reserveUsed / total)} 超过单款上限 ${pct(frac)}"
            }
        }

        return WinePlan(
            styleId = style.id,
            styleName = style.name,
            plannedVolumeLitres = round1(style.targetVolumeLitres),
            achievedVolumeLitres = round1(total),
            abv = round2(abv),
            totalAcid = round2(ta),
            residualSugar = round2(rs),
            allocations = allocations,
            labels = labels,
            reserveLitresUsed = round1(reserveUsed),
            decisions = decisions,
        )
    }

    private fun fraction(used: Map<Tank, Double>, predicate: (Tank) -> Boolean): Double {
        val total = used.values.sum()
        if (total <= 0.0) return 0.0
        val part = used.entries.filter { predicate(it.key) }.sumOf { it.value }
        return part / total
    }

    private fun weighted(used: Map<Tank, Double>, total: Double, prop: (Tank) -> Double): Double {
        if (total <= 0.0) return 0.0
        return used.entries.sumOf { it.value * prop(it.key) } / total
    }

    private fun typeName(t: String) = when (t) {
        "singleVariety" -> "单一品种"
        "dualVariety" -> "双品种"
        "vintage" -> "年份"
        "region" -> "产区"
        else -> t
    }

    private fun pct(x: Double) = "${(x * 100).toBigDecimal().setScale(1, java.math.RoundingMode.HALF_UP)}%"
    private fun round1(x: Double) = abs(x).let { if (it < FLOW_EPS) 0.0 else Math.round(x * 10) / 10.0 }
    private fun round2(x: Double) = Math.round(x * 100) / 100.0
    private fun round4(x: Double) = Math.round(x * 10000) / 10000.0

    companion object {
        // 标注奖励权重（最小化目标中取负）。量级远大于底酒惩罚，保证优先争取标注。
        // 层次：主品种单标 > 主品种参与的双标 > 其他单标 > 其他双标 > 偏好年份 > 其他年份 > 产区
        const val W_SINGLE = 100_000.0
        const val W_SINGLE_OTHER = 78_000.0
        const val W_DUAL = 90_000.0
        const val W_DUAL_OTHER = 70_000.0
        const val W_VINTAGE = 80_000.0
        const val W_VINTAGE_OTHER = 60_000.0
        const val W_REGION = 70_000.0
        const val FLOW_EPS = 0.05
        /** 报告中"放弃标注"只保留实际占比达到该比例的候选，0% 之类的噪音不展示 */
        const val REPORT_CUTOFF = 0.05
    }
}
