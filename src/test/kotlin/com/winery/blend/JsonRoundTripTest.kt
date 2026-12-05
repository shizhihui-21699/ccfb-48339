package com.winery.blend

import com.winery.blend.data.SampleWinery
import com.winery.blend.domain.BlendPlan
import com.winery.blend.domain.BlendRequest
import com.winery.blend.solver.BlendSolver
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JsonRoundTripTest {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `请求与方案均可 JSON 序列化往返`() {
        val req = SampleWinery.request()
        val encoded = json.encodeToString(BlendRequest.serializer(), req)
        val decoded = json.decodeFromString(BlendRequest.serializer(), encoded)
        assertEquals(req.tanks.size, decoded.tanks.size)
        assertEquals(req.styles.size, decoded.styles.size)
        assertEquals(0.85, decoded.thresholds.singleVariety)

        val plan = BlendSolver(decoded).solve()
        val planJson = json.encodeToString(BlendPlan.serializer(), plan)
        val planBack = json.decodeFromString(BlendPlan.serializer(), planJson)
        assertEquals(plan.winePlans.size, planBack.winePlans.size)
        assertTrue(planBack.winePlans.all { it.feasible })
        // 标注结果在往返后保持
        plan.winePlans.zip(planBack.winePlans).forEach { (a, b) ->
            assertEquals(
                a.labels.filter { it.adopted }.map { it.label },
                b.labels.filter { it.adopted }.map { it.label },
            )
        }
    }
}
