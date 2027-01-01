package com.mistakebook.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 历史对话抽屉宽度 = 屏幕宽度的 2/3（v0.0.163 用户反馈）。
 *
 * 旧版用 Material3 ModalDrawerSheet 默认 360dp 宽，在 400dp 宽的手机上
 * 几乎吃满屏幕；现在按实际屏宽算 2/3，右侧留出约 1/3 对话区与遮罩。
 */
class ChatDrawerWidthTest {

    private val screen = readSource("src/main/java/com/mistakebook/ui/chat/ChatScreen.kt")

    @Test
    fun `抽屉宽度为屏幕宽度的三分之二`() {
        assertEquals(240, chatDrawerWidthDp(360))
        assertEquals(274, chatDrawerWidthDp(411))
        assertEquals(533, chatDrawerWidthDp(800))
        // 四舍五入前取整：无论如何右侧都还能看到约 1/3 的对话区
        listOf(320, 360, 393, 411, 480, 800, 1080).forEach { width ->
            val drawer = chatDrawerWidthDp(width)
            assertTrue("屏宽 $width 下抽屉不能吃满屏", drawer < width)
            assertTrue("屏宽 $width 下抽屉应约为 2/3（实际 $drawer）", drawer in (width * 2 / 3 - 1)..(width * 2 / 3))
        }
    }

    @Test
    fun `对话页按 LocalConfiguration 屏宽写给 ModalDrawerSheet`() {
        assertTrue(
            "必须按实际屏幕宽度计算抽屉宽度",
            screen.contains("LocalConfiguration.current.screenWidthDp")
        )
        assertTrue(
            "ModalDrawerSheet 必须显式限制宽度，不能再吃 Material 默认 360dp",
            screen.contains("ModalDrawerSheet(modifier = Modifier.width(drawerWidth))")
        )
    }

    @Test
    fun `抽屉内点选历史会话先合上抽屉`() {
        val sheet = readSource("src/main/java/com/mistakebook/ui/chat/ChatHistorySheet.kt")
        val onOpen = sheet.substringAfter("onOpen = {").substringBefore("},")
        assertTrue("点历史会话要先关闭抽屉", onOpen.contains("drawerState.close()"))
        assertTrue("随后才导航到选中会话", onOpen.contains("onOpenSession(item.session.id, item.session.questionId)"))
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
