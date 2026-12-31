package com.mistakebook.ui.chat

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 输入栏主按钮触控区契约（v0.0.160）。
 *
 * 用户要求视觉缩小、但可点击范围至少 48dp。Compose 里只有把
 * clickable 挂在 48dp 外层容器上，触控目标才是真的 48dp；
 * 若 clickable 留在 36dp 的内层视觉按钮上，可点区会跟着缩水。
 * 这里用源码契约钉死这一结构，Paparazzi 再负责视觉目检。
 */
class ChatInputBarTouchTargetTest {

    private val source = readSource("src/main/java/com/mistakebook/ui/chat/ChatInputBar.kt")

    /** 主按钮实现段：从 primaryEnabled 到文件末尾（该段内含唯一的 36dp 视觉按钮）。 */
    private val segment: String = source
        .substringAfter("val primaryEnabled = chatPrimaryEnabled(")

    @Test
    fun `外层 48dp 容器才是真正的点击目标`() {
        assertTrue("主按钮实现段不应为空", segment.isNotBlank())
        assertTrue(
            "外层必须是 48dp 控制区（spacing.control）并直接挂 clickable",
            Regex(
                """.size\(spacing\.control\)\s*\.clip\(CircleShape\)\s*\.clickable\("""
            ).containsMatchIn(segment)
        )
        assertTrue(
            "clickable 必须声明 Button 角色，保证无障碍语义",
            segment.contains("role = Role.Button")
        )
        assertTrue(
            "旧的内层 FilledIconButton 不应再承担点击",
            !segment.contains("FilledIconButton")
        )
    }

    @Test
    fun `内层视觉圆底是 36dp 且图标 20dp`() {
        assertTrue(
            "视觉圆底必须是 36dp + 圆形背景",
            Regex(""".size\(36\.dp\)\s*\.background\(""").containsMatchIn(segment)
        )
        assertTrue(
            "图标视觉尺寸应为 20dp",
            Regex("""modifier = Modifier\.size\(20\.dp\)""").containsMatchIn(segment)
        )
        assertTrue(
            "禁用/可发送必须有明确的双色状态",
            segment.contains("MaterialTheme.colorScheme.primary") &&
                segment.contains("alpha = 0.12f") &&
                segment.contains("alpha = 0.38f")
        )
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
