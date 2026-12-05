package com.winery.blend.domain

import kotlinx.serialization.Serializable

/** 可序列化的闭区间 [lo, hi]。 */
@Serializable
data class Range(
    val lo: Double,
    val hi: Double,
) {
    init {
        require(lo <= hi) { "区间下界不能大于上界: $lo > $hi" }
    }

    fun contains(v: Double, eps: Double = 1e-9): Boolean = v >= lo - eps && v <= hi + eps
}

/**
 * 酒标标注门槛。中国葡萄酒国标（GB 15037）及常见产区规则：
 * 单品种标注通常要求 ≥75%，本服务默认采用更严格的 85%；
 * 年份酒、产区酒同样要求 ≥80%~85%，这里统一默认 85% 且全部可配置。
 *
 * 双品种并标时要求两品种合计占比达到 [dualVarietyCombined]（默认 85%），
 * 且酒标上必须按实际占比从大到小排列（求解后在报告中排序输出）。
 */
@Serializable
data class LabelThresholds(
    /** 单一品种标注所需的最低占比 */
    val singleVariety: Double = 0.85,
    /** 双品种并标时两品种合计的最低占比 */
    val dualVarietyCombined: Double = 0.85,
    /** 年份标注所需的该年份最低占比 */
    val vintage: Double = 0.85,
    /** 产区标注所需的该产区最低占比 */
    val region: Double = 0.85,
)

/**
 * 老年份底酒罐（Tank.reserve = true）的保留策略。
 *
 * @property globalCapLitres  所有成品酒合计可动用的保留罐总量上限（升）；null 表示不限
 * @property perWineFraction  单款成品酒中保留罐来源占比上限；null 表示不限
 */
@Serializable
data class ReservePolicy(
    val globalCapLitres: Double? = 8000.0,
    val perWineFraction: Double? = 0.10,
)

/**
 * 一款成品酒的风格定义与生产目标。
 *
 * 区间为硬约束：调配结果的体积加权指标必须落在区间内，否则该标注/方案被放弃。
 *
 * @property targetVolumeLitres 目标产量（升）
 * @property abvRange           酒精度允许区间 % vol
 * @property taRange            总酸允许区间 g/L
 * @property rsRange            残糖允许区间 g/L（半甜/甜型酒用；干酒也给窄区间）
 * @property allowedVarieties   允许使用的品种；null 表示不限制
 * @property allowedRegions     允许使用的产区；null 表示不限制
 * @property primaryVariety     酒款定位的主品种：优先为其争取单品种标注；
 *                              主品种够不到门槛时才考虑双品种并标或其他品种标注；null 表示无偏好
 * @property preferredVintage   希望标注的年份；null 表示由求解器自行挑选可达标年份
 */
@Serializable
data class WineStyle(
    val id: String,
    val name: String,
    val targetVolumeLitres: Double,
    val abvRange: Range,
    val taRange: Range,
    val rsRange: Range,
    val allowedVarieties: List<String>? = null,
    val allowedRegions: List<String>? = null,
    val primaryVariety: String? = null,
    val preferredVintage: Int? = null,
)

/** 一次调配请求：手上的罐、要做的酒、规则参数。 */
@Serializable
data class BlendRequest(
    val tanks: List<Tank>,
    val styles: List<WineStyle>,
    val thresholds: LabelThresholds = LabelThresholds(),
    val reservePolicy: ReservePolicy = ReservePolicy(),
)
