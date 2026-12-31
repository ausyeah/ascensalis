package com.mistakebook.pomodoro

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 时长轮盘的初值定位（v0.0.161）。
 *
 * ## 这个缺陷是怎么来的
 *
 * `rememberLazyListState(initialFirstVisibleItemIndex = k)` 把第 k 项放在
 * **视口顶部**（滚动偏移 0 = 该项顶边贴着视口顶边），而轮盘的「选中值」
 * 取的是**离中线最近**的那一项。48dp 一格、180dp 视口，中线正好落在
 * 第二格，于是初值 = k + 1：打开轮盘就凭空多一格，0 小时 50 分变
 * 1 小时 51 分，小时与分钟同时 +1。
 *
 * ## 这里钉死的是什么
 *
 * 用与 LazyList 相同的放置模型（「目标项落在 y = -初始滚动偏移」）把
 * 初值位置复现出来，断言：初值定位后，离中线最近的那一项就是目标值本身。
 * 另附一条「旧行为」的反向断言，把「+1」这个具体症状钉在测试里，
 * 免得有人日后把偏移改回去却以为没事。
 */
class DurationWheelMathTest {

    private val density = Density(2f)
    private val viewportPx = with(density) { DurationWheelMath.VIEWPORT_HEIGHT_DP.dp.roundToPx() }
    private val itemPx = with(density) { DurationWheelMath.ITEM_HEIGHT_DP.dp.roundToPx() }
    private val centerOffsetPx = DurationWheelMath.centerOffsetPx(density)

    /** 与 LazyList 一致的放置模型：目标项落在 y = -初始滚动偏移。 */
    private fun layoutAround(
        targetIndex: Int,
        targetOffsetPx: Int,
        around: Int = 2
    ): List<DurationWheelMath.WheelItem> =
        (-around..around).map { step ->
            DurationWheelMath.WheelItem(
                index = targetIndex + step,
                offset = targetOffsetPx + step * itemPx,
                size = itemPx
            )
        }

    private fun centeredValue(items: List<DurationWheelMath.WheelItem>, realCount: Int): Int {
        val center = viewportPx / 2
        val index = DurationWheelMath.centeredIndex(items, center)
        return DurationWheelMath.valueForIndex(index, realCount)
    }

    @Test
    fun `初值定位后居中项就是目标值本身`() {
        listOf(50, 45, 0, 59, 111, 59).forEach { minutes ->
            val hour = minutes / 60
            val minute = minutes % 60

            val hourItems = layoutAround(
                targetIndex = DurationWheelMath.indexForValue(hour, 13),
                targetOffsetPx = -DurationWheelMath.initialScrollOffsetPx(centerOffsetPx)
            )
            val minuteItems = layoutAround(
                targetIndex = DurationWheelMath.indexForValue(minute, 60),
                targetOffsetPx = -DurationWheelMath.initialScrollOffsetPx(centerOffsetPx)
            )

            assertEquals("小时列初值错位：$minutes", hour, centeredValue(hourItems, 13))
            assertEquals("分钟列初值错位：$minutes", minute, centeredValue(minuteItems, 60))
        }
    }

    @Test
    fun `旧行为（初始滚动偏移为 0）会把两列同时推高一格`() {
        // 复现修复前的症状：目标项贴在视口顶边，中线最近的是它的下一格。
        val items = layoutAround(
            targetIndex = DurationWheelMath.indexForValue(50, 60),
            targetOffsetPx = 0
        )
        assertEquals(51, centeredValue(items, 60))
    }

    @Test
    fun `初始滚动偏移为负且等于视口与格高之差的一半`() {
        val offset = DurationWheelMath.initialScrollOffsetPx(centerOffsetPx)
        assertTrue("初始偏移必须为负（内容整体下移，目标项才落在中线）", offset < 0)
        assertEquals(-(viewportPx - itemPx) / 2, offset)
        assertEquals(centerOffsetPx, -offset)
    }

    @Test
    fun `下标与取值可往返`() {
        (0..12).forEach { value ->
            val index = DurationWheelMath.indexForValue(value, 13)
            assertEquals(value, DurationWheelMath.valueForIndex(index, 13))
        }
        (0..59).forEach { value ->
            val index = DurationWheelMath.indexForValue(value, 60)
            assertEquals(value, DurationWheelMath.valueForIndex(index, 60))
        }
    }

    @Test
    fun `下标落在重复段中间，两侧都留得出滚动空间`() {
        val hourIndex = DurationWheelMath.indexForValue(0, 13)
        val minuteIndex = DurationWheelMath.indexForValue(0, 60)
        // 负的初始滚动偏移要靠前面的项来「顶回来」，前面必须还有项。
        assertTrue(hourIndex >= 2)
        assertTrue(minuteIndex >= 2)
        assertEquals(DurationWheelMath.REPEAT / 2 * 13, hourIndex)
        assertEquals(DurationWheelMath.REPEAT / 2 * 60, minuteIndex)
    }

    @Test
    fun `越界的取值被夹到合法区间`() {
        assertEquals(12, DurationWheelMath.valueForIndex(DurationWheelMath.indexForValue(99, 13), 13))
        assertEquals(0, DurationWheelMath.valueForIndex(DurationWheelMath.indexForValue(-5, 13), 13))
    }
}
