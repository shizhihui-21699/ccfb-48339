package com.winery.blend

import com.winery.blend.data.SampleWinery
import com.winery.blend.report.TextReport
import com.winery.blend.solver.BlendSolver
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.system.exitProcess

/**
 * 入口：
 *   blend                 用内置示例酒庄数据求解，报告打印到终端
 *   blend --json out.json 同时把结构化方案写入 JSON 文件
 *   blend --req in.json    从 JSON 文件读取 BlendRequest
 */
fun main(args: Array<String>) {
    // 静音 ojAlgo 首次运行的硬件 profile 提示（库内置开关）
    System.setProperty("shut.up.ojAlgo", "true")

    val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    val reqPath = args.indexOf("--req").let { if (it >= 0) args.getOrNull(it + 1) else null }
    val outPath = args.indexOf("--json").let { if (it >= 0) args.getOrNull(it + 1) else null }

    val request = if (reqPath != null) {
        val file = File(reqPath)
        require(file.exists()) { "请求文件不存在: $reqPath" }
        json.decodeFromString(com.winery.blend.domain.BlendRequest.serializer(), file.readText())
    } else {
        SampleWinery.request()
    }

    val plan = try {
        BlendSolver(request).solve()
    } catch (e: IllegalStateException) {
        System.err.println("求解失败：${e.message}")
        exitProcess(2)
    }

    println(TextReport.render(plan))
    if (outPath != null) {
        File(outPath).writeText(json.encodeToString(com.winery.blend.domain.BlendPlan.serializer(), plan))
        println("结构化方案已写入：$outPath")
    }
}
