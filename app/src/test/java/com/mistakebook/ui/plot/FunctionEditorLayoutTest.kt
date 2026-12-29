package com.mistakebook.ui.plot

import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.mistakebook.math.FunctionPlotter
import com.mistakebook.ui.theme.CurveBlueLight
import com.mistakebook.ui.theme.MistakeBookTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FunctionEditorLayoutTest {
    private val inputBounds = mutableMapOf<Int, LayoutBounds>()
    private var addActionBounds = LayoutBounds()
    private var maximumHintBounds = LayoutBounds()

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        environment = detectEnvironment().copy(compileSdkVersion = 34)
    )

    @Test
    fun addAction_followsLastInput_singleRow() {
        paparazzi.snapshot(name = "plot-editor-add-action-single-row") {
            FunctionEditorHarness(expressions = listOf("y=x"))
        }

        assertEntryAfterLastRow()
    }

    @Test
    fun addAction_afterEmptyList_isBelowOnlyRow() {
        paparazzi.snapshot(name = "plot-editor-add-action-empty-row") {
            FunctionEditorHarness(expressions = emptyList())
        }

        assertEquals("空列表也必须保留最后一个输入框", 1, inputBounds.size)
        assertEntryAfterLastRow()
    }

    @Test
    fun maximumHint_followsLastInput_atFourRows() {
        paparazzi.snapshot(name = "plot-editor-add-action-max-rows") {
            FunctionEditorHarness(expressions = listOf("y=x", "", "", ""))
        }

        assertEquals("达到四条后隐藏添加入口", false, addActionBounds.shown)
        assertTrue("达到上限后显示提示", maximumHintBounds.shown)
        assertEntryAfterLastRow(hintBounds = maximumHintBounds)
    }

    @Test
    fun addAction_remainsBelowLastRow_inScrolledShortPanel() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                screenWidth = 1080,
                screenHeight = 800,
                orientation = ScreenOrientation.LANDSCAPE
            ),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot(name = "plot-editor-add-action-scrolled") {
            FunctionEditorHarness(
                expressions = listOf("y=x", "y=-x", "y=sin(x)"),
                maxHeight = 160.dp
            )
        }

        assertEquals(3, inputBounds.size)
        assertEntryAfterLastRow()
    }

    @Test
    fun plot_editor_addAction_afterRows_narrowLargeFont() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(
                screenWidth = 800,
                fontScale = 1.3f
            ),
            theme = "Theme.MaterialComponents.DayNight.NoActionBar",
            renderingMode = RenderingMode.SHRINK
        )
        paparazzi.snapshot(name = "plot-editor-add-action-after-rows-narrow-large-font") {
            FunctionEditorHarness(listOf("y=x", "y=-x", "y=sin(x)"))
        }

        assertEntryAfterLastRow()
    }

    @Test
    fun plot_editor_addAction_afterRows_landscapeDark() {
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
        paparazzi.snapshot(name = "plot-editor-add-action-after-rows-landscape-dark") {
            MistakeBookTheme(darkTheme = true) {
                FunctionEditorHarness(listOf("y=x", "y=-x", "y=sin(x)"))
            }
        }

        assertEntryAfterLastRow()
    }

    @Composable
    private fun FunctionEditorHarness(
        expressions: List<String>,
        maxHeight: androidx.compose.ui.unit.Dp = 520.dp
    ) {
        val context = LocalContext.current
        val displayedExpressions = expressions.ifEmpty { listOf("") }
        val rows = displayedExpressions.map { curveRowOf(it, context) }
        val scrollState = rememberScrollState(initial = Int.MAX_VALUE)
        LaunchedEffect(expressions, maxHeight) {
            withFrameNanos { }
            scrollState.scrollTo(scrollState.maxValue)
            withFrameNanos { }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            FunctionEditorPanel(
                expressions = displayedExpressions,
                rows = rows,
                colors = List(FunctionPlotter.MAX_CURVES) { CurveBlueLight },
                viewport = null,
                canvasSize = IntSize(800, 600),
                contentInset = plotContentInset(),
                maxHeight = maxHeight,
                onExpressionsChange = {},
                onResetViewport = {},
                onRowPositioned = { index, coordinates -> inputBounds[index] = coordinates.toLayoutBounds() },
                onAddActionPositioned = { addActionBounds = it.toLayoutBounds() },
                onMaximumHintPositioned = { maximumHintBounds = it.toLayoutBounds() },
                scrollState = scrollState,
                modifier = Modifier
                    .width(360.dp)
                    .height(maxHeight)
            )
        }
    }

    private fun assertEntryAfterLastRow(hintBounds: LayoutBounds = addActionBounds) {
        assertTrue("输入框必须已布局", inputBounds.isNotEmpty())
        assertTrue("末项操作必须已布局", hintBounds.shown)
        val lastInput = inputBounds.getValue(inputBounds.keys.max())
        assertTrue(
            "操作必须位于最后一条输入框下方，不能固定或前置：" +
                "lastInput=$lastInput, action=$hintBounds, allInputs=$inputBounds",
            hintBounds.top >= lastInput.bottom
        )
        assertTrue("操作水平位置必须对齐输入区域", hintBounds.left >= lastInput.left)
    }

    private data class LayoutBounds(
        val left: Float = 0f,
        val top: Float = Float.MAX_VALUE,
        val bottom: Float = -1f,
        val shown: Boolean = false
    )

    private fun LayoutCoordinates.toLayoutBounds() = LayoutBounds(
        left = boundsInRoot().left,
        top = boundsInRoot().top,
        bottom = boundsInRoot().bottom,
        shown = size.width > 0 && size.height > 0
    )
}
