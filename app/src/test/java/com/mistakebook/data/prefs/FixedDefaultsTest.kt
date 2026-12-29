package com.mistakebook.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FixedDefaultsTest {

    @Test
    fun `上下文长度固定为 200k 且防循环默认开启`() {
        val snapshot = SettingsSnapshot()
        assertEquals(200_000, snapshot.autoCompressTokens)
        assertEquals(200_000, SettingsSnapshot.DEFAULT_AUTO_COMPRESS_TOKENS)
        assertTrue(snapshot.loopGuardEnabled)
    }

    @Test
    fun `旧识别方式代理与隐藏字段不再参与快照`() {
        val fields = SettingsSnapshot::class.java.declaredFields.map { it.name }
        assertTrue(fields.none { it.contains("recognitionMode", ignoreCase = true) })
        assertTrue(fields.none { it.contains("proxy", ignoreCase = true) })
        assertTrue(fields.none { it == "visionProfiles" || it == "activeVisionProfileId" })
    }

    @Test
    fun `旧非 MinerU OCR 值不阻塞兼容解析`() {
        val raw = """[{"id":"old","type":"OPENAI_VISION","apiKey":"fake"},{"id":"mineru","type":"MINERU","apiKey":"fake-mineru"}]"""
        val profiles = parseMineruProfiles(raw)
        assertEquals(listOf("mineru"), profiles.map { it.id })
    }

    @Test
    fun `未知 OCR 类型被忽略且保留有效 MinerU`() {
        val raw = """[{"id":"bad","type":"FUTURE_PROVIDER","apiKey":"fake"},{"id":"mineru","type":"MINERU","apiKey":"fake-mineru"}]"""
        val profiles = mineruOnlyProfiles(parseMineruProfiles(raw), "")
        assertEquals(listOf("mineru"), profiles.map { it.id })
        val onlyUnknown = mineruOnlyProfiles(parseMineruProfiles("""[{"id":"bad","type":"FUTURE_PROVIDER"}]"""), "")
        assertEquals(listOf(OcrProfile.DEFAULT_MINERU_ID), onlyUnknown.map { it.id })
    }
}
