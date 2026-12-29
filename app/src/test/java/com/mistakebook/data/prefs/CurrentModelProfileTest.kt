package com.mistakebook.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrentModelProfileTest {

    private fun profile(id: String, model: String, name: String = "") = LlmProfile(
        id = id,
        name = name,
        baseUrl = "https://api.example.com",
        apiKey = "sk-test",
        model = model
    )

    @Test
    fun `识别使用当前激活的大模型`() {
        val snapshot = SettingsSnapshot(
            llmProfiles = listOf(profile("c1", "deepseek-flash"), profile("c2", "qwen-vl-max")),
            activeProfileId = "c2"
        )
        assertEquals("qwen-vl-max", snapshot.activeProfile?.model)
        assertTrue(snapshot.llmConfigured)
    }

    @Test
    fun `激活配置不存在时回落到第一套大模型`() {
        val snapshot = SettingsSnapshot(
            llmProfiles = listOf(profile("c1", "deepseek-flash"), profile("c2", "custom")),
            activeProfileId = "gone"
        )
        assertEquals("deepseek-flash", snapshot.activeProfile?.model)
    }

    @Test
    fun `未配置大模型时没有激活模型且不可用`() {
        val snapshot = SettingsSnapshot()
        assertNull(snapshot.activeProfile)
        assertFalse(snapshot.llmConfigured)
    }

    @Test
    fun `不完整的大模型配置不算可用`() {
        val snapshot = SettingsSnapshot(
            llmProfiles = listOf(
                LlmProfile(id = "c1", baseUrl = "https://x", apiKey = "k", model = "")
            )
        )
        assertFalse(snapshot.llmConfigured)
    }

    @Test
    fun `用户填写的模型名保持原样`() {
        val snapshot = SettingsSnapshot(
            llmProfiles = listOf(profile("c1", "Pro/Qwen/Qwen2.5-VL-7B-Instruct"))
        )
        assertEquals("Pro/Qwen/Qwen2.5-VL-7B-Instruct", snapshot.activeProfile?.model)
    }
}
