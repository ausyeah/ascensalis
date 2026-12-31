package com.mistakebook.pipeline

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 识别 / 变式提示词的学科取值范围（v0.0.161）。
 *
 * 原来识别提示词把学科锁死成「数学 / 通信原理 / 其他」三选一，
 * 于是非这三个学科的题（英语、政治、物理……）一律被标成「其他」，
 * 通用性直接归零。现在放开成：用户指定的优先，否则输出最贴切的通用学科名，
 * 允许英文或任何其他学科名。
 *
 * 但**只放开取值范围**：题干里的学科信息仍然要被识别并写进 subject 字段，
 * 这条行为不能因为放开枚举而丢掉。
 */
class SubjectPromptContractTest {

    private fun allPrompts(): Map<String, String> = mapOf(
        "SYSTEM_PROMPT" to PromptTemplates.SYSTEM_PROMPT,
        "TITLE_AND_ANALYSIS_APPENDIX" to PromptTemplates.TITLE_AND_ANALYSIS_APPENDIX,
        "systemPrompt()" to PromptTemplates.systemPrompt(multiQuestion = true, attachImage = true),
        "visionSystemPrompt()" to PromptTemplates.visionSystemPrompt(),
        "VariantPrompts.system()" to VariantPrompts.system()
    )

    @Test
    fun `提示词不再出现固定三选一`() {
        allPrompts().forEach { (name, prompt) ->
            assertFalse(
                "$name 不得再把学科锁死为「数学 / 通信原理 / 其他」",
                prompt.contains("通信原理")
            )
            assertFalse(
                "$name 不得再用竖线枚举学科",
                prompt.contains("数学|")
            )
            assertFalse(
                "$name 不得再用竖线枚举学科（变式题旧枚举）",
                prompt.contains("数学|物理")
            )
        }
    }

    @Test
    fun `提示词明确要求用通用学科名并允许英文`() {
        val appendix = PromptTemplates.TITLE_AND_ANALYSIS_APPENDIX
        assertTrue("必须说明学科可以填通用名", appendix.contains("通用学科名"))
        assertTrue("必须允许英文或其他学科名", appendix.contains("允许英文"))
        assertTrue("必须保留「判断不出填其他」的兜底", appendix.contains("其他"))
        assertTrue("必须保留用户指定的学科优先", appendix.contains("用户"))

        val variant = VariantPrompts.system()
        assertTrue("变式题必须与原题保持同一学科", variant.contains("同一个学科"))
        assertTrue("变式题也要允许通用学科名", variant.contains("通用学科名"))
    }

    @Test
    fun `仍然要求把题干里的学科识别并写进 subject`() {
        val system = PromptTemplates.SYSTEM_PROMPT
        assertTrue("JSON 结构里必须保留 subject 字段", system.contains("\"subject\""))
        assertTrue("必须说明 subject 取题目实际所属学科", system.contains("题目所属的学科名"))
        // 看图路线共用同一套规则，subject 字段不能因为换输入而丢
        assertTrue(PromptTemplates.VISION_SYSTEM_PROMPT.contains("\"subject\""))
    }
}
