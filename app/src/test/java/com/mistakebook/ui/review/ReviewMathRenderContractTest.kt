package com.mistakebook.ui.review

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 复习页「滚动时不抢主线程」的契约。
 *
 * ## 背景
 *
 * 公式渲染是「WebView 往返 + 等帧 + 长卷软件光栅化」，整段跑在主线程上。
 * 滚动期间做这件事，掉帧就是用户报的「复习的时候渲染 latex 卡卡的」。
 *
 * 契约有三条，缺一条就退化：
 *
 * 1. 滚动状态必须传进 [com.mistakebook.ui.common.RichText]；
 * 2. RichText 必须真的**等**滚动停下来，而不是照常发起渲染；
 * 3. 暂缓只推迟渲染，**不许**把公式降级成源码或静态图占位——
 *    最终必须是渲染好的真公式。
 */
class ReviewMathRenderContractTest {

    private val reviewSource: String by lazy {
        File("src/main/java/com/mistakebook/ui/review/ReviewScreen.kt").readText()
    }

    private val richTextSource: String by lazy {
        File("src/main/java/com/mistakebook/ui/common/RichText.kt").readText()
    }

    @Test
    fun `复习页必须监听滚动状态`() {
        assertTrue(
            "复习页必须用 LazyListState.isScrollInProgress 判断滚动中",
            reviewSource.contains("listState.isScrollInProgress")
        )
    }

    @Test
    fun `复习页必须把滚动状态传给 RichText`() {
        assertTrue(
            "RichText 调用必须传 renderDeferred = scrolling",
            reviewSource.contains("renderDeferred = scrolling")
        )
    }

    @Test
    fun `RichText 必须提供暂缓渲染的开关`() {
        assertTrue(
            "RichText 必须有 renderDeferred 参数",
            richTextSource.contains("renderDeferred: Boolean = false")
        )
    }

    @Test
    fun `暂缓期间必须等待而不是照常渲染`() {
        assertTrue(
            "渲染循环必须先判断暂缓开关",
            richTextSource.contains("if (deferRender.value) {")
        )
        assertTrue(
            "暂缓时必须等开关复位（滚动停下）",
            richTextSource.contains("deferRender.first { !it }")
        )
    }

    @Test
    fun `暂缓不得把公式降级成源码或静态图`() {
        // 暂缓分支只能重算待渲染队列，不能插入任何「显示源码 / 显示占位图」的逻辑。
        val deferBlock = richTextSource.substringAfter("if (deferRender.value) {")
            .substringBefore("val result = mathRenderer.renderAll(pending)")
        assertTrue(
            "暂缓分支只允许重算待渲染队列",
            deferBlock.contains("mathPendingOf") && !deferBlock.contains("Text(")
        )
    }

    @Test
    fun `复习页必须预热 KaTeX 页面`() {
        assertTrue(
            "复习页进入时应预热 KaTeX 页面（冷启动加载页面+字体要 2 秒多）",
            reviewSource.contains("mathRenderer.prewarm()")
        )
    }

    @Test
    fun `暂缓开关必须按块记不能按渲染器共享`() {
        // 同一个 MathRenderer 被复习页的题干/选项/答案/解析与聊天气泡共用，
        // 而「暂缓与否」是每块自己的。按 mathRenderer 记的话，
        // 聊天里任意一个气泡重组一次就把共享开关拨回 false，
        // 复习页滚动中的公式照样被渲染——暂缓形同虚设。
        assertTrue(
            "deferRender 必须按本块 remember",
            richTextSource.contains("val deferRender = remember { MutableStateFlow(false) }")
        )
        assertTrue(
            "不能按 mathRenderer 共享暂缓开关",
            !richTextSource.contains("remember(mathRenderer) { MutableStateFlow(false) }")
        )
    }
}

