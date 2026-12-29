package com.mistakebook.data.prefs

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
enum class OcrType {
    MINERU,
    @SerialName("OPENAI_VISION")
    LEGACY_VISION
}

internal fun parseMineruProfiles(
    raw: String,
    json: Json = Json { ignoreUnknownKeys = true }
): List<OcrProfile> {
    if (raw.isBlank()) return emptyList()
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }
        .getOrNull()
    val array = (root as? JsonObject)?.get("profiles") as? kotlinx.serialization.json.JsonArray
        ?: runCatching { json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonArray }
            .getOrNull()
        ?: return emptyList()
    return array.mapNotNull { element ->
        val profileObject = element as? JsonObject ?: return@mapNotNull null
        val storedType = profileObject["type"]?.jsonPrimitive?.contentOrNull
        if (storedType != null && !storedType.equals(OcrType.MINERU.name, ignoreCase = true)) {
            return@mapNotNull null
        }
        runCatching { json.decodeFromString<OcrProfile>(element.toString()) }
            .getOrNull()
            ?.takeIf { it.type == OcrType.MINERU }
    }
}

/**
 * 一套可保存、可随时切换的 OCR 接入配置（同 [LlmProfile] 体系）。
 *
 * apiKey 只写 EncryptedSharedPreferences，不进 DataStore、不进日志。
 */
@Serializable
data class OcrProfile(
    override val id: String = java.util.UUID.randomUUID().toString(),
    val name: String = "",
    val type: OcrType = OcrType.MINERU,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val note: String = ""
) : KeyedProfile {

    fun displayName(): String =
        name.ifBlank {
            when (type) {
                OcrType.MINERU -> "MinerU"
                OcrType.LEGACY_VISION -> name
            }
        }

    fun isConfigured(): Boolean = when (type) {
        OcrType.MINERU -> apiKey.isNotBlank()
        OcrType.LEGACY_VISION -> false
    }

    override fun normalized(): OcrProfile {
        val trimmed = baseUrl.trim().trimEnd('/')
        return copy(
            baseUrl = trimmed,
            apiKey = apiKey.trim(),
            model = model.trim(),
            name = name.trim(),
            note = note.trim()
        )
    }

    companion object {
        const val DEFAULT_MINERU_ID = "builtin-mineru"

        fun defaultMineru(key: String = ""): OcrProfile = OcrProfile(
            id = DEFAULT_MINERU_ID,
            name = "MinerU 官方文档解析",
            type = OcrType.MINERU,
            baseUrl = "https://mineru.net/api/v4",
            apiKey = key,
            model = "vlm",
            note = "官方文档级解析服务，支持公式与结构化排版"
        )

    }
}
