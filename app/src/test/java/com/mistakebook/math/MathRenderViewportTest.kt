package com.mistakebook.math

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 公式渲染的**几何契约**。
 *
 * ## 一、视口宽度必须容得下最宽的公式
 *
 * math.html 的排版上限是 `limit = min(innerWidth, maxDevicePx / dpr)`，
 * 而 `maxDevicePx = MAX_BITMAP_EDGE - 32 = 2016`（设备像素）。
 * 公式内容的最右边缘能到 `maxDevicePx + 8 * dpr`——视口比它窄，
 * 公式右侧就会被裁掉（这是真实反馈过的「公式右边被切」）。
 *
 * 视口宽度一旦小于 `maxDevicePx`，`min()` 的第一项就会反过来生效，
 * `limit` 变小 → 超宽公式被**缩小字号** → 排版结果变了。
 * 所以视口宽度必须 ≥ maxDevicePx，而且要留出 dpr 的余量。
 *
 * ## 二、渲染结果不许变：长卷宽度与批的组成都是「几何输入」
 *
 * 这两条曾经都被「优化」过，两条都让**同一条公式的像素变了**（实测指纹比对）：
 *
 * - **长卷宽度**：`renderBatch` 改成返回内容右边缘（`contentWidth`）而不是
 *   宽度上限，位图面积小了一半（-52%），但抓图画布的裁剪边界也跟着变了，
 *   同一条公式的抗锯齿像素就不同了（65 条里 2 条指纹变了）。
 * - **批的组成**：把同一道题里 4 个 RichText 的公式合并进一条长卷，
 *   WebView 往返从 21 次降到 17 次（-19%），但公式在卷里的 y 坐标变了，
 *   亚像素相位变了，裁完的位图高度差 1px，版面上整段内容跟着挪 1px
 *   （65 条里 45 条指纹变了），还有一条被缩放差了 7%。
 *
 * 「渲染结果不许变」是硬要求，性能是软要求，所以这两处都保持原样，
 * 并由本测试守住。
 */
class MathRenderViewportTest {

    private val rendererSource: String by lazy {
        File("src/main/java/com/mistakebook/math/MathRenderer.kt").readText()
    }

    private val mathHtml: String by lazy {
        File("src/main/assets/katex/math.html").readText()
    }

    private fun intConst(name: String): Int =
        Regex("""const val $name\s*=\s*(\d+)""").find(rendererSource)?.groupValues?.get(1)?.toInt()
            ?: error("找不到常量 $name")

    @Test
    fun `视口宽度必须容得下最宽公式`() {
        val viewport = intConst("VIEWPORT_WIDTH")
        val maxDevicePx = intConst("MAX_BITMAP_EDGE") - 32
        // dpr 上限按 4 算（1440p 高密度机）：内容右边缘 = maxDevicePx + 8 * dpr
        val widestContent = maxDevicePx + 8 * 4
        assertTrue(
            "视口宽度 $viewport 必须 >= 内容最右边缘 $widestContent，否则公式右侧会被裁掉",
            viewport >= widestContent
        )
    }

    @Test
    fun `视口宽度必须大于排版上限否则 limit 会变小导致公式被缩小`() {
        val viewport = intConst("VIEWPORT_WIDTH")
        val maxDevicePx = intConst("MAX_BITMAP_EDGE") - 32
        assertTrue(
            "视口宽度 $viewport 必须 >= maxDevicePx $maxDevicePx，" +
                "否则 innerWidth 会小于 limit，公式排版结果就变了",
            viewport >= maxDevicePx
        )
    }

    @Test
    fun `长卷宽度必须保持按宽度上限开`() {
        assertTrue(
            "renderBatch 的长卷宽度必须按宽度上限开：改成内容右边缘会改掉像素",
            mathHtml.contains("w: Math.max(1, Math.ceil(limit * dpr))")
        )
    }

    @Test
    fun `批的组成必须按调用方分批不能跨调用方合并`() {
        assertTrue(
            "必须按调用方自己的 pending 分批",
            rendererSource.contains("splitPending(pending.map { it.first }, BATCH_LIMIT)")
        )
        assertTrue(
            "不能引入跨调用方的请求合并调度器：同批公式换了会改掉渲染结果",
            !rendererSource.contains("MathRenderCoordinator")
        )
    }

    @Test
    fun `视口宽度不得改小否则公式会被缩小`() {
        // 长卷里每个公式的外框是 shrink-to-fit 的结果，会被视口宽度卡住：
        // 视口一窄，外框可能被压到可用宽度，math.html 的 transform 分支
        // 就会把公式整体缩放。实测 3200 → 2176 后同一条公式被画小 15%~50%，
        // 而 JS 量到的外框一模一样——这是「渲染结果不许变」的红线。
        assertTrue(
            "视口宽度必须保持 v0.0.160 的 3200（改小会改掉公式大小）",
            intConst("VIEWPORT_WIDTH") == 3200
        )
    }
}

