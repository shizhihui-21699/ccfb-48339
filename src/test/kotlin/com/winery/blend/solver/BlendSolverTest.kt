package com.winery.blend.solver

import com.winery.blend.domain.BlendRequest
import com.winery.blend.domain.LabelThresholds
import com.winery.blend.domain.Range
import com.winery.blend.domain.ReservePolicy
import com.winery.blend.domain.Tank
import com.winery.blend.domain.WinePlan
import com.winery.blend.domain.WineStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class BlendSolverTest {

    private fun tank(id: String, v: String, y: Int, r: String, abv: Double, ta: Double, rs: Double, vol: Double, reserve: Boolean = false) =
        Tank(id, v, y, r, abv, ta, rs, vol, reserve)

    private val baseTanks = listOf(
        tank("A1", "赤霞珠", 2024, "宁夏", 13.8, 6.2, 2.0, 5000.0),
        tank("A2", "赤霞珠", 2024, "宁夏", 13.4, 6.5, 2.4, 4000.0),
        tank("B1", "美乐", 2024, "宁夏", 12.8, 6.4, 3.0, 3000.0),
        tank("C1", "西拉", 2023, "新疆", 13.6, 6.0, 2.5, 2000.0),
        tank("R1", "赤霞珠", 2022, "宁夏", 13.5, 6.6, 2.6, 2000.0, reserve = true),
    )

    private fun style(
        id: String = "W",
        target: Double = 6000.0,
        abv: Range = Range(12.5, 14.0),
        ta: Range = Range(5.8, 7.0),
        rs: Range = Range(1.5, 5.0),
        varieties: List<String>? = null,
        regions: List<String>? = null,
    ) = WineStyle(
        id = id, name = "测试酒", targetVolumeLitres = target,
        abvRange = abv, taRange = ta, rsRange = rs,
        allowedVarieties = varieties, allowedRegions = regions, preferredVintage = 2024,
    )

    private fun WinePlan.fraction(predicate: (Tank) -> Boolean): Double {
        val total = allocations.sumOf { it.litres }
        val part = allocations.filter { predicate(tankRef(it.tankId)) }.sumOf { it.litres }
        return part / total
    }

    private val tankById = baseTanks.associateBy { it.id }
    private fun tankRef(id: String) = tankById.getValue(id)

    @Test
    fun `单品种占比过门槛才采用标注`() {
        val req = BlendRequest(baseTanks, listOf(style(target = 6000.0)))
        val plan = BlendSolver(req).solve()
        val wine = plan.winePlans.single()

        // 赤霞珠可用 9000L，目标 6000L，理应能做到 ≥85%
        val csClaim = wine.labels.firstOrNull { it.type == "singleVariety" && it.adopted }
        assertTrue(csClaim != null, "应能采用单品种标注，实际 labels=${wine.labels}")
        assertTrue(wine.fraction { it.variety == "赤霞珠" } >= 0.85 - 1e-6)
    }

    @Test
    fun `达不到门槛时放弃标注但仍给出可行调配`() {
        // 目标 11000L，但赤霞珠只有 9000L（含底酒罐则更多，先禁用底酒）
        val tanks = baseTanks.filterNot { it.reserve }
        val req = BlendRequest(
            tanks,
            listOf(style(target = 11000.0, abv = Range(12.0, 14.0), ta = Range(5.5, 7.5))),
            LabelThresholds(),
            ReservePolicy(globalCapLitres = null, perWineFraction = null),
        )
        val plan = BlendSolver(req).solve()
        val wine = plan.winePlans.single()
        assertTrue(wine.feasible, "产量必须满足")
        val cs = wine.fraction { it.variety == "赤霞珠" }
        assertTrue(cs < 0.85, "赤霞珠占比应低于 85%，实际 $cs")
        assertTrue(
            wine.labels.none { it.type == "singleVariety" && it.adopted },
            "达不到门槛时不应出现已采用的单品种标注"
        )
        assertTrue(wine.decisions.any { it.contains("放弃") }, "应解释放弃原因")
    }

    @Test
    fun `酒精度与酸度必须落在风格区间内`() {
        val req = BlendRequest(
            baseTanks,
            listOf(style(abv = Range(13.0, 13.5), ta = Range(6.2, 6.6))),
        )
        val wine = BlendSolver(req).solve().winePlans.single()
        assertTrue(wine.abv in 13.0..13.5, "酒精度越界: ${wine.abv}")
        assertTrue(wine.totalAcid in 6.2..6.6, "总酸越界: ${wine.totalAcid}")
    }

    @Test
    fun `罐容量约束不被突破`() {
        val req = BlendRequest(baseTanks, listOf(style(target = 6000.0)))
        val plan = BlendSolver(req).solve()
        plan.tankUsages.forEach { u ->
            assertTrue(u.usedLitres <= u.initialLitres + 1e-6, "罐 ${u.tankId} 超用")
            assertTrue(u.remainingLitres >= -1e-6)
        }
    }

    @Test
    fun `多款酒争抢同一罐时总量不超存量`() {
        val req = BlendRequest(
            baseTanks,
            listOf(
                WineStyle(id = "W1", name = "酒一", targetVolumeLitres = 5000.0,
                    abvRange = Range(12.5, 14.0), taRange = Range(5.8, 7.0), rsRange = Range(1.5, 5.0),
                    preferredVintage = 2024),
                WineStyle(id = "W2", name = "酒二", targetVolumeLitres = 5000.0,
                    abvRange = Range(12.5, 14.0), taRange = Range(5.8, 7.0), rsRange = Range(1.5, 5.0),
                    preferredVintage = 2024),
            ),
        )
        val plan = BlendSolver(req).solve()
        plan.tankUsages.forEach { u ->
            assertTrue(u.usedLitres <= u.initialLitres + 1e-6, "罐 ${u.tankId} 被两款酒合计超用")
        }
        assertEquals(10000.0, plan.winePlans.sumOf { it.achievedVolumeLitres }, 1.0)
    }

    @Test
    fun `底酒罐受全局与单款比例双重限量`() {
        val req = BlendRequest(
            baseTanks,
            listOf(style(target = 8000.0, abv = Range(12.5, 14.0), ta = Range(5.8, 7.0))),
            LabelThresholds(),
            ReservePolicy(globalCapLitres = 500.0, perWineFraction = 0.05),
        )
        val plan = BlendSolver(req).solve()
        val wine = plan.winePlans.single()
        assertTrue(plan.reserveTotalUsedLitres <= 500.0 + 1e-6, "全局底酒上限被突破")
        assertTrue(wine.reserveLitresUsed / wine.achievedVolumeLitres <= 0.05 + 1e-6, "单款底酒比例被突破")
    }

    @Test
    fun `双品种标注按占比降序排列且合计达标`() {
        // 构造单品种凑不够 85%、但两品种合计能达标的场景
        val tanks = listOf(
            tank("X1", "西拉", 2024, "宁夏", 13.5, 6.2, 2.5, 3000.0),
            tank("X2", "西拉", 2024, "宁夏", 13.3, 6.4, 2.7, 2000.0),
            tank("M1", "美乐", 2024, "宁夏", 12.9, 6.5, 3.0, 4000.0),
            tank("M2", "美乐", 2024, "宁夏", 12.7, 6.7, 3.2, 2000.0),
        )
        val req = BlendRequest(
            tanks,
            listOf(WineStyle(id = "W", name = "混酿", targetVolumeLitres = 10000.0,
                abvRange = Range(12.0, 14.0), taRange = Range(5.8, 7.2), rsRange = Range(1.5, 5.0),
                allowedVarieties = listOf("西拉", "美乐"), preferredVintage = 2024)),
            LabelThresholds(singleVariety = 0.85, dualVarietyCombined = 0.85),
            ReservePolicy(null, null),
        )
        val wine = BlendSolver(req).solve().winePlans.single()
        val dual = wine.labels.firstOrNull { it.type == "dualVariety" && it.adopted }
            ?: fail("应采用双品种标注: ${wine.labels}")
        val total = wine.allocations.sumOf { it.litres }
        val shiraz = wine.allocations.filter { tankRef2(tanks, it.tankId).variety == "西拉" }.sumOf { it.litres } / total
        val merlot = 1.0 - shiraz
        // 标签第一个必须是占比更大的品种
        val first = dual.label.substringBefore("·")
        assertEquals(if (shiraz >= merlot) "西拉" else "美乐", first)
        assertTrue(shiraz + merlot >= 0.85 - 1e-6)
        assertTrue(
            wine.labels.none { it.type == "singleVariety" && it.adopted },
            "单品种与双品种标注不得同时出现"
        )
    }

    private fun tankRef2(tanks: List<Tank>, id: String) = tanks.first { it.id == id }

    @Test
    fun `酒款主品种优先获得单品种标注`() {
        // 美乐与赤霞珠都能凑到 85%，但酒款定位是美乐干红 → 标美乐而非赤霞珠
        val req = BlendRequest(
            baseTanks,
            listOf(
                WineStyle(
                    id = "W", name = "美乐干红", targetVolumeLitres = 3000.0,
                    abvRange = Range(12.0, 14.0), taRange = Range(5.5, 7.5), rsRange = Range(1.5, 5.0),
                    allowedVarieties = listOf("美乐", "赤霞珠"),
                    primaryVariety = "美乐", preferredVintage = 2024,
                )
            ),
        )
        val wine = BlendSolver(req).solve().winePlans.single()
        val adopted = wine.labels.filter { it.adopted && it.type == "singleVariety" }.map { it.label }
        assertEquals(listOf("美乐"), adopted)
    }

    @Test
    fun `产区准入名单之外的罐不被使用`() {
        val req = BlendRequest(
            baseTanks,
            listOf(style(target = 6000.0, regions = listOf("宁夏"))),
        )
        val wine = BlendSolver(req).solve().winePlans.single()
        assertTrue(wine.allocations.none { it.region == "新疆" }, "新疆罐不在准入名单内")
    }

    @Test
    fun `风格区间无解时抛出明确异常`() {
        val req = BlendRequest(
            baseTanks,
            listOf(style(abv = Range(16.0, 17.0))),
        )
        try {
            BlendSolver(req).solve()
            fail("应当因无可行解失败")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("可行解"))
        }
    }
}
