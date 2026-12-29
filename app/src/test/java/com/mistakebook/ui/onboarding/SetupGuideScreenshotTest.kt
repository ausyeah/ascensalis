package com.mistakebook.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.android.resources.NightMode
import com.mistakebook.data.prefs.SettingsSnapshot
import com.mistakebook.ui.theme.MistakeBookTheme
import org.junit.Rule
import org.junit.Test

class SetupGuideScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        environment = detectEnvironment().copy(compileSdkVersion = 34)
    )

    @Test
    fun setupGuide_light_defaults() {
        paparazzi.snapshot(name = "setup-guide-light-defaults") {
            SetupGuidePreview()
        }
    }

    @Test
    fun setupGuide_dark_defaults() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(nightMode = NightMode.NIGHT),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot(name = "setup-guide-dark-defaults") {
            SetupGuidePreview(darkTheme = true)
        }
    }

    @Test
    fun setupGuide_narrow_largeText_light() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                nightMode = NightMode.NOTNIGHT,
                fontScale = 1.3f
            ),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot(name = "setup-guide-narrow-large-text-light") {
            SetupGuidePreview(narrow = true)
        }
    }

    @Composable
    private fun SetupGuidePreview(darkTheme: Boolean = false, narrow: Boolean = false) {
        MistakeBookTheme(darkTheme = darkTheme) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Box(
                    modifier = if (narrow) {
                        Modifier.width(320.dp).fillMaxHeight()
                    } else {
                        Modifier.fillMaxWidth().fillMaxHeight()
                    }
                ) {
                    SetupGuideScreen(
                        snapshot = SettingsSnapshot(),
                        onSaveMineruKey = {},
                        onSaveLlm = {}
                    )
                }
            }
        }
    }
}
