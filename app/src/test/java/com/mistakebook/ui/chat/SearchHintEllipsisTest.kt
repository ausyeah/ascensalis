package com.mistakebook.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 搜索框省略号文案（v0.0.163 用户要求）：
 * 省略号统一为六个点的「……」（两个 U+2026 连续字符），不是三个点 `...`。
 *
 * 现有带省略号的搜索框文案在资料库搜索提示与词库检索 placeholder；
 * 只改文案本身，不改任何搜索框布局/字号/颜色/内边距。
 */
class SearchHintEllipsisTest {

    private val strings = readSource("src/main/res/values/strings.xml")

    private fun valueOf(name: String): String? {
        val match = Regex("""<string name="$name">([^<]*)</string>""").find(strings) ?: return null
        return match.groupValues[1]
    }

    @Test
    fun `搜索框省略号是六个点的两个 U+2026`() {
        listOf("wordbook_library_search_hint", "library_search_hint").forEach { name ->
            val text = valueOf(name)
            assertTrue("strings.xml 缺少 $name", text != null)
            assertTrue("$name 必须以六个点的「……」结尾，实际：$text", text!!.endsWith("\u2026\u2026"))
            assertFalse("$name 不能写成三个点 ...", text.contains("..."))
            assertFalse(
                "$name 不能只留单个 …（三个点）",
                text.endsWith("\u2026") && !text.endsWith("\u2026\u2026")
            )
        }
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
