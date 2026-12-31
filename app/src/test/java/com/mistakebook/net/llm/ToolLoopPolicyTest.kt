package com.mistakebook.net.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 单轮工具调用的去重与上限策略。 */
class ToolLoopPolicyTest {

    @Test
    fun `相同 name 和 arguments 的重复调用只保留第一次`() {
        val calls = listOf(
            call(0, "plot_function", """{"expressions":["x^2"]}"""),
            call(1, "plot_function", """{"expressions":["x^2"]}"""),
            call(2, "web_search", """{"query":"二次函数"}"""),
            call(3, "web_search", """{"query":"二次函数"}"""),
            call(4, "web_search", """{"query":"三次函数"}""")
        )

        val selected = ToolLoopPolicy.selectToolCalls(calls)

        assertEquals(listOf(0, 2, 4), selected.map { it.index })
    }

    @Test
    fun `单轮工具调用总数有硬上限`() {
        val calls = (0 until 20).map { index ->
            call(index, "web_search", """{"query":"q$index"}""")
        }

        val selected = ToolLoopPolicy.selectToolCalls(calls)

        assertEquals(ToolLoopPolicy.MAX_TOOL_CALLS_PER_ROUND, selected.size)
        assertEquals((0 until 8).toList(), selected.map { it.index })
    }

    @Test
    fun `plot_function 每轮最多四次`() {
        val calls = (0 until 6).map { index ->
            call(index, "plot_function", """{"expressions":["x^$index"]}""")
        }

        val selected = ToolLoopPolicy.selectToolCalls(calls)

        assertEquals(4, selected.count { it.name == "plot_function" })
        assertEquals(listOf(0, 1, 2, 3), selected.map { it.index })
    }

    @Test
    fun `非绘图工具不受绘图次数限制影响`() {
        val calls = listOf(
            call(0, "plot_function", "{}"),
            call(1, "plot_function", "{\"a\":1}"),
            call(2, "plot_function", "{\"a\":2}"),
            call(3, "plot_function", "{\"a\":3}"),
            call(4, "plot_function", "{\"a\":4}"),
            call(5, "calculator", "{\"expression\":\"1+1\"}")
        )

        val selected = ToolLoopPolicy.selectToolCalls(calls)

        assertEquals(4, selected.count { it.name == "plot_function" })
        assertTrue(selected.any { it.name == "calculator" })
        assertEquals(5, selected.size)
    }

    @Test
    fun `空列表返回空列表`() {
        assertTrue(ToolLoopPolicy.selectToolCalls(emptyList()).isEmpty())
    }

    private fun call(index: Int, name: String, arguments: String) = AccumulatedToolCall(
        index = index,
        id = "call_$index",
        name = name,
        arguments = arguments
    )
}
