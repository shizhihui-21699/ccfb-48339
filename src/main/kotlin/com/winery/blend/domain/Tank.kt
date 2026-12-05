package com.winery.blend.domain

import kotlinx.serialization.Serializable

/**
 * 一个原酒罐：酿酒师每年调配前手上的基础物料。
 *
 * @property id       罐号
 * @property variety  葡萄品种，如 "赤霞珠"
 * @property vintage  年份，如 2024
 * @property region   产区，如 "宁夏贺兰山东麓"
 * @property abv      酒精度 % vol
 * @property ta       总酸 g/L（以酒石酸计）
 * @property rs       残糖 g/L
 * @property volume   当前存量（升）
 * @property reserve  是否为留给明年做底酒的老年份罐；为 true 时受保留策略限量
 */
@Serializable
data class Tank(
    val id: String,
    val variety: String,
    val vintage: Int,
    val region: String,
    val abv: Double,
    val ta: Double,
    val rs: Double,
    val volume: Double,
    val reserve: Boolean = false,
)
