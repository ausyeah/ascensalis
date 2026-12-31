package com.mistakebook.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 会话顶栏两枚图标的风格一致性（v0.0.160）。
 *
 * 用户要求：右上角「临时对话」换成虚线对话气泡，并且与左侧菜单钮
 * 保持同一套线描语言。这里钉死：
 * - 两枚都来自自绘 drawable，同线宽（6）、同 tint（onSurface）、同 24dp；
 * - 临时对话图标必须是「虚线」：多段 path，不是一条连续轮廓；
 * - 顶栏与临时对话横幅共用同一枚图标。
 */
class ChatTopBarIconStyleTest {

    private val screen = readSource("src/main/java/com/mistakebook/ui/chat/ChatScreen.kt")
    private val sidebar = readSource("src/main/res/drawable/ic_chat_sidebar.xml")
    private val tempChat = readSource("src/main/res/drawable/ic_temp_chat_bubble.xml")

    /** 顶栏那段（navigationIcon 到 snackbarHost）。 */
    private val topBar: String = screen
        .substringAfter("navigationIcon = {")
        .substringBefore("snackbarHost = {")

    @Test
    fun `两枚图标都来自自绘 drawable，不混用 Material 字形`() {
        assertTrue(
            "左边必须是自绘侧栏图标",
            topBar.contains("painterResource(R.drawable.ic_chat_sidebar)")
        )
        assertTrue(
            "右边必须是自绘「虚线对话气泡」",
            topBar.contains("painterResource(R.drawable.ic_temp_chat_bubble)")
        )
        assertTrue("旧的新对话图标不该再出现在顶栏", !topBar.contains("ic_new_chat"))
        assertTrue(
            "顶栏不许再出现 Material 内置图标字形（实心/描边混用就是风格不一致的来源）",
            !topBar.contains("Icons.Default.") &&
                !topBar.contains("Icons.Filled.") &&
                !topBar.contains("Icons.AutoMirrored.")
        )
    }

    @Test
    fun `两枚图标线宽完全一致`() {
        val sidebarWidths = Regex("""android:strokeWidth="([0-9.]+)"""").findAll(sidebar)
            .map { it.groupValues[1] }.toSet()
        val tempWidths = Regex("""android:strokeWidth="([0-9.]+)"""").findAll(tempChat)
            .map { it.groupValues[1] }.toSet()
        assertEquals("侧栏图标内部线宽要统一", 1, sidebarWidths.size)
        assertEquals("临时对话图标内部线宽要统一", 1, tempWidths.size)
        assertEquals(
            "两枚图标的线宽必须一致，否则并排还是粗细不一",
            sidebarWidths.first(),
            tempWidths.first()
        )
        assertEquals("口径固定为 6（48 视口 → 24dp 下 3dp 粗线）", "6", sidebarWidths.first())
    }

    @Test
    fun `两枚图标同色同尺寸`() {
        val sizeCount = Regex("""modifier = Modifier\.size\(24\.dp\)""").findAll(topBar).count()
        assertEquals("两枚图标都要 24dp", 2, sizeCount)
        val tintCount = Regex("""tint = MaterialTheme\.colorScheme\.onSurface,""")
            .findAll(topBar).count()
        assertEquals(
            "两枚图标必须同 tint——一边默认一边灰一档也是「风格不一致」",
            2,
            tintCount
        )
        assertTrue("不许再给某一边单独降对比度", !topBar.contains("onSurfaceVariant"))
    }

    @Test
    fun `临时对话图标是虚线气泡而不是连续轮廓`() {
        val pathData = Regex("""android:pathData="([^"]+)"""").findAll(tempChat)
            .map { it.groupValues[1] }.toList()
        assertTrue("虚线必须由多段 path 组成，实际 ${pathData.size} 段", pathData.size >= 4)
        val segments = pathData.sumOf { Regex("""[MLAQ]""").findAll(it).count() }
        assertTrue("虚线气泡应有足够多的短线段，实际 $segments 个绘制指令", segments >= 10)
        assertTrue(
            "必须有对话气泡的尾巴",
            pathData.any { it.contains("L10,40") }
        )
        // 描边 6 + 圆头两端各外扩 3：段间距离必须大于 6，否则视觉上还是实线。
        // 这里钉住「真的留了可见空隙」，避免只拆 path 不拆视觉。
        val horizontalSegments = pathData
            .flatMap { Regex("""M(\d+),9 L(\d+),9""").findAll(it).toList() }
            .map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        assertTrue("上边至少两段", horizontalSegments.size >= 2)
        horizontalSegments.zipWithNext().forEach { (a, b) ->
            assertTrue(
                "上边虚线间隙必须 > 6 视口单位（实际 ${b.first - a.second}），" +
                    "否则圆头把缝糊死",
                b.first - a.second > 6
            )
        }
        assertTrue(
            "上边虚线之间的空白要够宽",
            pathData.any { it.contains("M35,9 L40,9") }
        )
    }

    @Test
    fun `临时对话横幅也用同一枚虚线气泡`() {
        val banner = screen.substringAfter("TemporaryChatBanner")
        assertTrue(
            "横幅必须使用虚线对话气泡",
            banner.contains("R.drawable.ic_temp_chat_bubble")
        )
        assertTrue("横幅里不该再出现旧图标", !banner.contains("ic_new_chat"))
    }

    private fun readSource(path: String): String {
        val candidates = listOf(
            File(path),
            File("../$path"),
            File(path.removePrefix("app/")),
            File("../" + path.removePrefix("app/"))
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: throw IllegalArgumentException("Cannot find file: $path among $candidates")
        return file.readText()
    }
}
