package com.mistakebook.ui.plot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.di.AppContainer
import com.mistakebook.math.CurveSampler
import com.mistakebook.math.FunctionPlotter
import com.mistakebook.math.FunctionSampler
import com.mistakebook.math.PlotCurve
import com.mistakebook.ui.chat.ChatViewModel
import com.mistakebook.ui.common.containerViewModel
import com.mistakebook.ui.common.AppFormSection
import com.mistakebook.ui.common.AppTextField
import com.mistakebook.ui.theme.LocalAppSpacing
import com.mistakebook.ui.theme.LocalDarkTheme
import com.mistakebook.ui.theme.CurveBlueDark
import com.mistakebook.ui.theme.CurveBlueLight
import com.mistakebook.ui.theme.CurveGreenDark
import com.mistakebook.ui.theme.CurveGreenLight
import com.mistakebook.ui.theme.CurvePurpleDark
import com.mistakebook.ui.theme.CurvePurpleLight
import com.mistakebook.ui.theme.CurveRedDark
import com.mistakebook.ui.theme.CurveRedLight
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 曲线配色：与 [FunctionPlotter] 导出到会话里的 SVG 用**同一组色相**。
 *
 * 两条路（画布与 SVG）颜色对得上，用户存进会话的那张图才和他刚才在画布上
 * 看到的是同一张。深色主题下把同一组色相提亮一档——深蓝、深绿在深底上
 * 根本看不见。色相写死是有意的：它不是主题色，是**曲线身份**。
 */
private val CURVE_COLORS_LIGHT = listOf(
    CurveBlueLight,
    CurveRedLight,
    CurveGreenLight,
    CurvePurpleLight
)

private val CURVE_COLORS_DARK = listOf(
    CurveBlueDark,
    CurveRedDark,
    CurveGreenDark,
    CurvePurpleDark
)

