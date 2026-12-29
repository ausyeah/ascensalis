package com.mistakebook.ui.onboarding

import com.mistakebook.data.prefs.LlmProfile
import com.mistakebook.data.prefs.OcrProfile
import com.mistakebook.data.prefs.SettingsSnapshot

internal object SetupConfiguration {
    const val DEEPSEEK_BASE_URL = "https://api.deepseek.com"
    const val DEEPSEEK_MODEL = "deepseek-flash"
    const val MINERU_API_KEY_URL = "https://mineru.net/apiManage"
    const val DEEPSEEK_API_KEY_URL = "https://platform.deepseek.com/api_keys"

    fun shouldShowSetupGuide(settings: SettingsSnapshot?): Boolean =
        settings != null && !settings.hasRequiredApiConfiguration

    fun mineruProfile(snapshot: SettingsSnapshot, key: String): OcrProfile {
        val existing = snapshot.ocrProfiles.firstOrNull { it.id == OcrProfile.DEFAULT_MINERU_ID }
            ?: snapshot.activeOcrProfile?.takeIf { it.id == OcrProfile.DEFAULT_MINERU_ID }
        return existing?.copy(apiKey = key) ?: OcrProfile.defaultMineru(key)
    }

    fun llmProfile(
        snapshot: SettingsSnapshot,
        baseUrl: String,
        key: String,
        model: String
    ): LlmProfile {
        val active = snapshot.activeProfile
        return active?.copy(
            baseUrl = baseUrl.ifBlank { DEEPSEEK_BASE_URL },
            apiKey = key,
            model = model.ifBlank { DEEPSEEK_MODEL }
        ) ?: LlmProfile(
            name = "DeepSeek",
            baseUrl = baseUrl.ifBlank { DEEPSEEK_BASE_URL },
            apiKey = key,
            model = model.ifBlank { DEEPSEEK_MODEL }
        )
    }
}
