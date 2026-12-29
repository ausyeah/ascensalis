package com.mistakebook.ui.onboarding

import com.mistakebook.data.prefs.LlmKeyEntry
import com.mistakebook.data.prefs.LlmProfile
import com.mistakebook.data.prefs.OcrProfile
import com.mistakebook.data.prefs.SettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupConfigurationTest {

    private val mineru = OcrProfile.defaultMineru("fake-mineru-key")
    private val deepseek = LlmProfile(
        id = "active-llm",
        name = "现有渠道",
        baseUrl = "https://llm.example/v1",
        apiKey = "fake-existing-llm-key",
        model = "existing-model",
        note = "保留备注",
        models = listOf("extra-model"),
        extraKeys = listOf(LlmKeyEntry(id = "extra", key = "fake-extra-key")),
        modelKeys = mapOf("extra-model" to "extra"),
        modelKeyChain = mapOf("extra-model" to listOf("extra")),
        supportsVision = false
    )

    @Test
    fun `配置完成只要求可用的大模型`() {
        val empty = SettingsSnapshot()
        val ocrOnly = empty.copy(ocrProfiles = listOf(mineru))
        val llmOnly = empty.copy(llmProfiles = listOf(deepseek))
        val complete = ocrOnly.copy(llmProfiles = listOf(deepseek))
        assertFalse(empty.hasRequiredApiConfiguration)
        assertFalse(ocrOnly.hasRequiredApiConfiguration)
        assertTrue(llmOnly.hasRequiredApiConfiguration)
        assertTrue(complete.hasRequiredApiConfiguration)
    }

    @Test
    fun `旧 MinerU Key 兼容但旧 DeepSeek OCR 不算 OCR 已配置`() {
        val legacyMineru = SettingsSnapshot(
            mineruKey = "fake-legacy-mineru-key",
            llmProfiles = listOf(deepseek)
        )
        assertTrue(legacyMineru.hasRequiredApiConfiguration)
        val legacyDeepSeek = SettingsSnapshot(
            ocrProfiles = listOf(
                OcrProfile(
                    id = "legacy",
                    type = com.mistakebook.data.prefs.OcrType.LEGACY_VISION,
                    apiKey = "fake-legacy-ocr-key",
                    model = "deepseek-ocr"
                )
            ),
            activeOcrProfileId = "legacy",
            llmProfiles = listOf(deepseek)
        )
        assertTrue(legacyDeepSeek.hasRequiredApiConfiguration)
    }

    @Test
    fun `未完成的大模型不能靠闲置渠道绕过引导`() {
        val snapshot = SettingsSnapshot(
            ocrProfiles = listOf(mineru.copy(apiKey = "")),
            activeOcrProfileId = OcrProfile.DEFAULT_MINERU_ID,
            llmProfiles = listOf(deepseek.copy(apiKey = ""))
        )
        assertFalse(snapshot.hasRequiredApiConfiguration)
    }

    @Test
    fun `引导只在设置加载完成且缺少必要配置时出现`() {
        assertFalse(SetupConfiguration.shouldShowSetupGuide(null))
        assertTrue(SetupConfiguration.shouldShowSetupGuide(SettingsSnapshot()))
        assertFalse(SetupConfiguration.shouldShowSetupGuide(SettingsSnapshot(llmProfiles = listOf(deepseek))))
        assertTrue(SetupConfiguration.shouldShowSetupGuide(SettingsSnapshot(ocrProfiles = listOf(mineru))))
        assertFalse(
            SetupConfiguration.shouldShowSetupGuide(
                SettingsSnapshot(ocrProfiles = listOf(mineru), llmProfiles = listOf(deepseek))
            )
        )
    }

    @Test
    fun `DeepSeek 默认地址与模型可编辑并用于新配置`() {
        assertEquals("https://api.deepseek.com", SetupConfiguration.DEEPSEEK_BASE_URL)
        assertEquals("deepseek-flash", SetupConfiguration.DEEPSEEK_MODEL)
        val profile = SetupConfiguration.llmProfile(
            snapshot = SettingsSnapshot(),
            baseUrl = "",
            key = "fake-new-key",
            model = ""
        )
        assertEquals("https://api.deepseek.com", profile.baseUrl)
        assertEquals("deepseek-flash", profile.model)
        assertEquals("fake-new-key", profile.apiKey)
        val custom = SetupConfiguration.llmProfile(
            snapshot = SettingsSnapshot(),
            baseUrl = " https://custom.example/v1 ",
            key = "fake-new-key",
            model = "custom-model"
        )
        assertEquals(" https://custom.example/v1 ", custom.baseUrl)
        assertEquals("custom-model", custom.model)
    }

    @Test
    fun `补齐旧渠道配置时保留模型池密钥池路由与识图能力`() {
        val incomplete = deepseek.copy(baseUrl = "", apiKey = "", model = "")
        val profile = SetupConfiguration.llmProfile(
            snapshot = SettingsSnapshot(llmProfiles = listOf(incomplete)),
            baseUrl = "https://custom.example/v1",
            key = "fake-replacement-key",
            model = "custom-model"
        )
        assertEquals(incomplete.id, profile.id)
        assertEquals("现有渠道", profile.name)
        assertEquals("https://custom.example/v1", profile.baseUrl)
        assertEquals("fake-replacement-key", profile.apiKey)
        assertEquals("custom-model", profile.model)
        assertEquals(incomplete.note, profile.note)
        assertEquals(incomplete.models, profile.models)
        assertEquals(incomplete.extraKeys, profile.extraKeys)
        assertEquals(incomplete.modelKeys, profile.modelKeys)
        assertEquals(incomplete.modelKeyChain, profile.modelKeyChain)
        assertEquals(incomplete.supportsVision, profile.supportsVision)
    }

    @Test
    fun `补齐旧渠道配置不会改动旧 OCR 数据且大模型可直接识别`() {
        val legacyOcr = OcrProfile(
            id = "legacy-ocr",
            type = com.mistakebook.data.prefs.OcrType.LEGACY_VISION,
            apiKey = "fake-legacy-ocr-key",
            model = "deepseek-ocr"
        )
        val snapshot = SettingsSnapshot(
            ocrProfiles = listOf(legacyOcr),
            activeOcrProfileId = legacyOcr.id,
            llmProfiles = listOf(deepseek)
        )
        assertFalse(snapshot.ocrConfigured)
        assertTrue(snapshot.hasRequiredApiConfiguration)
        assertEquals(legacyOcr, snapshot.ocrProfiles.single())
        assertEquals("deepseek-ocr", snapshot.ocrProfiles.single().model)
        val profile = SetupConfiguration.llmProfile(
            snapshot = snapshot,
            baseUrl = "",
            key = "fake-replacement-key",
            model = ""
        )
        assertEquals(deepseek.id, profile.id)
        assertEquals(deepseek.supportsVision, profile.supportsVision)
        val mineru = SetupConfiguration.mineruProfile(
            snapshot = snapshot,
            key = "test-only-mineru"
        )
        assertEquals(OcrProfile.DEFAULT_MINERU_ID, mineru.id)
        assertEquals("test-only-mineru", mineru.apiKey)
        assertEquals(legacyOcr, snapshot.ocrProfiles.single())
    }

    @Test
    fun `补齐旧 MinerU 配置保留固定 id 与备注`() {
        val existing = mineru.copy(note = "自定义备注")
        val profile = SetupConfiguration.mineruProfile(
            snapshot = SettingsSnapshot(ocrProfiles = listOf(existing)),
            key = "fake-updated-key"
        )
        assertEquals(OcrProfile.DEFAULT_MINERU_ID, profile.id)
        assertEquals("fake-updated-key", profile.apiKey)
        assertEquals("自定义备注", profile.note)
    }

    @Test
    fun `官方入口使用 HTTPS 页面地址`() {
        assertTrue(SetupConfiguration.MINERU_API_KEY_URL.startsWith("https://"))
        assertTrue(SetupConfiguration.DEEPSEEK_API_KEY_URL.startsWith("https://"))
    }
}
