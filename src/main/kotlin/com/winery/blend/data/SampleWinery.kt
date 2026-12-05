package com.winery.blend.data

import com.winery.blend.domain.BlendRequest
import com.winery.blend.domain.LabelThresholds
import com.winery.blend.domain.Range
import com.winery.blend.domain.ReservePolicy
import com.winery.blend.domain.Tank
import com.winery.blend.domain.WineStyle

/**
 * 示例数据：宁夏贺兰山东麓一家中型酒庄，33 个原酒罐、合计约 112.5 kL。
 *
 * 品种：赤霞珠(CS)、美乐(M)、西拉(SY)、马瑟兰(MA)、霞多丽(CH)、贵人香(IT)
 * 产区：宁夏贺兰山东麓、新疆天山北麓、山东蓬莱、河北沙城
 * 三个 2022 年罐标记为 reserve，是留给明年做底酒的老年份酒。
 */
object SampleWinery {

    private fun tank(
        id: String, variety: String, vintage: Int, region: String,
        abv: Double, ta: Double, rs: Double, volume: Double, reserve: Boolean = false,
    ) = Tank(id, variety, vintage, region, abv, ta, rs, volume, reserve)

    val tanks: List<Tank> = listOf(
        // ---- 赤霞珠 ----
        tank("T01", "赤霞珠", 2024, "宁夏贺兰山东麓", 13.8, 6.2, 2.1, 8000.0),
        tank("T02", "赤霞珠", 2024, "宁夏贺兰山东麓", 13.5, 6.6, 2.4, 6500.0),
        tank("T03", "赤霞珠", 2023, "宁夏贺兰山东麓", 14.1, 5.9, 1.9, 5000.0),
        tank("T04", "赤霞珠", 2024, "新疆天山北麓", 13.2, 6.8, 2.8, 4500.0),
        tank("T05", "赤霞珠", 2023, "山东蓬莱", 12.6, 7.4, 3.6, 3000.0),
        // ---- 美乐 ----
        tank("T06", "美乐", 2024, "宁夏贺兰山东麓", 13.1, 5.8, 2.6, 7000.0),
        tank("T07", "美乐", 2024, "宁夏贺兰山东麓", 12.8, 6.1, 3.0, 5500.0),
        tank("T08", "美乐", 2023, "河北沙城", 12.4, 6.9, 3.8, 3500.0),
        tank("T09", "美乐", 2024, "山东蓬莱", 12.2, 7.1, 4.2, 2500.0),
        // ---- 西拉 ----
        tank("T10", "西拉", 2024, "宁夏贺兰山东麓", 14.0, 5.6, 2.2, 5000.0),
        tank("T11", "西拉", 2024, "新疆天山北麓", 13.6, 6.0, 2.7, 4000.0),
        tank("T12", "西拉", 2023, "宁夏贺兰山东麓", 13.9, 5.4, 1.8, 2800.0),
        // ---- 马瑟兰 ----
        tank("T13", "马瑟兰", 2024, "宁夏贺兰山东麓", 13.4, 6.3, 2.5, 6000.0),
        tank("T14", "马瑟兰", 2024, "宁夏贺兰山东麓", 13.0, 6.7, 3.1, 4500.0),
        tank("T15", "马瑟兰", 2023, "河北沙城", 12.7, 7.0, 3.5, 2500.0),
        // ---- 霞多丽 ----
        tank("T16", "霞多丽", 2024, "宁夏贺兰山东麓", 12.2, 6.4, 4.5, 5500.0),
        tank("T17", "霞多丽", 2024, "宁夏贺兰山东麓", 11.8, 6.9, 5.8, 4500.0),
        tank("T18", "霞多丽", 2024, "山东蓬莱", 11.4, 7.2, 7.6, 3500.0),
        tank("T19", "霞多丽", 2023, "河北沙城", 11.6, 7.0, 6.4, 2500.0),
        // ---- 贵人香 ----
        tank("T20", "贵人香", 2024, "宁夏贺兰山东麓", 11.2, 7.1, 9.5, 3000.0),
        tank("T21", "贵人香", 2024, "山东蓬莱", 10.8, 7.6, 12.4, 2200.0),
        // ---- 小罐/调剂罐 ----
        tank("T22", "赤霞珠", 2024, "宁夏贺兰山东麓", 13.0, 7.0, 3.2, 1800.0),
        tank("T23", "美乐", 2023, "宁夏贺兰山东麓", 12.9, 6.3, 2.9, 1600.0),
        tank("T24", "西拉", 2024, "山东蓬莱", 12.5, 7.2, 4.0, 1400.0),
        tank("T25", "马瑟兰", 2024, "新疆天山北麓", 13.3, 6.1, 2.6, 1500.0),
        tank("T26", "霞多丽", 2024, "新疆天山北麓", 12.0, 6.6, 5.2, 1800.0),
        tank("T27", "赤霞珠", 2023, "河北沙城", 12.4, 7.2, 4.1, 1200.0),
        tank("T28", "美乐", 2024, "新疆天山北麓", 12.7, 6.5, 3.3, 1300.0),
        tank("T29", "贵人香", 2023, "河北沙城", 11.0, 7.4, 10.8, 1000.0),
        tank("T30", "马瑟兰", 2023, "山东蓬莱", 12.5, 7.3, 3.9, 900.0),
        // ---- 老年份底酒罐（reserve，明年做底酒用，限量动用）----
        tank("T31", "赤霞珠", 2022, "宁夏贺兰山东麓", 13.6, 6.5, 2.5, 4000.0, reserve = true),
        tank("T32", "美乐", 2022, "宁夏贺兰山东麓", 12.9, 6.7, 3.1, 3000.0, reserve = true),
        tank("T33", "霞多丽", 2022, "宁夏贺兰山东麓", 12.0, 6.8, 5.5, 1500.0, reserve = true),
    )