/**
 * 函数计算器页（v0.0.144，issue #54 的手动入口改成了全屏页）。
 *
 * ## 为什么从对话框改成整页
 *
 * 函数图像是**要动手看的**：拖动看拐点在哪、缩放看两端怎么走、双击回原点。
 * 这些手势在一个弹窗里做不了（弹窗一碰就关）。所以抽屉里的「函数画图」
 * 现在开的是这一页：上面一块固定画布，下面是可以增删改的函数列表。
 *
 * ## 为什么画布用 Compose 画，不是 SVG
 *
 * 会话里那张图走 SVG（能缩放、能存档），但画布**每一帧都要跟着手指重画**，
 * 塞 SVG 字符串进来渲染等于每帧解析一遍 XML。所以这里直接画 Path——但
 * 采样、断线、刻度的算法与 SVG 共用 [FunctionSampler]，保证「画布上断开的
 * 地方，存进会话的图也断开」。
 *
 * ## 存到对话
 *
 * 存的是**当前视口**：用户把窗口挪到哪就存哪一段（这正是他要的「我看到的
 * 这张图」）。落库走 [ChatViewModel.insertPlotExchange]，与工具路径同一套
 * 口径——那条消息里的 SVG 就是标准导出的 SVG，会话/打印/导出都认。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraphingCalculatorScreen(
    container: AppContainer,
    sessionId: Long,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    // 落库复用会话页的 ViewModel：「存到对话」写的就是一趟会话的一问一答。
    // key 与会话页一致，同一会话无论从哪个入口进来都指向同一份会话。
    val chatViewModel = containerViewModel(container, key = "chat-$sessionId") { c ->
        ChatViewModel(
            repository = c.chatRepository,
            questionRepository = c.questionRepository,
            stream = c.chatCompletionStream,
            settingsStore = c.settingsStore,
            usageStatsStore = c.usageStatsStore,
            preparer = c.chatAttachmentPreparer,
            compressor = c.chatContextCompressor,
            titleGenerator = c.chatTitleGenerator,
            imageOcr = c.chatImageOcr,
            questionId = null,
            sessionId = sessionId,
            appContext = c.appContext
        )
    }

    var expressions by remember { mutableStateOf(listOf("")) }
    // 视口与画布尺寸用「显式的 State 对象」而不是 `var + 值传递`：手势处理器只在
    // 首次组合时挂一次，它必须**随时读到最新的视口**。读值要等重组跑完，而重组是
    // 按帧排的——一帧里来两个触摸事件时，第二个会拿着旧视口算位移，整段拖动就少走
    // 一格（跑得越快抖得越明显）。读 State 对象没有这个时间差。
    val viewportState = remember { mutableStateOf<PlotViewport?>(null) }
    val canvasSizeState = remember { mutableStateOf(IntSize.Zero) }
    val viewport = viewportState.value
    val canvasSize = canvasSizeState.value
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val spacing = LocalAppSpacing.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val editorMaxHeight = if (landscape) 160.dp else 288.dp

    val rows = remember(expressions, context) { expressions.map { text -> curveRowOf(text, context) } }
    val colors = if (LocalDarkTheme.current) CURVE_COLORS_DARK else CURVE_COLORS_LIGHT
    val contentInset = plotContentInset()

    val needExpressionText = stringResource(R.string.plot_dialog_need_expression)
    val plotFailedTemplate = stringResource(R.string.plot_dialog_error)

    // 视口要等画布量出尺寸才定得下来：y 的跨度按画布纵横比等比例铺开
    // （照抄 ±10 会把单位圆画成椭圆）。量到之前画布上什么都不画，一帧的事。
    LaunchedEffect(canvasSize) {
        if (viewport == null && canvasSize.width > 0 && canvasSize.height > 0) {
            viewportState.value = PlotViewport.default(
                canvasSize.width.toFloat(),
                canvasSize.height.toFloat(),
                contentInset.value
            )
        }
    }

    fun resetViewport() {
        val size = canvasSize
        if (size.width <= 0 || size.height <= 0) return
        viewportState.value = PlotViewport.default(
            size.width.toFloat(),
            size.height.toFloat(),
            contentInset.value
        )
    }

    fun saveToChat() {
        val current = viewport ?: return
        val usable = rows.filter { it.curve != null }
        if (usable.isEmpty()) {
            scope.launch { snackbarHost.showSnackbar(needExpressionText) }
            return
        }
        // 只有极坐标时，画布上的「有效范围」其实是 θ（见 polarThetaMax），
        // 所以存图也把 [0, max(2π, xSpan)] 当 x 范围传下去——这样会话里那张
        // 图和用户刚才在画布上看到的是同一条曲线、同一段 θ；y 交给绘图器
        // 自动定（极坐标的窗口本来就是按曲线极值自动铺的）。
        val polarOnly = usable.all { it.curve is PlotCurve.Polar }
        // 混合曲线时仍把当前视口的四条边界一起交给绘图器：存下来的就是用户
        // 看到的那一段（x 是他拖到的位置，y 是他缩到的倍率）。此时极坐标的
        // θ 范围也取视口 x 范围——这是「x 范围对极坐标就是 θ 范围」的既定
        // 口径，只是和画布上的 [0, max(2π, xSpan)] 不完全相同。
        val request = FunctionPlotter.Request(
            curves = usable.map { FunctionPlotter.Curve(it.text.trim()) },
            xMin = if (polarOnly) 0.0 else current.xMin,
            xMax = if (polarOnly) polarThetaMax(current) else current.xMax,
            yMin = if (polarOnly) null else current.yMin,
            yMax = if (polarOnly) null else current.yMax
        )
        when (val plotted = FunctionPlotter.plot(request)) {
            is FunctionPlotter.Result.Ok ->
                // 导航放在两条消息**都落库之后**：先跳走的话这一页的 ViewModel
                // 会被清掉，写消息的协程跟着取消，会话里就只剩半条（或一条都没有）。
                chatViewModel.insertPlotExchange(sessionId, request, plotted) { onSaved() }

            is FunctionPlotter.Result.Failed -> {
                val text = plotFailedTemplate.format(plotted.message)
                scope.launch { snackbarHost.showSnackbar(text) }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_tool_plot)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { saveToChat() },
                        enabled = rows.any { it.curve != null }
                    ) {
                        Text(stringResource(R.string.plotter_save))
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!landscape) {
                Column(modifier = Modifier.fillMaxSize()) {
                    PlotCanvasPanel(
                        rows = rows,
                        colors = colors,
                        viewport = viewportState,
                        canvasSize = canvasSizeState,
                        contentInset = contentInset,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    FunctionEditorPanel(
                        expressions = expressions,
                        rows = rows,
                        colors = colors,
                        viewport = viewport,
                        canvasSize = canvasSize,
                        contentInset = contentInset,
                        maxHeight = editorMaxHeight,
                        onExpressionsChange = { expressions = it },
                        onResetViewport = { resetViewport() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    FunctionEditorPanel(
                        expressions = expressions,
                        rows = rows,
                        colors = colors,
                        viewport = viewport,
                        canvasSize = canvasSize,
                        contentInset = contentInset,
                        maxHeight = editorMaxHeight,
                        onExpressionsChange = { expressions = it },
                        onResetViewport = { resetViewport() },
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .fillMaxWidth(0.42f)
                            .fillMaxSize()
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PlotCanvasPanel(
                        rows = rows,
                        colors = colors,
                        viewport = viewportState,
                        canvasSize = canvasSizeState,
                        contentInset = contentInset,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun PlotCanvasPanel(
    rows: List<CurveRow>,
    colors: List<Color>,
    viewport: MutableState<PlotViewport?>,
    canvasSize: MutableState<IntSize>,
    contentInset: Dp,
    modifier: Modifier = Modifier
) {
    val spacing = LocalAppSpacing.current
    Column(modifier = modifier) {
        PlotCanvasBox(
            rows = rows,
            colors = colors,
            viewport = viewport,
            canvasSize = canvasSize,
            contentInset = contentInset,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { canvasSize.value = it }
        )
        Text(
            text = stringResource(R.string.plotter_gesture_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = spacing.screen, vertical = spacing.sm)
        )
    }
}

@Composable
internal fun FunctionEditorPanel(
    expressions: List<String>,
    rows: List<CurveRow>,
    colors: List<Color>,
    viewport: PlotViewport?,
    canvasSize: IntSize,
    contentInset: Dp,
    maxHeight: Dp,
    onExpressionsChange: (List<String>) -> Unit,
    onResetViewport: () -> Unit,
    modifier: Modifier = Modifier,
    onRowPositioned: (Int, LayoutCoordinates) -> Unit = { _, _ -> },
    onAddActionPositioned: (LayoutCoordinates) -> Unit = {},
    onMaximumHintPositioned: (LayoutCoordinates) -> Unit = {},
    scrollState: ScrollState = rememberScrollState()
) {
    val spacing = LocalAppSpacing.current
    BoxWithConstraints(
        modifier = modifier
            .heightIn(max = maxHeight)
            .background(MaterialTheme.colorScheme.surface)
    ) {
        val panelWidth = maxWidth
        Box(
            modifier = Modifier
                .width(panelWidth)
                .fillMaxHeight()
                .heightIn(max = maxHeight)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = spacing.lg, vertical = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                AppFormSection(
                    title = stringResource(R.string.plotter_functions),
                    description = stringResource(R.string.plotter_supported_functions),
                    icon = Icons.Default.Functions,
                    headerAction = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val shown = viewport
                                ?: PlotViewport.default(
                                    canvasSize.width.toFloat(),
                                    canvasSize.height.toFloat(),
                                    contentInset.value
                                )
                            val polarOnly = rows.isNotEmpty() && rows.all { it.curve is PlotCurve.Polar }
                            val rangeText = if (polarOnly) {
                                stringResource(
                                    R.string.plotter_theta_range,
                                    "0",
                                    FunctionSampler.formatTick(polarThetaMax(shown))
                                )
                            } else {
                                stringResource(
                                    R.string.plotter_range,
                                    FunctionSampler.formatTick(shown.xMin),
                                    FunctionSampler.formatTick(shown.xMax)
                                )
                            }
                            Text(
                                text = rangeText,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onResetViewport,
                                modifier = Modifier.heightIn(min = spacing.control)
                            ) {
                                Text(stringResource(R.string.plotter_reset))
                            }
                        }
                    }
                ) {
                    rows.forEachIndexed { index, row ->
                        CurveRowEditor(
                            row = row,
                            color = colors[index % colors.size],
                            removable = expressions.size > 1,
                            onTextChange = { updated ->
                                onExpressionsChange(expressions.toMutableList().also { it[index] = updated })
                            },
                            onRemove = {
                                onExpressionsChange(expressions.toMutableList().also { it.removeAt(index) })
                            },
                            onPositioned = { coordinates -> onRowPositioned(index, coordinates) }
                        )
                    }
                    if (expressions.size < FunctionPlotter.MAX_CURVES) {
                        TextButton(
                            onClick = { onExpressionsChange(expressions + "") },
                            modifier = Modifier
                                .heightIn(min = spacing.control)
                                .onGloballyPositioned(onAddActionPositioned)
                        ) {
                            Text(stringResource(R.string.plot_dialog_add_curve))
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.plotter_max_curves),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(start = spacing.sm)
                                .onGloballyPositioned(onMaximumHintPositioned)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 固定画布：网格 + 坐标轴 + 刻度 + 曲线，手势只改视口。
 *
 * 只有**视口**动，采样与断线判据一个字都不改——缩放不该让曲线换一种断法，
 * 否则「这里到底有没有渐近线」就说不清了。
 *
 * [viewport] 与 [canvasSize] 收的是 State 对象而不是值：手势处理器挂上就不再
 * 重挂，它得随时读到最新视口（理由见调用处那段注释）。
 */
