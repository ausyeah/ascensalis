package com.mistakebook.ui.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SetupGuideContractTest {

    @Test
    fun `引导只显示缺少的配置分区`() {
        val source = readSource("src/main/java/com/mistakebook/ui/onboarding/SetupGuideScreen.kt")
        assertTrue(source.contains("if (!snapshot.ocrConfigured)"))
        assertTrue(source.contains("if (!snapshot.llmConfigured)"))
        assertTrue(source.contains("onSaveMineruKey(mineruKey.trim())"))
        assertTrue(source.contains("onSaveLlm("))
    }

    @Test
    fun `启动时先等设置加载再决定是否显示引导`() {
        val source = readSource("src/main/java/com/mistakebook/MainActivity.kt")
        assertTrue(source.contains("collectAsState(initial = null)"))
        assertTrue(source.contains("snapshot == null -> Text("))
        assertTrue(source.contains("SetupConfiguration.shouldShowSetupGuide(snapshot) ->"))
    }

    @Test
    fun `引导输入框预填 DeepSeek 默认地址与模型`() {
        val source = readSource("src/main/java/com/mistakebook/ui/onboarding/SetupGuideScreen.kt")
        assertTrue(source.contains("?: SetupConfiguration.DEEPSEEK_BASE_URL"))
        assertTrue(source.contains("?: SetupConfiguration.DEEPSEEK_MODEL"))
    }

    @Test
    fun `引导保存按兼容顺序写回旧字段与激活渠道`() {
        val source = readSource("src/main/java/com/mistakebook/MainActivity.kt")
        val mineruBlock = source.substringAfter("onSaveMineruKey = { key ->")
            .substringBefore("},")
        assertTrue(mineruBlock.indexOf("setMineruKey(key)") < mineruBlock.indexOf("upsertOcrProfile(profile)"))
        assertTrue(mineruBlock.indexOf("upsertOcrProfile(profile)") < mineruBlock.indexOf("setActiveOcrProfileId(profile.id)"))
        val llmBlock = source.substringAfter("onSaveLlm = { profile ->").substringBefore("},")
        assertTrue(llmBlock.indexOf("upsertProfile(profile)") < llmBlock.indexOf("setActiveProfileId(profile.id)"))
    }

    @Test
    fun `可见文案全部来自字符串资源且没有硬编码密钥`() {
        val source = readSource("src/main/java/com/mistakebook/ui/onboarding/SetupGuideScreen.kt")
        val stringNames = Regex("""R\.string\.([a-z0-9_]+)""").findAll(source).map { it.groupValues[1] }.toSet()
        val resources = readSource("src/main/res/values/strings.xml")
        assertTrue(stringNames.isNotEmpty())
        stringNames.forEach { name ->
            assertTrue("缺少字符串资源 $name", resources.contains("name=\"$name\""))
        }
        assertFalse(source.contains("sk-"))
        assertFalse(source.contains("API_KEY ="))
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
