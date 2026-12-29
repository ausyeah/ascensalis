package com.mistakebook.ui.plot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.mistakebook.math.PlotCurve
import com.mistakebook.math.PlotCurve as ParsedPlotCurve
import com.mistakebook.ui.theme.CurveBlueDark
import com.mistakebook.ui.theme.CurveBlueLight
import com.mistakebook.ui.theme.CurveGreenDark
import com.mistakebook.ui.theme.CurveGreenLight
import com.mistakebook.ui.theme.CurvePurpleDark
import com.mistakebook.ui.theme.CurvePurpleLight
import com.mistakebook.ui.theme.CurveRedDark
import com.mistakebook.ui.theme.CurveRedLight
import com.mistakebook.ui.theme.MistakeBookTheme
import kotlin.math.roundToInt
import org.junit.Rule
import org.junit.Test

class PlotRenderingScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        environment = detectEnvironment().copy(compileSdkVersion = 34)
    )

    @Test
    fun plot_portrait_linearCurve_hasNoBottomBand() {
        paparazzi.snapshot(name = "plot-portrait-linear-no-bottom-band") {
            PlotPreview(expressions = listOf("y=x"))
        }
    }

    @Test
    fun plot_portrait_commonFunctions() {
        paparazzi.snapshot(name = "plot-portrait-common-functions") {
            PlotPreview(expressions = listOf("y=-x", "y=sin(x)", "y=abs(x)"))
        }
    }

    @Test
    fun plot_narrow_portrait_hasNoBottomBand() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                nightMode = NightMode.NOTNIGHT,
                fontScale = 1.3f
            ),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot(name = "plot-narrow-portrait-no-bottom-band") {
            PlotPreview(expressions = listOf("y=x"), narrow = true)
        }
    }

    @Test
    fun plot_landscape_dark_hasNoBottomBand() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                screenWidth = 2340,
                screenHeight = 1080,
                orientation = ScreenOrientation.LANDSCAPE,
                nightMode = NightMode.NIGHT
            ),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot(name = "plot-landscape-dark-no-bottom-band") {
            PlotPreview(expressions = listOf("y=x"), darkTheme = true)
        }
    }

    @Composable
    private fun PlotPreview(
        expressions: List<String>,
        narrow: Boolean = false,
        darkTheme: Boolean = false
    ) {
        MistakeBookTheme(darkTheme = darkTheme) {
            val density = LocalDensity.current
            val contentInset = plotContentInset()
            val insetPx = with(density) { contentInset.toPx() }
            val rows = expressions.map { text ->
                CurveRow(text, ParsedPlotCurve.parse(text), null)
            }
            val widthModifier = if (narrow) Modifier.width(320.dp) else Modifier.fillMaxWidth()
            val palette = if (darkTheme) {
                listOf(CurveBlueDark, CurveRedDark, CurveGreenDark, CurvePurpleDark)
            } else {
                listOf(CurveBlueLight, CurveRedLight, CurveGreenLight, CurvePurpleLight)
            }
            val colors = expressions.indices.map { index -> palette[index % palette.size] }
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            ) {
                val contentWidth = if (narrow && maxWidth > 320.dp) 320.dp else maxWidth
                val canvasWidth = with(density) { (contentWidth - 24.dp).toPx().roundToInt() }
                val canvasHeight = with(density) { (maxHeight * 0.68f).toPx().roundToInt() }
                val viewport = remember(canvasWidth, canvasHeight, insetPx) {
                    mutableStateOf<PlotViewport?>(
                        PlotViewport.default(canvasWidth.toFloat(), canvasHeight.toFloat(), insetPx)
                    )
                }
                val canvasSize = remember(canvasWidth, canvasHeight) {
                    mutableStateOf(IntSize(canvasWidth, canvasHeight))
                }
                Column(
                    modifier = widthModifier
                        .fillMaxHeight()
                        .padding(horizontal = 12.dp)
                ) {
                    PlotCanvasBox(
                        rows = rows,
                        colors = colors,
                        viewport = viewport,
                        canvasSize = canvasSize,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.68f),
                        contentInset = contentInset
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.32f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        rows.forEachIndexed { index, row ->
                            CurveRowEditor(
                                row = row,
                                color = colors[index],
                                removable = false,
                                onTextChange = {},
                                onRemove = {}
                            )
                        }
                    }
                }
            }
        }
    }
}
