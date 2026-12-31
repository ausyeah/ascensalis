package com.mistakebook.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.mistakebook.ui.theme.MistakeBookTheme
import org.junit.Rule
import org.junit.Test

/**
 * 聊天输入栏主按钮的三态截图（v0.0.160）。
 *
 * 用户反馈旧版 48dp 实心按钮「紧贴输入框上沿、显得笨重」。本测试把
 * 空闲（空输入）、可发送（有文字）、生成中停止（流式且空输入）三种状态
 * 各渲染一遍，并覆盖窄屏（320dp）与大字号（1.3x）两档——按钮缩小后
 * 既要与输入框留出间距，也不能溢出或遮住模型名。
 *
 * 运行 recordPaparazziDebug 生成 golden，verifyPaparazziDebug 做像素比对。
 */
class ChatInputBarScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        environment = detectEnvironment().copy(compileSdkVersion = 34)
    )

    private fun renderNarrow(
        text: String,
        streaming: Boolean,
        fontScale: Float
    ) {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                screenWidth = 720,
                screenHeight = 1600,
                fontScale = fontScale
            ),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot {
            ChatInputHarness(text = text, streaming = streaming)
        }
    }

    @Test
    fun inputBar_idle_narrow() {
        renderNarrow(text = "", streaming = false, fontScale = 1.0f)
    }

    @Test
    fun inputBar_canSend_narrow() {
        renderNarrow(text = "这道题怎么解？", streaming = false, fontScale = 1.0f)
    }

    @Test
    fun inputBar_stop_narrow() {
        renderNarrow(text = "", streaming = true, fontScale = 1.0f)
    }

    @Test
    fun inputBar_idle_narrowLargeFont() {
        renderNarrow(text = "", streaming = false, fontScale = 1.3f)
    }

    @Test
    fun inputBar_canSend_narrowLargeFont() {
        renderNarrow(text = "这道题怎么解？", streaming = false, fontScale = 1.3f)
    }

    @Test
    fun inputBar_stop_narrowLargeFont() {
        renderNarrow(text = "", streaming = true, fontScale = 1.3f)
    }

    @Composable
    private fun ChatInputHarness(text: String, streaming: Boolean) {
        MistakeBookTheme {
            Box(
                modifier = Modifier
                    .width(320.dp)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.BottomCenter
            ) {
                ChatInputBar(
                    text = text,
                    streaming = streaming,
                    attachments = emptyList(),
                    modelName = "DeepSeek V4",
                    modelAvailable = true,
                    onTextChange = {},
                    onSend = {},
                    onStop = {},
                    onAttach = {},
                    onPickModel = {},
                    onRemoveAttachment = {}
                )
            }
        }
    }
}
