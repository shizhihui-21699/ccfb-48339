package com.winery.blend.report

import com.winery.blend.domain.BlendPlan
import com.winery.blend.domain.LabelClaim
import com.winery.blend.domain.WinePlan

/** 面向酿酒师的终端文本报告。 */
object TextReport {

    fun render(plan: BlendPlan): String = buildString {
        appendLine("════════════════════════════════════════════════════════════════")
        appendLine(" 混酿调配方案报告")
        appendLine(" 求解耗时 ${plan.solverWallTimeMs} ms")
        appendLine("════════════════════════════════════════════════════════════════")

        plan.winePlans.forEach { wine ->
            appendLine()
            appendLine("┌─ ${wine.styleName}（${wine.styleId}）")
            appendLine(
                "│  目标 ${wine.plannedVolumeLitres.toInt()} L  实际 ${wine.achievedVolumeLitres.toInt()} L" +
                    "  酒精度 ${wine.abv}%vol  总酸 ${wine.totalAcid} g/L  残糖 ${wine.residualSugar} g/L" +
                    "  底酒动用 ${wine.reserveLitresUsed.toInt()} L"
            )
            appendLine("│")
            appendLine("│ 【酒标标注】")
            wine.labels.filter { it.adopted }.forEach { c ->
                appendLine("│   ✔ ${typeName(c.type)}：${c.label}${if (c.note.isNotBlank()) "  （${c.note}）" else ""}")
            }
            wine.labels.filter { !it.adopted }.forEach { c ->
                appendLine("│   ✘ ${typeName(c.type)}：${c.label}  实际 ${pct(c.achievedFraction)} / 门槛 ${pct(c.requiredFraction)}")
            }
            appendLine("│")
            appendLine("│ 【取罐明细】")
            appendLine("│   ${"罐号".padEnd(6)} ${"品种".padEnd(5)} ${"年份".padEnd(6)} ${"产区".padEnd(10)} ${"升数".padEnd(9)} ${"占比".padEnd(7)} 底酒")
            wine.allocations.forEach { a ->
                val star = if (a.reserve) "★" else ""
                appendLine(
                    "│   ${a.tankId.padEnd(6)} ${a.variety.padEnd(5)} ${a.vintage.toString().padEnd(6)} " +
                        "${a.region.padEnd(10)} ${a.litres.toInt().toString().padEnd(9)} ${pct(a.fractionOfWine).padEnd(7)} $star"
                )
            }
            if (wine.decisions.isNotEmpty()) {
                appendLine("│")
                appendLine("│ 【调配决策说明】")
                wine.decisions.forEach { appendLine("│   · $it") }
            }
            appendLine("└────────────────────────────────────────────────────────────────")
        }

        appendLine()
        appendLine("【酒罐库存去向】")
        appendLine("  ${"罐号".padEnd(6)} ${"期初(L)".padEnd(10)} ${"已用(L)".padEnd(10)} ${"剩余(L)".padEnd(10)} 底酒")
        plan.tankUsages.forEach { u ->
            val star = if (u.reserve) "★" else ""
            appendLine(
                "  ${u.tankId.padEnd(6)} ${u.initialLitres.toInt().toString().padEnd(10)} " +
                    "${u.usedLitres.toInt().toString().padEnd(10)} ${u.remainingLitres.toInt().toString().padEnd(10)} $star"
            )
        }
        appendLine()
        plan.notes.forEach { appendLine("· $it") }
        val totalUsed = plan.tankUsages.sumOf { it.usedLitres }
        val totalInit = plan.tankUsages.sumOf { it.initialLitres }
        appendLine("· 全庄动用 ${totalUsed.toInt()} L / 库存 ${totalInit.toInt()} L，剩余 ${(totalInit - totalUsed).toInt()} L")
    }

    private fun typeName(t: String) = when (t) {
        "singleVariety" -> "单一品种"
        "dualVariety" -> "双品种并标"
        "vintage" -> "年份"
        "region" -> "产区"
        else -> t
    }

    private fun pct(x: Double): String =
        "${(x * 100).toBigDecimal().setScale(1, java.math.RoundingMode.HALF_UP)}%"
}