@Composable
internal fun PlotCanvasBox(
    rows: List<CurveRow>,
    colors: List<Color>,
    viewport: MutableState<PlotViewport?>,
    canvasSize: MutableState<IntSize>,
    modifier: Modifier = Modifier,
    contentInset: Dp = PLOT_CONTENT_INSET_DP.dp
) {
    val canvasDescription = stringResource(R.string.plotter_canvas_desc)
    // 画布内不能读主题（绘制 lambda 不是组合上下文），颜色与字体都提到这里
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelSmall.merge(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Normal
    )
    val textMeasurer = rememberTextMeasurer()

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .semantics { contentDescription = canvasDescription }
            .pointerInput(contentInset) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val size = canvasSize.value
                    if (size.width <= 0 || size.height <= 0) return@detectTransformGestures
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val bounds = PlotViewport.contentBounds(width, height, contentInset.toPx())
                    val current = viewport.value ?: PlotViewport.default(width, height, contentInset.toPx())
                    // 先平移再以捏合中心缩放：单指拖动时 zoom 恒为 1，
                    // 双指时两者同时生效，跟地图一个手感。
                    var next = current.pan(pan.x, pan.y, bounds.width, bounds.height)
                    if (zoom != 1f) {
                        next = next.zoom(
                            zoom,
                            (centroid.x - bounds.left).coerceIn(0f, bounds.width),
                            (centroid.y - bounds.top).coerceIn(0f, bounds.height),
                            bounds.width,
                            bounds.height
                        )
                    }
                    viewport.value = next
                }
            }
            .pointerInput(contentInset) {
                // 双击复位：单独一个 detector。捏合要越过触摸 slop 才成立，
                // 与双击互不干扰。
                detectTapGestures(onDoubleTap = {
                    val size = canvasSize.value
                    if (size.width > 0 && size.height > 0) {
                        viewport.value = PlotViewport.default(
                            size.width.toFloat(),
                            size.height.toFloat(),
                            contentInset.toPx()
                        )
                    }
                })
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
            val vp = viewport.value ?: return@Canvas
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            if (vp.xSpan <= 0.0 || vp.ySpan <= 0.0) return@Canvas
            val content = PlotViewport.contentBounds(size.width, size.height, contentInset.toPx())

            // ---- 网格与刻度：步长算法与 SVG 用同一套（niceStep/ticks） ----
            val xTicks = FunctionSampler.ticks(
                vp.xMin, vp.xMax, FunctionSampler.niceStep(vp.xSpan, target = 8)
            )
            val yTicks = FunctionSampler.ticks(
                vp.yMin, vp.yMax, FunctionSampler.niceStep(vp.ySpan, target = 6)
            )
            xTicks.forEach { x ->
                val px = vp.xToPx(x, content).toFloat()
                drawLine(gridColor, Offset(px, content.top), Offset(px, content.bottom), 1.dp.toPx())
            }
            yTicks.forEach { y ->
                val py = vp.yToPx(y, content).toFloat()
                drawLine(gridColor, Offset(content.left, py), Offset(content.right, py), 1.dp.toPx())
            }

            // ---- 坐标轴：0 在窗口内就画在 0 处，否则贴边（与 SVG 导出同一口径，
            //      保证任何视口下都有一条轴可读） ----
            val hasXAxis = vp.yMin <= 0.0 && vp.yMax >= 0.0
            val hasYAxis = vp.xMin <= 0.0 && vp.xMax >= 0.0
            val axisY = if (hasXAxis) {
                vp.yToPx(0.0, content).toFloat()
            } else {
                content.bottom
            }.coerceIn(content.top, content.bottom)
            val axisX = if (hasYAxis) {
                vp.xToPx(0.0, content).toFloat()
            } else {
                content.left
            }.coerceIn(content.left, content.right)
            drawLine(axisColor, Offset(content.left, axisY), Offset(content.right, axisY), 1.6.dp.toPx())
            drawLine(axisColor, Offset(axisX, content.top), Offset(axisX, content.bottom), 1.6.dp.toPx())

            // ---- 刻度数字 ----
            // 贴着绘图区边框的轴把数字翻到另一侧，保证标签仍在可见区域内。
            val gap = 8.dp.toPx()
            val axisAtBottom = axisY > content.bottom - 24.dp.toPx()
            xTicks.forEach { x ->
                if (abs(x) < 1e-9 && hasYAxis) return@forEach
                val layout = textMeasurer.measure(
                    AnnotatedString(FunctionSampler.formatTick(x)), labelStyle
                )
                val left = (vp.xToPx(x, content).toFloat() - layout.size.width / 2f)
                    .coerceIn(content.left, (content.right - layout.size.width).coerceAtLeast(content.left))
                val top = if (axisAtBottom) axisY - gap - layout.size.height else axisY + gap
                drawText(
                    layout,
                    topLeft = Offset(
                        left,
                        top.coerceIn(content.top, (content.bottom - layout.size.height).coerceAtLeast(content.top))
                    )
                )
            }
            yTicks.forEach { y ->
                if (abs(y) < 1e-9 && hasXAxis) return@forEach
                val layout = textMeasurer.measure(
                    AnnotatedString(FunctionSampler.formatTick(y)), labelStyle
                )
                val fitsLeft = axisX - gap - layout.size.width >= content.left
                val left = if (fitsLeft) axisX - gap - layout.size.width else axisX + gap
                val top = (vp.yToPx(y, content).toFloat() - layout.size.height / 2f)
                    .coerceIn(content.top, (content.bottom - layout.size.height).coerceAtLeast(content.top))
                drawText(layout, topLeft = Offset(left, top))
            }
            // 原点只写一个 0（两条轴各写一次就是两个数字叠在一起）
            if (hasXAxis && hasYAxis) {
                val layout = textMeasurer.measure(AnnotatedString("0"), labelStyle)
                val left = if (axisX - gap - layout.size.width >= 0f) {
                    axisX - gap - layout.size.width
                } else {
                    axisX + gap
                }
                drawText(
                    layout,
                    topLeft = Offset(
                        left,
                        (axisY + gap).coerceIn(
                            content.top,
                            (content.bottom - layout.size.height).coerceAtLeast(content.top)
                        )
                    )
                )
            }

            // ---- 曲线：与 SVG 共用采样与断线判据，只是画在 Compose 画布上 ----
            // 显函数、极坐标、隐函数都走 CurveSampler，三条路只有采样方式不同，
            // 「断在哪、去重到多少像素」完全一致。
            val thetaMax = polarThetaMax(vp)
            rows.forEachIndexed { index, row ->
                val curve = row.curve ?: return@forEachIndexed
                val segments = CurveSampler.segments(
                    curve = curve,
                    xMin = vp.xMin,
                    xMax = vp.xMax,
                    yMin = vp.yMin,
                    yMax = vp.yMax,
                    mapX = { x -> vp.xToPx(x, content) },
                    mapY = { y -> vp.yToPx(y, content) },
                    thetaMin = 0.0,
                    thetaMax = thetaMax
                )
                if (segments.isEmpty()) return@forEachIndexed
                val path = Path()
                segments.forEach { segment ->
                    segment.forEachIndexed { pointIndex, point ->
                        if (pointIndex == 0) {
                            path.moveTo(point.x.toFloat(), point.y.toFloat())
                        } else {
                            path.lineTo(point.x.toFloat(), point.y.toFloat())
                        }
                    }
                }
                drawPath(
                    path = path,
                    color = colors[index % colors.size],
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }

    }
}

