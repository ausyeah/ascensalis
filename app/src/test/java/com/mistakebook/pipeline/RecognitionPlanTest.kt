package com.mistakebook.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动识别路线决策纯函数单测。
 *
 * 覆盖 [RecognitionPlan.decide] 全部分支矩阵，以及
 * [PromptTemplates.VISION_SYSTEM_PROMPT] 的替换正确性——
 * 后者防的是 SYSTEM_PROMPT_INPUT_DESCRIPTION 目标串漂移：
 * 一旦原文里那段话被改动而常量没同步，replaceFirst 会静默不替换，
 * 看图提示词就会残留「由 MinerU 提取的 Markdown」的误导描述。
 */
class RecognitionPlanTest {

    @Test
    fun `MinerU 与大模型都配置时先 MinerU 再整理原图`() {
        val plan = RecognitionPlan.decide(
            mineruConfigured = true,
            llmConfigured = true
        )
        assertTrue(plan is RecognitionPlan.Chain)
        assertEquals(
            listOf(
                RecognitionPlan.Route.MINERU,
                RecognitionPlan.Route.CURRENT_LLM
            ),
            (plan as RecognitionPlan.Chain).routes
        )
    }

    @Test
    fun `未配置 MinerU 时原图直送当前大模型`() {
        assertEquals(
            RecognitionPlan.LlmDirect,
            RecognitionPlan.decide(mineruConfigured = false, llmConfigured = true)
        )
    }

    @Test
    fun `只有 MinerU 时提示还需要大模型`() {
        val plan = RecognitionPlan.decide(mineruConfigured = true, llmConfigured = false)
        assertTrue(plan is RecognitionPlan.Unavailable)
        assertTrue((plan as RecognitionPlan.Unavailable).reason.contains("大模型"))
    }

    @Test
    fun `两项都未配置时给出明确提示`() {
        val plan = RecognitionPlan.decide(mineruConfigured = false, llmConfigured = false)
        assertTrue(plan is RecognitionPlan.Unavailable)
        assertTrue((plan as RecognitionPlan.Unavailable).reason.contains("MinerU"))
        assertTrue(plan.reason.contains("多模态大模型"))
    }

    // ---- PromptTemplates：看图系统提示词 ----

    @Test
    fun `VISION_SYSTEM_PROMPT 替换了输入来源描述`() {
        // 原文描述 MinerU 文本，看图路线不该残留。
        assertTrue(PromptTemplates.SYSTEM_PROMPT.contains("MinerU"))
        assertFalse(PromptTemplates.VISION_SYSTEM_PROMPT.contains("MinerU"))
        // 换成看原图的描述。
        assertTrue(PromptTemplates.VISION_SYSTEM_PROMPT.contains("照片"))
        assertNotEquals(PromptTemplates.SYSTEM_PROMPT, PromptTemplates.VISION_SYSTEM_PROMPT)
    }

    @Test
    fun `VISION_SYSTEM_PROMPT 保留同一套硬性规则与 JSON 结构`() {
        // 两条路线共用规则：只换输入描述，规则集一字不差。
        // 用 JSON 结构里的关键字段与硬性规则编号做锚点。
        for (anchor in listOf("stem", "image_refs", "uncertain", "knowledge_points", "error_reason_guess")) {
            assertTrue(PromptTemplates.SYSTEM_PROMPT.contains(anchor))
            assertTrue(PromptTemplates.VISION_SYSTEM_PROMPT.contains(anchor))
        }
        // 规则条数一致（替换只动开头一段，不动正文）。
        val ruleCount = PromptTemplates.SYSTEM_PROMPT.lines().count { it.trimStart().firstOrNull()?.isDigit() == true }
        val visionRuleCount = PromptTemplates.VISION_SYSTEM_PROMPT.lines().count { it.trimStart().firstOrNull()?.isDigit() == true }
        assertEquals(ruleCount, visionRuleCount)
    }

    @Test
    fun `visionSystemPrompt 追加多题 LaTeX 标题三套附录`() {
        val prompt = PromptTemplates.visionSystemPrompt()
        assertTrue(prompt.startsWith(PromptTemplates.VISION_SYSTEM_PROMPT))
        assertTrue(prompt.contains(PromptTemplates.MULTI_QUESTION_APPENDIX))
        assertTrue(prompt.contains(PromptTemplates.LATEX_FORMAT_APPENDIX))
        assertTrue(prompt.contains(PromptTemplates.TITLE_AND_ANALYSIS_APPENDIX))
    }

    @Test
    fun `visionUserPrompt 交代手写痕迹不进题干且缺图给空数组`() {
        val prompt = PromptTemplates.visionUserPrompt()
        assertTrue(prompt.contains("image_refs"))
        assertTrue(prompt.contains("uncertain"))
        assertTrue(prompt.contains("手写"))
    }
}
