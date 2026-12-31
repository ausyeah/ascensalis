package com.mistakebook.pomodoro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.mistakebook.ui.theme.MistakeBookTheme
import org.junit.Rule
import org.junit.Test

/**
 * 时长轮盘「打开态」的截图基线（v0.0.161）。
 *
 * 修的是「打开轮盘凭空多一格」，所以这张图盯的就是：
 * 小时列的 `00` 与分钟列的 `50` 必须**各自落在中间那条选中带里**。
 * 修复前它们各偏下一格（画面上是 `01` / `51` 占着带子）。
 *
 * 截的是面板而不是对话框：对话框是独立窗口，Paparazzi 不一定拍得到，
 * 面板是普通布局，位置关系一目了然。
 */
class DurationWheelScreenshotTest {

    @get:Rule
    // compileSdkVersion 覆盖为 34：Compose 1.8 在 SDK 35 分支会调用
    // StaticLayout.Builder.setUseBoundsForWidth（API 35），而 paparazzi 1.3.x
    // 内置的 layoutlib 未实现该方法（cashapp/paparazzi#1866），渲染文本必崩。
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        environment = detectEnvironment().copy(compileSdkVersion = 34)
    )

    @Test
    fun `轮盘打开态落在当前时长上`() {
        paparazzi.snapshot {
            MistakeBookTheme {
                Surface {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        DurationWheelPanel(initialMinutes = 50)
                    }
                }
            }
        }
    }
}