/** 一行表达式输入：颜色标识 + 文本框 + 删掉这条。 */
@Composable
internal fun CurveRowEditor(
    row: CurveRow,
    color: Color,
    removable: Boolean,
    onTextChange: (String) -> Unit,
    onRemove: () -> Unit,
    onPositioned: (LayoutCoordinates) -> Unit = {}
) {
    val spacing = LocalAppSpacing.current
    val colorDescription = stringResource(R.string.plotter_curve_color)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.xs)
            .onGloballyPositioned(onPositioned)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm)
        ) {
            // 颜色点：与画布上那条曲线同色，四条一起画时不用猜哪条是哪条
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(color)
                    .semantics { contentDescription = colorDescription }
            )
            AppTextField(
                value = row.text,
                onValueChange = onTextChange,
                label = stringResource(R.string.plot_dialog_expressions),
                helper = stringResource(R.string.plot_dialog_curve_hint),
                singleLine = false,
                error = row.error,
                modifier = Modifier.weight(1f)
            )
            if (removable) {
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.plotter_remove_curve_named, row.text)
                    )
                }
            }
        }
    }
}

/**
 * 一行的编辑状态。
 *
 * [curve] 与 [error] 互斥：解析不通过时**不画这条**，并把原因摆在输入框
 * 下面——用户改完立刻就能看到曲线回来，中间不需要点任何按钮。
 * 存的是 [PlotCurve] 而不是求值器：极坐标要按 θ 采样、隐函数要按网格求
 * 等值线，只有知道「是哪一种曲线」才能选对采样方式。
 */
