package com.winery.blend.domain

import kotlinx.serialization.Serializable

/** 某款成品酒从某个罐取用的量。 */
@Serializable
data class TankAllocation(
    val tankId: String,
    val variety: String,
    val vintage: Int,
    val region: String,
    val litres: Double,
    val fractionOfWine: Double,
    val reserve: Boolean,
)

/** 成品酒上最终采用（或放弃）的一类标注。 */
@Serializable
data class LabelClaim(
    val type: String,
    /** 酒标文案，例如 "赤霞珠"、"美乐·西拉"、"2024"、"宁夏贺兰山东麓" */
    val label: String,
    val adopted: Boolean,
    /** 实际达到的占比，如 0.912 */
    val achievedFraction: Double,
    /** 该标注要求的门槛占比；放弃时用于解释差距 */
    val requiredFraction: Double,
    val note: String = "",
)

/** 一款成品酒的调配结果。 */
@Serializable
data class WinePlan(
    val styleId: String,
    val styleName: String,
    val plannedVolumeLitres: Double,
    val achievedVolumeLitres: Double,
    val abv: Double,
    val totalAcid: Double,
    val residualSugar: Double,
    val allocations: List<TankAllocation>,
    val labels: List<LabelClaim>,
    val reserveLitresUsed: Double,
    /** 求解器为保口感/可行性而放弃标注等需要酿酒师知晓的说明 */
    val decisions: List<String>,
) {
    val feasible: Boolean get() = achievedVolumeLitres >= plannedVolumeLitres - 1e-6
}

/** 全部罐的最终去向。 */
@Serializable
data class TankUsage(
    val tankId: String,
    val initialLitres: Double,
    val usedLitres: Double,
    val remainingLitres: Double,
    val reserve: Boolean,
)

/** 一次完整调配方案。 */
@Serializable
data class BlendPlan(
    val winePlans: List<WinePlan>,
    val tankUsages: List<TankUsage>,
    val reserveTotalUsedLitres: Double,
    val solverWallTimeMs: Long,
    val notes: List<String>,
)
