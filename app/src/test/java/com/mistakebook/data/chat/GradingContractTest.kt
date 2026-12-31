package com.mistakebook.data.chat

import com.mistakebook.domain.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 题目批改（含作文）的最终 system 上下文契约。
 *
 * 这里不再只断言两段提示词源文本，而是走生产代码同一套纯函数：
 * [ChatSystemContext.build] → [ChatContextAssembler.assemble]，
 * 直接检查**真正发给模型的那条 system 消息**只有一套批改规则，
 * 且作文评分要求（总分 / 小分 / 扣分依据 / 改进建议）没有丢失。
 */
class GradingContractTest {

    @Test
    fun `最终 system 上下文只包含一套批改规则`() {
        val finalSystem = assembledSystemText()

        assertEquals(
            "同一请求只允许出现一次题目批改模式指令",
            1,
            Regex("【题目批改模式】").findAll(finalSystem).count()
        )
        assertFalse(
            "旧的手写过程批改指令不得再拼进最终上下文",
            finalSystem.contains("【解题过程批改模式】")
        )
        assertFalse(
            "旧的强制四段结构不得再出现",
            finalSystem.contains("首个错误步骤")
        )
    }

    @Test
    fun `作文评分要求出现在最终 system 上下文`() {
        val finalSystem = assembledSystemText()

        assertTrue("必须包含作文分支", finalSystem.contains("英语作文"))
        assertTrue(
            "必须按用户提供的题目要求逐条核对",
            finalSystem.contains("必须按用户提供的题目要求逐条核对")
        )
        assertTrue("必须要求总分", finalSystem.contains("总分"))
        assertTrue("必须要求三维小分", finalSystem.contains("内容、语言、结构三维小分"))
        assertTrue("必须要求扣分依据", finalSystem.contains("扣分依据"))
        assertTrue("必须要求改进建议", finalSystem.contains("改进建议"))
        listOf("中考", "高考", "考研", "读后续写").forEach { stage ->
            assertTrue("作文评分学段缺失：$stage", finalSystem.contains(stage))
        }
    }

    @Test
    fun `普通题目批改规则也在同一份最终指令里`() {
        val finalSystem = assembledSystemText()
        assertTrue(finalSystem.contains("一、普通题目"))
        assertTrue(finalSystem.contains("步骤判定"))
        assertTrue(finalSystem.contains("正确解法"))
    }

    @Test
    fun `普通对话不注入任何批改内容`() {
        val plain = ChatSystemContext.build(
            memoryBlock = "",
            questionContext = "以下是用户正在复习的一道错题：\n【题干】1+1=?",
            toolInstruction = "",
            extraContext = ""
        )
        assertFalse(plain.contains("批改模式"))
        assertFalse(plain.contains("总分"))
        assertFalse(plain.contains("扣分依据"))
    }

    @Test
    fun `构建最终上下文的路径不再接受旧批改指令参数`() {
        val repo = readSource("ChatRepository.kt", "src/main/java/com/mistakebook/data/repos/ChatRepository.kt")
        val vm = readSource("ChatViewModel.kt", "src/main/java/com/mistakebook/ui/chat/ChatViewModel.kt")
        val prompts = readSource("ChatPrompts.kt", "src/main/java/com/mistakebook/data/chat/ChatPrompts.kt")

        assertFalse("ChatRepository 不得再有 gradingInstruction 参数", repo.contains("gradingInstruction"))
        assertFalse("ChatViewModel 不得再引用旧批改常量", vm.contains("GRADING_INSTRUCTION"))
        assertFalse("ChatPrompts 不得再定义旧批改提示词", prompts.contains("GRADING_INSTRUCTION"))
        assertTrue(
            "ChatRepository 必须通过纯函数拼接最终 system 上下文",
            repo.contains("ChatSystemContext.build(")
        )
    }

    @Test
    fun `题目批改入口的指令源文本包含评分要求`() {
        val g = ChatToolPrompts.GRADE
        assertTrue(g.contains("英语作文"))
        assertTrue(g.contains("必须按用户提供的题目要求逐条核对"))
        assertTrue(g.contains("总分"))
        assertTrue(g.contains("扣分依据"))
        assertTrue(g.contains("改进建议"))
        listOf("中考", "高考", "考研", "读后续写").forEach { stage ->
            assertTrue("作文评分学段缺失：$stage", g.contains(stage))
        }
    }

    private fun assembledSystemText(): String {
        val questionContext = ChatSystemContext.build(
            memoryBlock = "",
            questionContext = "以下是用户正在复习的一道错题：\n【题干】阅读下面的材料，按要求写一篇英语作文。",
            // 生产路径：题目批改入口把 ChatToolPrompts.GRADE 作为 injected SYSTEM 消息落库，
            // buildContext 再取出来拼进 system。
            toolInstruction = ChatToolPrompts.GRADE,
            extraContext = ""
        )
        val context = ChatContextAssembler.assemble(
            systemPrompt = ChatPrompts.SYSTEM,
            questionContext = questionContext,
            history = emptyList(),
            pendingText = "请批改这篇作文"
        )
        return context.messages
            .filter { it.role == ChatRole.SYSTEM }
            .joinToString("\n\n") { it.text }
    }

    private fun readSource(name: String, vararg paths: String): String {
        val candidates = paths.toList() +
            paths.map { "app/$it" } +
            paths.map { "../$it" }
        val file = candidates.map(::File).firstOrNull { it.exists() }
            ?: error("找不到 $name，已尝试：${candidates.map { it }}")
        return file.readText()
    }
}