internal data class CurveRow(
    val text: String,
    val curve: PlotCurve?,
    val error: String?
)

/** 空表达式不算错（用户刚点「再加一条」）；写错的才报，且报原文原因。 */
internal fun curveRowOf(text: String, context: android.content.Context): CurveRow {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return CurveRow(text, null, null)
    return try {
        CurveRow(text, PlotCurve.parse(trimmed), null)
    } catch (error: IllegalArgumentException) {
        CurveRow(
            text,
            null,
            context.getString(R.string.plotter_expression_error, expressionErrorMessage(context, error))
        )
    }
}

internal enum class ExpressionErrorKind {
    LENGTH,
    CONTROL_CHARACTER,
    DEPTH,
    EMPTY_RHS,
    EMPTY_LHS,
    PARENS,
    UNKNOWN_NAME,
    UNSUPPORTED_FUNCTION,
    TWO_ARGUMENT,
    ONE_ARGUMENT,
    POLAR_VARIABLE,
    INCOMPLETE,
    NUMBER,
    SYMBOL,
    GENERIC
}

@StringRes
internal fun expressionErrorResource(error: IllegalArgumentException): Int = when (expressionErrorKind(error)) {
    ExpressionErrorKind.LENGTH -> R.string.plotter_error_too_long
    ExpressionErrorKind.CONTROL_CHARACTER -> R.string.plotter_error_control_character
    ExpressionErrorKind.DEPTH -> R.string.plotter_error_nesting
    ExpressionErrorKind.EMPTY_RHS -> R.string.plotter_error_empty_rhs
    ExpressionErrorKind.EMPTY_LHS -> R.string.plotter_error_empty_lhs
    ExpressionErrorKind.PARENS -> R.string.plotter_error_parentheses
    ExpressionErrorKind.UNKNOWN_NAME -> R.string.plotter_error_unknown_name
    ExpressionErrorKind.UNSUPPORTED_FUNCTION -> R.string.plotter_error_unsupported_function
    ExpressionErrorKind.TWO_ARGUMENT -> R.string.plotter_error_two_arguments
    ExpressionErrorKind.ONE_ARGUMENT -> R.string.plotter_error_one_argument
    ExpressionErrorKind.POLAR_VARIABLE -> R.string.plotter_error_polar_variable
    ExpressionErrorKind.INCOMPLETE -> R.string.plotter_error_incomplete
    ExpressionErrorKind.NUMBER -> R.string.plotter_error_number
    ExpressionErrorKind.SYMBOL -> R.string.plotter_error_symbol
    ExpressionErrorKind.GENERIC -> R.string.plotter_error_generic
}

