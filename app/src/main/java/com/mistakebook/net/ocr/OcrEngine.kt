package com.mistakebook.net.ocr

import com.mistakebook.data.prefs.OcrProvider
import com.mistakebook.data.prefs.SettingsSnapshot
import com.mistakebook.net.ApiError
import com.mistakebook.net.ApiErrorKind
import com.mistakebook.net.ApiResult
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * 统一的 OCR 识别接口。
 *
 * OCR 只使用 MinerU 官方文档解析；旧的非 MinerU 配置不会被选中。
 */
interface OcrEngine {

    val provider: OcrProvider

    /**
     * 把一张图片读成文字（Markdown / 纯文本）。
     *
     * @param onStage 阶段回调（MinerU 轮询进度这类长流程用）。
     */
    suspend fun recognizeText(
        image: File,
        settings: SettingsSnapshot,
        onStage: suspend (String) -> Unit
    ): ApiResult<String>

    companion object {
        /** 按当前设置挑实现；旧的非 MinerU 配置统一忽略。 */
        fun forSettings(settings: SettingsSnapshot, deps: OcrEngineDeps): OcrEngine {
            val profile = settings.activeOcrProfile
            val key = profile?.apiKey?.trim()?.takeIf { it.isNotBlank() } ?: settings.mineruKey
            return MineruOcrEngine(deps, key)
        }
    }
}
/** 引擎依赖（由 AppContainer 注入，测试可替换）。 */
class OcrEngineDeps(
    val mineru: com.mistakebook.pipeline.MineruClient
)

/**
 * MinerU 实现：委托给既有 [com.mistakebook.pipeline.MineruClient]，
 * 只取 Markdown（不落图片）。
 */
class MineruOcrEngine(
    private val deps: OcrEngineDeps,
    private val apiKeyOverride: String? = null
) : OcrEngine {

    override val provider: OcrProvider = OcrProvider.MINERU

    override suspend fun recognizeText(
        image: File,
        settings: SettingsSnapshot,
        onStage: suspend (String) -> Unit
    ): ApiResult<String> {
        val key = apiKeyOverride?.trim()?.ifBlank { null } ?: settings.mineruKey
        if (key.isBlank()) {
            return ApiResult.Failure(
                ApiError(ApiErrorKind.NO_KEY, serverMessage = "未配置 MinerU API Key")
            )
        }
        val outDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "ocr_${System.currentTimeMillis()}")
        return runCatching {
            deps.mineru.recognizeInto(
                file = image,
                fileName = image.name,
                mineruKey = key,
                modelVersion = settings.mineruModelVersion,
                language = settings.ocrLanguage,
                forceOcr = settings.forceOcr,
                outDir = outDir,
                imageDir = null,
                onStage = onStage
            )
        }.getOrElse { thrown ->
            if (thrown is CancellationException) throw thrown
            ApiResult.Failure(
                ApiError(ApiErrorKind.NETWORK, serverMessage = thrown.message ?: "MinerU 请求异常")
            )
        }.let { result ->
            when (result) {
                is ApiResult.Success -> ApiResult.Success(result.data.markdown)
                is ApiResult.Failure -> result
            }
        }
    }
}
