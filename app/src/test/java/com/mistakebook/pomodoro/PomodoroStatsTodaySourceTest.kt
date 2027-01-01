package com.mistakebook.pomodoro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 番茄钟统计页「今天」的取数来源契约。
 *
 * 背景：统计页的近 7 天柱状图带星期标签，标签按「今天」倒推 6 天得出。
 * 以前 UI 自己调 `LocalDate.now()`，于是
 * 1. 同一次渲染里三处各取一次日期，跨零点会算出三个不同的「今天」；
 * 2. Paparazzi 基准图烤的是运行当天的星期，**每过一天就必然对不上**，
 *    `verifyPaparazziDebug` 长期是红的（一条永远修不好的视觉回归）。
 *
 * 现在「今天」由 `PomodoroStats.Snapshot` 带出来、经 `PomodoroUiState.today`
 * 注入 UI，UI 只读状态。
 */
class PomodoroStatsTodaySourceTest {

    private fun readSource(path: String): String {
        val file = File("src/main/java/com/mistakebook/pomodoro/$path")
        assertTrue("找不到源文件：${file.absolutePath}", file.exists())
        return file.readText()
    }

    /**
     * 去掉注释（行注释与块注释）：契约只关心**代码**里还有没有
     * `LocalDate.now()`，注释里为了说明问题而写的字样不算。
     */
    private fun String.codeOnly(): String {
        var inBlockComment = false
        return lineSequence()
            .map { raw ->
                var line = raw
                if (inBlockComment) {
                    val end = line.indexOf("*/")
                    if (end < 0) return@map ""
                    line = line.substring(end + 2)
                    inBlockComment = false
                }
                val blockStart = line.indexOf("/*")
                if (blockStart >= 0) {
                    val blockEnd = line.indexOf("*/", blockStart + 2)
                    if (blockEnd < 0) {
                        inBlockComment = true
                        line = line.substring(0, blockStart)
                    } else {
                        line = line.substring(0, blockStart) + line.substring(blockEnd + 2)
                    }
                }
                line.substringBefore("//")
            }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    @Test
    fun `统计页 UI 不再自己取系统日期`() {
        val source = readSource("PomodoroStatsTab.kt")
        // 整个文件里都不该再有 LocalDate.now()：三处都改成读 state.today。
        assertFalse(
            "统计页 UI 不得直接调用 LocalDate.now()（应读 state.today）",
            source.codeOnly().contains("LocalDate.now()")
        )
    }

    @Test
    fun `星期标签与选中读数都用注入的今天`() {
        val source = readSource("PomodoroStatsTab.kt")
        assertTrue(
            "近 7 天柱状图必须接收注入的 today",
            source.contains("private fun Last7Bars(values: List<Long>, today: String)")
        )
        assertTrue(
            "调用处必须把 state.today 传进去",
            source.contains("Last7Bars(values = state.last7, today = state.today)")
        )
        assertTrue(
            "单日翻页的「后一天」边界必须用 state.today",
            source.contains("nextEnabled = state.singleDay < state.today")
        )
    }

    @Test
    fun `快照与状态都带 today 字段`() {
        val stats = readSource("stats/PomodoroStats.kt")
        assertTrue("Snapshot 必须带 today 字段", stats.contains("val today: String = \"\""))
        assertTrue(
            "快照生成时必须写入当天的日期",
            stats.contains("today = today.toString()")
        )

        val viewModel = readSource("PomodoroViewModel.kt")
        assertTrue("UiState 必须带 today 字段", viewModel.contains("val today: String = \"\""))
        assertTrue(
            "UiState 的 today 必须来自快照",
            viewModel.contains("today = snapshot.today")
        )
    }

    @Test
    fun `视觉基线用固定日期而不是当天`() {
        val test = File("src/test/java/com/mistakebook/ui/UiScreenshotTest.kt")
        assertTrue(test.exists())
        val source = test.readText()
        assertTrue(
            "基准图必须用固定的「今天」常量",
            source.contains("POMODORO_STATS_FIXED_TODAY")
        )
        assertFalse(
            "基准图不得再用 LocalDate.now()（否则每过一天必然对不上）",
            source.codeOnly().contains("LocalDate.now()")
        )
    }
}