internal fun expressionErrorMessage(context: android.content.Context, error: IllegalArgumentException): String =
    context.getString(expressionErrorResource(error))

internal fun expressionErrorKind(error: IllegalArgumentException): ExpressionErrorKind = when {
    error.message?.contains("太长了") == true -> ExpressionErrorKind.LENGTH
    error.message?.contains("控制字符") == true -> ExpressionErrorKind.CONTROL_CHARACTER
    error.message?.contains("等号右边是空的") == true -> ExpressionErrorKind.EMPTY_RHS
    error.message?.contains("等号左边是空的") == true -> ExpressionErrorKind.EMPTY_LHS
    error.message?.contains("括号没有配对") == true -> ExpressionErrorKind.PARENS
    error.message?.contains("嵌套太深") == true -> ExpressionErrorKind.DEPTH
    error.message?.contains("不认识的名称") == true -> ExpressionErrorKind.UNKNOWN_NAME
    error.message?.contains("暂不支持函数") == true -> ExpressionErrorKind.UNSUPPORTED_FUNCTION
    error.message?.contains("需要两个参数") == true -> ExpressionErrorKind.TWO_ARGUMENT
    error.message?.contains("只接受一个参数") == true -> ExpressionErrorKind.ONE_ARGUMENT
    error.message?.contains("极坐标的 r") == true -> ExpressionErrorKind.POLAR_VARIABLE
    error.message?.contains("表达式在这里就结束了") == true -> ExpressionErrorKind.INCOMPLETE
    error.message?.contains("不是一个数") == true -> ExpressionErrorKind.NUMBER
    error.message?.contains("看不懂") == true -> ExpressionErrorKind.SYMBOL
    else -> ExpressionErrorKind.GENERIC
}

internal const val PLOT_CONTENT_INSET_DP = 2.5f

internal fun plotContentInset(): Dp = PLOT_CONTENT_INSET_DP.dp

/**
 * 画布上极坐标的 θ 上界：`max(2π, 视口 x 跨度)`。
 *
 * 取舍：没有单独的 θ 输入框，而 θ 范围又必须有个说法。取 2π 保证玫瑰线、
 * 心形线在一个周期内闭合；视口拉宽（用户明显想「看多圈」）时跟着变宽，
 * 于是 `r=cos(θ/3)` 这种要 6π 才闭合的曲线把图画缩小就能看全——比再加
 * 一个控件更省事，也不用解释「θ 范围」这个学生还没建立的概念。
 *
 * 代价：`CurveSampler` 的极坐标采样固定 720 步，θ 范围越宽每圈越粗；
 * 周期曲线会重复画几遍（视觉上看不出来，只是多算一点）。
 */
private fun polarThetaMax(viewport: PlotViewport): Double =
    maxOf(2.0 * Math.PI, viewport.xSpan)