    val styles: List<WineStyle> = listOf(
        WineStyle(
            id = "W1",
            name = "酒庄珍藏·赤霞珠干红",
            targetVolumeLitres = 15000.0,
            abvRange = Range(13.3, 14.2),
            taRange = Range(5.8, 6.8),
            rsRange = Range(1.5, 4.5),
            allowedVarieties = listOf("赤霞珠", "美乐", "西拉"),
            allowedRegions = listOf("宁夏贺兰山东麓", "新疆天山北麓"),
            primaryVariety = "赤霞珠",
            preferredVintage = 2024,
        ),
        WineStyle(
            id = "W2",
            name = "美乐干红",
            targetVolumeLitres = 12000.0,
            abvRange = Range(12.4, 13.6),
            taRange = Range(5.9, 7.0),
            rsRange = Range(2.0, 4.5),
            allowedVarieties = listOf("美乐", "赤霞珠", "马瑟兰"),
            primaryVariety = "美乐",
            preferredVintage = 2024,
        ),
        WineStyle(
            id = "W3",
            name = "西拉·赤霞珠混酿干红",
            targetVolumeLitres = 10000.0,
            abvRange = Range(12.8, 14.1),
            taRange = Range(5.6, 6.9),
            rsRange = Range(1.8, 4.5),
            allowedVarieties = listOf("西拉", "赤霞珠", "美乐"),
            primaryVariety = "西拉",
            preferredVintage = 2024,
        ),
        WineStyle(
            id = "W4",
            name = "马瑟兰干红",
            targetVolumeLitres = 10000.0,
            abvRange = Range(12.6, 13.8),
            taRange = Range(6.0, 7.2),
            rsRange = Range(2.0, 4.5),
            allowedVarieties = listOf("马瑟兰", "美乐", "赤霞珠"),
            primaryVariety = "马瑟兰",
            preferredVintage = 2024,
        ),
        WineStyle(
            id = "W5",
            name = "霞多丽半干白",
            targetVolumeLitres = 9000.0,
            abvRange = Range(11.0, 12.4),
            taRange = Range(6.2, 7.4),
            rsRange = Range(6.0, 11.0),
            allowedVarieties = listOf("霞多丽", "贵人香"),
            primaryVariety = "霞多丽",
            preferredVintage = 2024,
        ),
    )

    fun request(): BlendRequest = BlendRequest(
        tanks = tanks,
        styles = styles,
        thresholds = LabelThresholds(
            singleVariety = 0.85,
            dualVarietyCombined = 0.85,
            vintage = 0.85,
            region = 0.85,
        ),
        reservePolicy = ReservePolicy(
            globalCapLitres = 7000.0,
            perWineFraction = 0.10,
        ),
    )
}
