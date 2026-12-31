package com.mistakebook.ui.common

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import android.os.SystemClock
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import android.graphics.BitmapFactory
import androidx.collection.LruCache
import com.mistakebook.R
import com.mistakebook.math.MathRenderer
import com.mistakebook.math.MathWrap
import com.mistakebook.markdown.MarkdownParser

/**
 * Markdown / MinerU 文本渲染：支持标题、加粗斜体、列表、引用、代码、表格、图片与 LaTeX 公式。
 *
 * 公式相关的三条硬规则（都踩过）：
 * 1. **所有公式先渲染完再交给 Text 排版**。InlineTextContent 的 lambda 是在 Text 的布局过程中
 *    执行的，在里面挂 produceState 会导致位图异步到位后占位框不重新测量，公式永远空白。
 * 2. **按字号等比缩放**（目标字号 / 渲染字号），而不是按包围盒高度。这样公式里的字母数字与
 *    正文中文同号，公式之间大小关系也一致。
 * 3. **超过行高的公式单独占一行**。行内内容撑破行框会与上下行重叠；过高的分式必须提成块级。
 */
@Composable
fun RichText(
    text: String,
    mathRenderer: MathRenderer,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = LocalTextStyle.current,
    color: Color = MaterialTheme.colorScheme.onSurface,
    /**
     * 回调：**KaTeX 渲染失败**的公式原文集合。
     *
     * 渲染失败时 `mathCache` 里对应项是 `null`，等于是白捡一份权威判定——
     * 比我们自己用正则猜「这条公式大概会失败」准得多。
     * 文本体检（`TextAudit`）拿它来报「KaTeX 解析失败」这类问题。
     *
     * 默认空实现，调用方不关心就不必传。
     */
    onMathFailures: (Set<String>) -> Unit = {},
    /**
     * 是否为流式输出（聊天正文生成中）。
     *
     * 流式期间两条规则与静态文本不同：
     * 1. **未闭合的 `$$` 块不显示源码**——半截公式先隐藏，等配对符到齐再渲染；
     * 2. **已闭合但位图未就绪的公式不回退显示 latex**——只留等宽占位，
     *    避免"先闪源码、再跳成公式"的排版跳动。
     *
     * 静态文本（编辑页/详情页/历史消息）保持原行为：失败与半截内容显示源码，
     * 那是文本体检和可读性的兜底。
     */
    streaming: Boolean = false,
    /**
     * 公式**渲染失败**时是否回退显示 LaTeX 源码（v0.0.57）。
     *
     * 默认 true（编辑页 / 详情页的旧行为）。聊天气泡传 false：用户反馈
     * 「流式渲染正常，结束后显示原始源码」——根因就是失败分支在
     * `streaming=false` 时把 `\frac{...}` 原样摊出来。聊天里给一句
     * 「公式无法渲染」比糊一段源码更不刺眼，源码仍可通过 onMathFailures 上报体检。
     */
    showFailedMathSource: Boolean = true,
    /**
     * **是否暂缓公式渲染**（滚动中用）。
     *
     * 公式渲染是「WebView 往返 + 等帧 + 长卷光栅化」，整段跑在主线程上。
     * 滚动期间做这件事，掉帧就是用户说的「卡卡的」。
     *
     * 暂缓期间公式显示占位（版式先稳住），滚动停下来后立刻补渲染，
     * **最终一定是渲染好的真公式**，不会降级成源码或静态图。
     *
     * 命中缓存的公式不受影响：缓存里的位图是纯内存查表，照常显示。
     */
    renderDeferred: Boolean = false
) {
    // 走缓存：item 滑出视口销毁后滑回来不再重解（列表滑动卡顿的主因之一）。
    // 流式期间调用方（MessageBubble）已按 100ms 防抖喂入文本（见 streamTextDebounced），
    // 这里保持同步 parseCached：滑回视口的 item 直接命中缓存，主线程零重解析。
    val blocks = remember(text) { MarkdownParser.parseCached(text) }
    val density = LocalDensity.current
    val targetFontPx = with(density) { style.fontSize.toPx() }

    // 块级公式的**换行预算**（字符数）：按屏幕宽与目标字号估算，
    // 与下面 collectMathKeys / 渲染处共用同一参数，保证缓存键一致。
    // 超长公式主动拆成多行各自渲染，而不是整条等比压小（用户反馈「渲染出来很小」）。
    val screenWidthPx = with(density) {
        LocalConfiguration.current.screenWidthDp.dp.toPx()
    }
    val maxMathChars = remember(screenWidthPx, targetFontPx) {
        estimateMaxMathChars(screenWidthPx, targetFontPx)
    }

    val mathKeys = remember(blocks, maxMathChars) { collectMathKeys(blocks, maxMathChars) }
    val requests = remember(mathKeys) {
        mathKeys.map { key ->
            val display = key.startsWith("d:")
            val run = key.startsWith("r:")
            val raw = key.substring(2)
            val target = if (run) "\\begin{aligned}$raw\\end{aligned}" else raw
            Triple(key, target, !run && display)
        }
    }
    // 按 MathRenderer 实例保留已渲染位图；流式文本变化时只补新公式，旧公式不会闪回占位态。
    val renderedMath = remember(mathRenderer) {
        mutableStateMapOf<String, com.mistakebook.math.RenderedMath?>()
    }
    val cachedMath = remember(mathRenderer, requests) { mathRenderer.cachedOf(requests) }

    // ---- 渲染循环**绝不随 requests 重启**（流式「一卡一卡」的根因）----
    //
    // 早先渲染协程直接挂在以 requests 为键的 effect 上：流式文本每长一段
    // （防抖后约 100ms 一次），blocks → mathKeys → requests 就换一批新键，
    // effect 被取消重启。而 renderAll 是「WebView 往返 + 等帧 + 抓长卷
    // 切图」的慢操作，挂在 awaitFrame / evaluateJavascript 上时被取消，
    // 整批结果全部丢弃（切片与缓存写入都在挂起点之后）。于是每闭合一个
    // 新公式，上一批渲染进度作废重来——用户看到的就是「同一段回答里
    // 输出一卡一卡」，而历史消息（text 不变）从不卡。
    //
    // 现在拆成两段：requests 变化只更新队列（SideEffect，同步、零打断）；
    // 渲染循环是挂在 mathRenderer 上的长协程，积压的中间帧被自动覆盖、
    // 永远只渲染最新一批，且**任何一次渲染都不再被打断**。
    val mathQueue = remember(mathRenderer) {
        MutableStateFlow<List<Triple<String, String, Boolean>>>(emptyList())
    }
    // 暂缓开关：滚动中为 true。用 StateFlow 而不是直接读参数，
    // 是为了让渲染协程能在挂起状态下等它翻转（参数变化不重启协程）。
    //
    // **必须按「本块」记，不能按 mathRenderer 记**：同一个 MathRenderer
    // 被复习页的题干/选项/答案/解析与聊天气泡共用，而暂缓与否是**每块自己的**。
    // 早先写成 `remember(mathRenderer)` 时，聊天里任意一个气泡重组一次
    // 就会把共享的开关拨回 false，复习页滚动中的公式**照样被渲染**——
    // 暂缓形同虚设。
    val deferRender = remember { MutableStateFlow(false) }
    SideEffect { deferRender.value = renderDeferred }
    SideEffect { mathQueue.value = requests }
    LaunchedEffect(mathRenderer) {
        // StateFlow 天然只保留最新值：collect 处理完当前批之后一定读到
        // 最新一批，中间帧自动被覆盖——不要再套任何合并算子（协程库
        // 对 StateFlow 上的这类算子标了 error 级弃用）。
        mathQueue.collect { latest ->
            // 先把 renderer 级缓存里已有的条目补进本地图（滑回视口的
            // item、同屏另一条消息渲染过的公式，都不必再过一遍 WebView）。
            renderedMath.putAll(mathRenderer.cachedOf(latest))
            var pending = mathPendingOf(latest, renderedMath)
            var attempt = 0
            while (pending.isNotEmpty()) {
                // 滚动中不抢主线程：等滚动停下来再渲染。
                // 期间公式保持占位（版式稳定），不会闪源码。
                if (deferRender.value) {
                    deferRender.first { !it }
                    pending = mathPendingOf(latest, renderedMath)
                    continue
                }
                val result = mathRenderer.renderAll(pending)
                renderedMath.putAll(result)
                val failedKeys = result.filterValues { it == null }.keys
                if (failedKeys.isEmpty() || attempt >= MAX_RENDER_ATTEMPTS - 1) break
                attempt++
                delay(RETRY_DELAY_MS * attempt)
                pending = latest.filter { it.first in failedKeys && it.first !in renderedMath }
            }
        }
    }
    // 合并已渲染位图；流式文本变化时旧公式不退回占位态。
    val mathCache = renderedMath + cachedMath

    val mathFailures = remember(mathCache, mathKeys) {
        mathCache.filterKeys { it in mathKeys }
            .filterValues { it == null }.keys
            .mapNotNull { key -> if (key.length > 2) key.substring(2) else null }
            .toSet()
    }
    LaunchedEffect(mathFailures) { onMathFailures(mathFailures) }

    // 把渲染失败的公式回传给调用方，供文本体检（TextAudit）使用。
    // 失败时 cache 里对应项是 `null` —— 这是 **KaTeX 自己的判定**，
    // 比用正则猜「这条公式大概会失败」准得多，也省掉一次额外渲染。

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownParser.Block.Heading -> InlineText(
                    text = block.text,
                    mathCache = mathCache,
                    targetFontPx = targetFontPx,
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                    color = color,
                    modifier = Modifier.padding(top = 4.dp),
                    showSourceFallback = !streaming && showFailedMathSource
                )

                is MarkdownParser.Block.Paragraph -> InlineText(
                    text = block.text,
                    mathCache = mathCache,
                    targetFontPx = targetFontPx,
                    style = style,
                    color = color,
                    showSourceFallback = !streaming && showFailedMathSource
                )

                is MarkdownParser.Block.ListItem -> Row(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = block.marker,
                        style = style,
                        color = color,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    InlineText(
                        text = block.text,
                        mathCache = mathCache,
                        targetFontPx = targetFontPx,
                        style = style,
                        color = color,
                        modifier = Modifier.weight(1f),
                        showSourceFallback = !streaming && showFailedMathSource
                    )
                }

                is MarkdownParser.Block.Quote -> Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(20.dp)
                            .background(MaterialTheme.colorScheme.outline)
                    )
                    Spacer(Modifier.width(8.dp))
                    InlineText(
                        text = block.text,
                        mathCache = mathCache,
                        targetFontPx = targetFontPx,
                        style = style.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        showSourceFallback = !streaming && showFailedMathSource
                    )
                }

                is MarkdownParser.Block.Code -> CodeBlock(
                    text = block.text,
                    language = block.language
                )

                // ```svg 围栏：渲染成图形而不是等宽文本。
                // 详情页与对话页共用 RichText，这里接一次两处都生效。
                is MarkdownParser.Block.Svg -> SvgBlock(
                    source = block.source,
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                // ```html 围栏（v0.0.57）：WebView 渲染，不再当源码文本。
                // streaming 透传给高度口径（流式只增不减，见 HtmlBlock）。
                is MarkdownParser.Block.Html -> HtmlBlock(
                    source = block.source,
                    streaming = streaming,
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                is MarkdownParser.Block.Table -> TableBlock(
                    block = block,
                    mathCache = mathCache
                )

                is MarkdownParser.Block.Image -> ImageBlock(
                    path = block.path,
                    alt = block.alt
                )

                is MarkdownParser.Block.Math -> if (block.complete) {
                    // 超长公式主动换行：每个短片段单独一张公式图、单独一行，
                    // 都能按目标字号完整渲染。collectMathKeys 用同一函数同一
                    // maxMathChars 生成键，两边必然一致。
                    MathWrap.splitForDisplay(block.latex, maxMathChars).forEach { segment ->
                        val key = "d:$segment"
                        MathImage(
                            latex = segment,
                            rendered = mathCache[key],
                            // 渲染中（键还没进缓存）只留占位，**不闪源码**；
                            // 渲染失败（缓存里是 null）才回退源码——用户反馈
                            // 「渲染后再显示」：先看到版式稳定的位置，公式到位即换。
                            pending = !mathCache.containsKey(key),
                            targetFontPx = targetFontPx,
                            display = true,
                            centered = true,
                            color = color,
                            showSourceFallback = !streaming && showFailedMathSource
                        )
                    }
                } else if (streaming) {
                    // 未闭合的 `$$`：流式中先隐藏，配对符到齐后自然变成完整块渲染。
                    // 静态文本仍显示源码（原行为，见 [RichText] 的 streaming 说明）。
                } else {
                    Text(
                        text = "\$\$${block.latex}",
                        style = style,
                        color = color,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                MarkdownParser.Block.Rule -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }
}

private fun collectMathKeys(blocks: List<MarkdownParser.Block>, maxMathChars: Int): List<String> {
    val keys = linkedSetOf<String>()
    blocks.forEach { block ->
        when (block) {
            // 块级公式按与渲染处**完全相同**的拆行函数生成键：
            // 拆行后的每个片段一把独立键。参数不同就会键不一致——
            // 渲染处拿着收集处没请求过的键查缓存，公式永远停在占位态。
            is MarkdownParser.Block.Math -> if (block.complete) {
                MathWrap.splitForDisplay(block.latex, maxMathChars).forEach { keys += "d:$it" }
            }
            is MarkdownParser.Block.Paragraph -> keys += segmentMathKeys(block.text)
            // 标题里的行内公式也要渲染（v0.0.51 用例 B2：Heading 之前不走
            // 行内解析，$…$ 连定界符一起原样显示）；键必须与渲染处一致
            is MarkdownParser.Block.Heading -> keys += segmentMathKeys(block.text)
            is MarkdownParser.Block.ListItem -> keys += segmentMathKeys(block.text)
            is MarkdownParser.Block.Quote -> keys += segmentMathKeys(block.text)
            // 表格单元格里的行内公式也要渲染：键与 [TableBlock] 里取的完全一致
            // （都用 [parseInline] 切出来的 [InlineSpan.Math]）。
            is MarkdownParser.Block.Table -> block.rows.forEach { row ->
                row.forEach { cell -> keys += segmentMathKeys(cell) }
            }
            else -> Unit
        }
    }
    return keys.toList()
}

/**
 * 差分：请求清单里哪些条目**还没渲染过**（纯函数，可单测）。
 *
 * [rendered] 里已有的条目——包括值为 null 的**渲染失败**条目——一律视为
 * 已处理，不再排队：失败重试由渲染循环的 attempt 分支负责，
 * 差分若把失败项也捞回来，流式期间每一帧都会重排整批失败公式，
 * WebView 永远轮不到空闲。
 * 提到顶层 internal 是为了让 JVM 单测能引用（测试源集看不到 private）。
 */
internal fun mathPendingOf(
    requests: List<Triple<String, String, Boolean>>,
    rendered: Map<String, *>
): List<Triple<String, String, Boolean>> =
    requests.filter { it.first !in rendered }

/**
 * 估算块级公式的换行预算：一行最多多少个字符还不会被 [MathLayout.fit] 压小。
 *
 * ## 推导
 *
 * KaTeX 数学字体的平均字符宽约 0.5 em（斜体字母略宽、数字略窄，取中）。
 * 屏幕可用宽度打 84 折——RichText 的调用方（气泡、卡片）各有左右边距，
 * 这里是保守估计，宁可早拆也不要拆晚了被 fit 收缩。
 *
 * `availPx / (0.5 * fontPx)` 即「按正文字号一行能塞多少个数学字符」。
 * 夹在 [MIN, MAX] 之间：太紧会把正常长度的公式也拆碎，太松则长公式仍会被压小。
 *
 * 纯函数、可单测；两个单位都是像素，不涉及 density 换算。
 */
private fun estimateMaxMathChars(screenWidthPx: Float, targetFontPx: Float): Int {
    if (screenWidthPx <= 0f || targetFontPx <= 0f) return 60
    val chars = (screenWidthPx * AVAILABLE_WIDTH_RATIO) / (CHAR_WIDTH_EM * targetFontPx)
    return chars.roundToInt().coerceIn(24, 90)
}

/** 屏幕可用宽度占整屏的比例（扣除气泡/卡片边距的保守估计）。 */
private const val AVAILABLE_WIDTH_RATIO = 0.84f

/** KaTeX 数学字体平均字符宽度（相对字号）。 */
private const val CHAR_WIDTH_EM = 0.5f

/** 与 InlineRow 保持一致：逐个行内公式单独作为 key；`\[..\]` 走 display 前缀。 */
private fun segmentMathKeys(text: String): List<String> =
    parseInline(text).filterIsInstance<InlineSpan.Math>()
        .map { mathKey(it) }

/** 公式的缓存键前缀：display 定界符 `\[..\]` 与块级 `$$` 共用 `d:` 渲染尺寸。 */
internal fun mathKey(span: InlineSpan.Math): String =
    if (span.display) "d:${span.latex}" else "i:${span.latex}"

/**
 * 一张表格。
 *
 * 单元格用**纯 [Text]** 而非 [RichText]：公式渲染要 WebView 往返 + 位图，
 * 而表格单元格宽度固定且很窄，塞一张公式图进去必然被压到看不清甚至溢出错位。
 *
 * 提示词已要求模型不要在表格里写 LaTeX（见 `ChatPrompts.SYSTEM`），
 * 但模型不一定听。所以这里加一层兜底：把单元格里的 `$…$` **降级成可读的纯文本**，
 * 而不是原样显示美元符号包着的源码。
 *
 * 注意是**降级**不是渲染——`$\frac{1}{2}$` 变成 `1/2`，
 * 至少用户看得懂内容，好过看到 `$\frac{1}{2}$` 这串噪声。
 */
/**
 * 图片块：**只有能确认可加载时才交给 Coil**。
 *
 * 本地绝对路径在文件不存在 / 不可读时直接给占位，不把异常路径丢进解码
 * 链路。旧版生图结果曾把 `![](/data/user/0/.../p_xxx.png)` 写进正文，
 * 这类引用是「点开某个会话就闪退」被怀疑的来源——即便它不是根因，
 * 让渲染对坏路径免疫也不亏。
 */
@Composable
private fun ImageBlock(path: String, alt: String) {
    val usable = remember(path) {
        when {
            path.isBlank() -> false
            path.startsWith("http", ignoreCase = true) -> true
            path.startsWith("content://", ignoreCase = true) -> true
            path.startsWith("file://", ignoreCase = true) -> true
            else -> java.io.File(path).isFile
        }
    }
    if (!usable) {
        Text(
            text = stringResource(R.string.richtext_image_unavailable),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.extraSmall)
                .padding(8.dp)
        )
        return
    }
    // 显式解析尺寸（T3）：不固定尺寸的图片在加载完成后高度从 0 跳到实际值，
    // 流式期间会把整列 measure 抖一遍。先按 16:9 估高占位、加载后稳定，
    // Coil 的 FillWidth + 明确高度约束让 measure 一次到位。
    val previewHeight = remember(path) {
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                opts.outHeight.toFloat() / opts.outWidth
            } else null
        }.getOrNull() ?: (9f / 16f)
    }.coerceIn(0.4f, 2.5f)
    AsyncImage(
        model = path,
        contentDescription = alt,
        contentScale = ContentScale.FillWidth,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(previewHeight)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    )
}

@Composable
private fun TableBlock(
    block: MarkdownParser.Block.Table,
    mathCache: Map<String, com.mistakebook.math.RenderedMath?>
) {
    val columnCount = block.rows.maxOf { it.size }.coerceAtLeast(1)
    // 单元格字号比正文小，公式目标字号也要跟着小，
    // 否则表格里的公式会比正文还大，喧宾夺主。
    val density = LocalDensity.current
    val cellFontPx = with(density) { MaterialTheme.typography.bodySmall.fontSize.toPx() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
    ) {
        block.rows.forEachIndexed { rowIndex, row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                for (column in 0 until columnCount) {
                    TableCell(
                        raw = row.getOrElse(column) { "" },
                        mathCache = mathCache,
                        targetFontPx = cellFontPx,
                        header = rowIndex == 0,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    )
                }
            }
            if (rowIndex < block.rows.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/**
 * 一个表格单元格。
 *
 * ## 为什么单元格里的公式要**真的渲染**
 *
 * 早先这里用纯 [Text] + [tableCellToPlainText]（把 `$x$` 降级成 `x`、
 * `\frac{1}{2}` 降级成 `1/2`）。看上去「至少能看懂」，但用户要的是公式本身——
 * 分数、上下标、根号一降级就全丢了，表格也就失去了它该有的信息量。
 *
 * 现在走 [InlineRow] 的完整行内渲染路径：文字照常，公式出位图。
 * 单元格窄，公式会被 [com.mistakebook.math.MathLayout.fit] 等比压到格子宽度内——
 * 比降级成源码强得多。
 *
 * 键的来源与 [collectMathKeys] 完全一致（都用 [parseInline] 切出的
 * [InlineSpan.Math] 经 [mathKey] 生成），所以渲染处拿到的键一定被请求过。
 */
@Composable
private fun TableCell(
    raw: String,
    mathCache: Map<String, com.mistakebook.math.RenderedMath?>,
    targetFontPx: Float,
    header: Boolean,
    modifier: Modifier = Modifier
) {
    val spans = remember(raw) { tableCellSpans(raw) }
    InlineRow(
        spans = spans,
        mathCache = mathCache,
        targetFontPx = targetFontPx,
        style = MaterialTheme.typography.bodySmall.copy(
            fontWeight = if (header) FontWeight.Medium else null
        ),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
    )
}

/**
 * 表格单元格的行内片段。
 *
 * 用 [parseInline] 切出「文字 / 公式 / 图片」，公式原样保留（交给 KaTeX），
 * 文字部分再过一遍 [tableCellToPlainText]（剥掉残留的 LaTeX 命令反斜杠、
 * 把 `\frac{1}{2}` 变成 `1/2`）。
 *
 * 纯函数，可单测。
 */
internal fun tableCellSpans(raw: String): List<InlineSpan> =
    parseInline(raw).map { span ->
        when (span) {
            is InlineSpan.Text -> span.copy(text = tableCellToPlainText(span.text))
            else -> span
        }
    }

/**
 * 表格单元格文本：剥掉 Markdown 强调与行内公式标记，并去掉 LaTeX 反斜杠命令。
 *
 * 纯函数，可单测。
 */
// 表格单元格清洗用的正则**必须是顶层常量**。
// 它们原本写在函数体里，于是每个单元格、每次重组都要重新编译 6 个 Regex——
// 一个 5×8 的表格就是 240 次编译，而流式输出每来一块都要重算一遍整张表。
private val RE_TABLE_DISPLAY_MATH = Regex("""\$\$([^$]+)\$\$""")
private val RE_TABLE_INLINE_MATH = Regex("""\$([^$]+)\$""")
// LaTeX 标准定界符：`\( ... \)` 与 `\[ ... \]`，内容同样只留可读部分
private val RE_TABLE_LATEX_INLINE = Regex("""\\\(([^)]+)\\\)""")
private val RE_TABLE_LATEX_DISPLAY = Regex("""\\\[([^\]]+)\\\]""")
private val RE_TABLE_CODE = Regex("""`+([^`]*)`+""")
private val RE_TABLE_FRAC = Regex("""\\d?frac\s*\{([^{}]*)\}\s*\{([^{}]*)\}""")
private val RE_TABLE_COMMAND = Regex("""\\([a-zA-Z]+)""")
private val RE_TABLE_BRACES = Regex("""\{([^}]*)\}""")

internal fun tableCellToPlainText(raw: String): String {
    var text = raw.trim()
    // 先取公式内容（`$x$` / `$$x$$`），把美元符号丢掉
    text = text.replace(RE_TABLE_DISPLAY_MATH, "$1")
    text = text.replace(RE_TABLE_INLINE_MATH, "$1")
    // LaTeX 定界符 `\(..\)` / `\[..\]`：同样只留内容
    text = text.replace(RE_TABLE_LATEX_INLINE, "$1")
    text = text.replace(RE_TABLE_LATEX_DISPLAY, "$1")
    // **落单的那个**也去掉。
    //
    // 流式输出到一半时表格单元格可能只收到 `$x^2`（闭合标记还没到），
    // 上面的正则要求成对，匹配不上。而单个 `$` 在纯文本里只会变成噪声。
    // 放到最后做，免得把已经配好对的公式内容里的 `$` 也吃掉。
    if (text.count { it == '$' } % 2 == 1) {
        text = text.replace("$", "")
    }
    // 强调标记：表格里不需要斜体/粗体语义，去掉反引号与星号
    text = text.replace(RE_TABLE_CODE, "$1")
    text = text.replace("**", "").replace("*", "")

    // **顺序要紧**：分式先转成可读形式，再剥剩下的命令反斜杠。
    // 反过来 `\frac{1}{2}` 会先变成 `frac{1}{2}`，那条规则就再也匹配不到了。
    text = text.replace(RE_TABLE_FRAC, "$1/$2")
    // 剩下的是识别不出的命令名，去掉反斜杠：`\alpha` → `alpha`
    text = text.replace(RE_TABLE_COMMAND, "$1")
    // 剩下的花括号在纯文本里没有意义，去掉
    text = text.replace(RE_TABLE_BRACES, "$1")
    return text.trim()
}

/** 一张公式图（独立成行）。display=true 用于 $$...$$，false 用于被提成的过高行内公式。 */
@Composable
private fun MathImage(
    latex: String,
    rendered: com.mistakebook.math.RenderedMath?,
    /** true = 渲染尚未完成（键还没进缓存），只留占位；false 且 rendered=null = 渲染失败，回退源码。 */
    pending: Boolean,
    targetFontPx: Float,
    display: Boolean,
    centered: Boolean,
    color: Color,
    /** 渲染失败时是否回退显示 latex 源码。流式时为 false，只留空白。 */
    showSourceFallback: Boolean = true
) {
    val image = rendered?.bitmap
    if (rendered != null && image != null) {
        val density = LocalDensity.current
        // 一层 BoxWithConstraints 同时拿宽度约束与对齐：原来是
        // Box → BoxWithConstraints → Box 三层，每张公式多两个布局节点，
        // 滚动进视口时都是要现量的。contentAlignment 直接给居中/左对齐。
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart
        ) {
            val maxWidthPx = constraints.maxWidth.toFloat()
            // 字母与正文**同大**（比例 1.0），但整体受高度上限约束。
            //
            // 这里踩过一次来回：先把上限去掉，想着「不压公式」，
            // 结果分式按全尺寸渲染，一行就占掉半屏——用户反馈「latex 太大」。
            // 正确取舍是用户要的那样：
            // **普通字母与汉字同大，天生高的结构（分式、大指数）整体适当缩小。**
            val ratio = com.mistakebook.math.MathLayout.MATH_LETTER_RATIO
            val maxH = if (display) com.mistakebook.math.MathLayout.displayMathMaxHeightPx(targetFontPx) else com.mistakebook.math.MathLayout.inlineMathMaxHeightPx(targetFontPx)
            val fitted = com.mistakebook.math.MathLayout.fit(
                bitmapW = image.width,
                bitmapH = image.height,
                srcFontPx = rendered.fontPx,
                targetFontPx = targetFontPx * ratio,
                maxWidthPx = maxWidthPx,
                maxHeightPx = maxH
            )
            val w = fitted.width.coerceAtLeast(1f)
            val h = fitted.height.coerceAtLeast(1f)
            // v0.0.58：双保险——理论上有 fit 的 maxWidthPx 就不会越界，
            // 但「公式右边被裁掉」是真实反馈过的bug，这里按约束再夹一次，
            // 宁可小一像素也不让图探出容器被 Card 的圆角裁掉。
            val safeW = w.coerceAtMost(maxWidthPx).coerceAtLeast(1f)
            val safeH = if (safeW < w) h * (safeW / w) else h
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = latex,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(
                    with(density) { safeW.toDp() },
                    with(density) { safeH.toDp() }
                )
            )
        }
    } else if (pending) {
        // 渲染中：留一个正文字号高度的占位，版式先稳住，公式到位后原地替换。
        // 不显示源码——「渲染后再显示」，避免先闪源码再跳公式的抖动。
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(LocalDensity.current) {
                    com.mistakebook.math.MathLayout.lineBoxPx(targetFontPx).toDp()
                })
        )
    } else if (showSourceFallback) {
        val err = com.mistakebook.math.MathRenderer.getLastError("d:$latex")
            ?: com.mistakebook.math.MathRenderer.getLastError("i:$latex")
            ?: com.mistakebook.math.MathRenderer.getLastError(latex)
        if (display) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.15f))
                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f), MaterialTheme.shapes.extraSmall)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (!err.isNullOrBlank()) "公式解析失败: $err" else "公式解析失败",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        text = latex,
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        } else {
            SelectionContainer {
                Text(
                    text = latex,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    } else if (!pending) {
        // 渲染失败且调用方不希望看到源码：给一句可见提示，别留空气。
        Text(
            text = stringResource(R.string.richtext_math_failed),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}


/**
 * 备注编辑器：看题时直接记思路。
 * 有内容时直接显示（走 RichText，公式也能渲染），点一下展开编辑；收起或确认时落库。
 */
@Composable
fun NoteEditor(
    note: String,
    mathRenderer: MathRenderer,
    onChange: (String) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    var editing by remember { mutableStateOf(note.isBlank()) }
    var draft by remember(note) { mutableStateOf(note) }

    if (!editing && note.isNotBlank()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraSmall)
                .clickable { editing = true; draft = note }
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                .padding(12.dp)
        ) {
            RichText(
                text = note,
                mathRenderer = mathRenderer,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = draft,
            onValueChange = {
                draft = it
                onChange(it)
            },
            placeholder = { Text(stringResource(R.string.edit_note_hint)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            maxLines = 10
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            if (note.isNotBlank()) {
                TextButton(onClick = {
                    draft = note
                    onChange(note)
                    onCommit()
                    editing = false
                }) { Text(stringResource(R.string.action_cancel)) }
            }
            TextButton(onClick = {
                onCommit()
                editing = false
            }) { Text(stringResource(R.string.action_confirm)) }
        }
    }
}

/**
 * 行内排版：文字与公式在同一个文本流里。
 *
 * 行高统一放大到能容下最常见的分式（约 2 倍字号），这样带公式的行不会和上下行重叠；
 * 更高的公式（长积分、大分式）按行高等比缩小，宁可小一点也不重叠。
 *
 * **宽度必须约束**：行内公式的占位框宽度一旦超过屏幕，Compose 不会裁剪也不会换行，
 * 公式直接被切掉右半截（用户看到「公式跑到屏幕外」）。
 * 所以每个公式都按可用宽度等比压缩——宁可变小，也不能缺笔画。
 */
@Composable
private fun InlineRow(
    spans: List<InlineSpan>,
    mathCache: Map<String, com.mistakebook.math.RenderedMath?>,
    targetFontPx: Float,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    /** 渲染未就绪时是否回退显示 latex 源码。流式时为 false，只留占位。 */
    showSourceFallback: Boolean = true
) {
    val density = LocalDensity.current

    // 行高统一放大到能容下最常见的分式（约 2 倍字号），这样带公式的行不会和上下行重叠。
    // 快速路径与完整路径共用同一套行高，视觉无差别。
    val lineHeightPx = com.mistakebook.math.MathLayout.lineBoxPx(targetFontPx)
    val lineHeight = remember(density, lineHeightPx) { with(density) { lineHeightPx.toDp().toSp() } }
    val baseStyle = remember(style, lineHeight) { style.copy(lineHeight = lineHeight) }

    // **快速路径**：没有行内公式 / 图片的段落是绝大多数（纯文字讲解、
    // 代码说明、列表项）。这种段落不需要 InlineTextContent，也不需要
    // BoxWithConstraints 的亚组合——直接一个 Text。
    //
    // 这不是微优化：LazyColumn 预取会把新 item 的组合安排在滚动帧内，
    // 每个段落一次亚组合 + 一张 inlineContent 表，一条十段的长回答
    // 就是十几份——用户反馈的「下一个回复的上边沿出现之前会明显卡顿」
    // 主要就是它。亚组合只留给真有公式的段落。
    if (spans.none { it is InlineSpan.Math || it is InlineSpan.Image }) {
        val annotated = remember(spans) {
            buildAnnotatedString {
                spans.forEach { span ->
                    if (span is InlineSpan.Text) {
                        withStyle(
                            SpanStyle(
                                fontWeight = if (span.bold) FontWeight.Bold else null,
                                fontStyle = if (span.italic) FontStyle.Italic else null,
                                fontFamily = if (span.code) FontFamily.Monospace else null
                            )
                        ) { append(span.text) }
                    }
                }
            }
        }
        Text(
            text = annotated,
            style = baseStyle,
            color = color,
            modifier = modifier.fillMaxWidth()
        )
        return
    }

    BoxWithConstraints(modifier = modifier) {
        // 可用宽度。留 2dp 余量，避免正好贴边时被父容器裁掉 1px。
        val availableWidthPx = (constraints.maxWidth - with(density) { 2.dp.toPx() })
            .coerceAtLeast(targetFontPx * 2f)

        val inlineMathMaxHeightPx = com.mistakebook.math.MathLayout.inlineMathMaxHeightPx(targetFontPx)

        val inlineContent = remember(spans, mathCache, lineHeightPx, availableWidthPx, targetFontPx) {
            buildMap<String, InlineTextContent> {
                spans.forEachIndexed { index, span ->
                    when (span) {
                        is InlineSpan.Math -> {
                            // `\[..\]` 用块级渲染缓存与更大的高度上限：
                            // display 公式（求和/积分/矩阵）按行内高度压就剩一线，没法看。
                            val key = mathKey(span)
                            val rendered = mathCache[key]
                            // 键不在缓存 = 还在渲染队列里，占位不闪源码；
                            // 缓存里是 null = 渲染失败，才回退源码（静态文本）。
                            val pending = !mathCache.containsKey(key)
                            val image = rendered?.bitmap
                            val maxHeightPx = if (span.display) {
                                com.mistakebook.math.MathLayout.displayMathMaxHeightPx(targetFontPx)
                            } else {
                                inlineMathMaxHeightPx
                            }
                            // 渲染失败时按一个正文字号的空位占位，
                            // 让回退出来的源码文字还能正常参与换行。
                            val fitted = if (rendered != null && image != null) {
                                com.mistakebook.math.MathLayout.fit(
                                    bitmapW = image.width,
                                    bitmapH = image.height,
                                    srcFontPx = rendered.fontPx,
                                    targetFontPx = com.mistakebook.math.MathLayout.letterTargetPx(targetFontPx),
                                    maxWidthPx = availableWidthPx,
                                    maxHeightPx = maxHeightPx
                                )
                            } else {
                                null
                            }
                            val w = fitted?.width ?: targetFontPx
                            // 占位高度一律不超行高：行内 display 公式（`\[..\]` 混排时）
                            // 的 3.2 倍上限高于行框 2.45 倍，超高会与上下行重叠。
                            val h = (fitted?.height ?: (targetFontPx * 0.9f))
                                .coerceAtMost(lineHeightPx)
                            put(
                                "math$index",
                                InlineTextContent(
                                    placeholder = Placeholder(
                                        // w/h 是**设备像素**，必须先 px -> dp 再 dp -> sp。
                                        // 直接 `w.toSp()` 相当于除了 fontScale 就当成了 sp，
                                        // 排版回推时再乘 fontScale*density → 占位框大了 density 倍
                                        //（约 3 倍），公式被挤在巨大空框的左上角。
                                        width = with(density) { w.toDp().toSp() },
                                        height = with(density) { h.toDp().toSp() },
                                        // 基线对齐（AboveBaseline），不能用 TextBottom：
                                        // 位图已按墨水包围盒裁齐，字母/上标这类**没有降部**
                                        // 的公式墨水底边就是基线；TextBottom 把底边贴到
                                        // 文字降部线（约低 0.2em），整条公式视觉上下沉——
                                        // 用户反馈的「公式下沉/位置偏移」正是它。
                                        // 高公式的顶边超出部分由 Compose 把行 ascent 撑大容纳，
                                        // 不会再探出行框被裁（「显示不全/被遮挡」）。
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline
                                    )
                                ) { _ ->
                                    if (image != null && fitted != null) {
                                        Image(
                                            bitmap = image.asImageBitmap(),
                                            contentDescription = span.latex,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.size(
                                                with(density) { w.toDp() },
                                                with(density) { h.toDp() }
                                            )
                                        )
                                    } else if (!pending && showSourceFallback) {
                                        // 只在**渲染失败**后回退源码；渲染中的占位框里不放字
                                        Text(
                                            text = span.latex,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1
                                        )
                                    } else if (!pending) {
                                        Text(
                                            text = stringResource(R.string.richtext_math_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    }
                                }
                            )
                        }

                        is InlineSpan.Image -> put(
                            "img$index",
                            InlineTextContent(
                                placeholder = Placeholder(
                                    width = 120.sp,
                                    height = 60.sp,
                                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextBottom
                                )
                            ) { _ ->
                                AsyncImage(
                                    model = span.path,
                                    contentDescription = span.alt,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        )

                        is InlineSpan.Text -> Unit
                    }
                }
            }
        }
        val annotated = remember(spans) {
            buildAnnotatedString {
                spans.forEachIndexed { index, span ->
                    when (span) {
                        is InlineSpan.Text -> withStyle(
                            SpanStyle(
                                fontWeight = if (span.bold) FontWeight.Bold else null,
                                fontStyle = if (span.italic) FontStyle.Italic else null,
                                fontFamily = if (span.code) FontFamily.Monospace else null
                            )
                        ) { append(span.text) }

                        is InlineSpan.Math -> appendInlineContent("math$index", "公式")

                        is InlineSpan.Image -> appendInlineContent("img$index", "图片")
                    }
                }
            }
        }
        Text(
            text = annotated,
            // 行高放大到能容下行内公式，否则带公式的行会压到上下行。
            // lineHeightPx 同样是像素，转换路径必须是 px -> dp -> sp，见上面 Placeholder 的注释。
            // 已统一提到 [baseStyle]（快速路径共用，视觉一致）。
            style = baseStyle,
            color = color,
            modifier = Modifier.fillMaxWidth(),
            inlineContent = inlineContent
        )
    }
}


/** 段落入口：文字与公式在同一个文本流里排版，不拆块、不逐公式占行。 */
@Composable
private fun InlineText(
    text: String,
    mathCache: Map<String, com.mistakebook.math.RenderedMath?>,
    targetFontPx: Float,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    /** 渲染未就绪时是否回退显示 latex 源码。流式时为 false，只留占位。 */
    showSourceFallback: Boolean = true
) {
    // 与 MarkdownParser.parseCached 同理：滑出视口再滑回不重解析。
    val spans = remember(text) { parseInlineCached(text) }
    InlineRow(
        spans = spans,
        mathCache = mathCache,
        targetFontPx = targetFontPx,
        style = style,
        color = color,
        modifier = modifier,
        showSourceFallback = showSourceFallback
    )
}

/**
 * 行内片段。
 *
 * 提到文件顶层（原来是 `private`）是为了让 [parseInline] 能被单测引用——
 * 测试源集看不到 `private`，而**测试里复制一份解析逻辑就等于没有测试**。
 */
sealed interface InlineSpan {
    data class Text(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val code: Boolean = false
    ) : InlineSpan

    /**
     * 行内公式。
     *
     * @param display true 表示 `\[...\]`（display 定界符）——按块级尺寸渲染，
     *   不走行内压缩。默认 false 对应 `$...$` 与 `\(...\)`。
     */
    data class Math(val latex: String, val display: Boolean = false) : InlineSpan
    data class Image(val path: String, val alt: String) : InlineSpan
}

private val inlineMath = Regex("\\$\\$([^$]+)\\$\\$|\\$([^$]+)\\$")
// 排版常量统一放在 com.mistakebook.math.MathLayout，屏幕与 PDF 共用同一套规则。
/**
 * 把一段文本解析成行内片段（文本 / 公式 / 图片，带粗斜体行内标记）。
 *
 * 提到文件顶层（原来 `private`）是为了可单测。见 [InlineSpan] 的说明。
 *
 * ## 性能：为什么不用 `substring` 逐段推进
 *
 * 原实现每轮循环做一次 `input.substring(cursor)`，而每轮只推进 1~2 个字符
 * ——长度 n 的段落要切 n 次、每次切 O(n)，合计 **O(n²) 次字符复制**。
 * 而流式期间这段代码每 500ms 对**每个段落**重跑一次。
 *
 * 现在改成按索引比较与切片，语义不变、分配降到 0。见下面几个局部函数。
 */
fun parseInline(input: String): List<InlineSpan> {
    val spans = mutableListOf<InlineSpan>()
    var cursor = 0
    var bold = false
    var italic = false
    var code = false
    val buffer = StringBuilder()

    fun flush() {
        if (buffer.isNotEmpty()) {
            spans += InlineSpan.Text(buffer.toString(), bold, italic, code)
            buffer.clear()
        }
    }

    /**
     * `input` 从 [cursor] 起的开头是否等于 [token]。
     *
     * ## 为什么不直接 `input.substring(cursor).startsWith(token)`
     *
     * 原来是每轮循环切一次剩余全文。而循环**每轮只推进 1~2 个字符**
     * （走 `else` 分支时只推进 1），于是长度 n 的段落要切 n 次、
     * 每次切出 O(n) 长度的串——**合计 O(n²) 次字符复制**。
     *
     * 纯文本段落（没有任何标记）是最坏情况：一段 2000 字的中文正文
     * 就是 2000 次、共约 200 万次字符复制。而这段代码在流式期间
     * 每 500ms 对**每个段落**重跑一次。
     *
     * 改成按索引比较：语义完全一致，分配降到 0。
     */
    fun startsWithAt(token: String): Boolean {
        if (cursor + token.length > input.length) return false
        for (i in token.indices) {
            if (input[cursor + i] != token[i]) return false
        }
        return true
    }

    /** `input` 从 [cursor] 起、到 [end]（不含）为止的子串。 */
    fun slice(from: Int, end: Int): String = input.substring(cursor + from, cursor + end)

    /** 从 [cursor] 起第一个出现 [ch] 的**相对**下标；找不到返回 -1。 */
    fun indexOfFrom(ch: Char, startRel: Int): Int =
        input.indexOf(ch, cursor + startRel) - cursor

    /**
     * 从 cursor + [startRel] 起找第一个 `$$`，返回其**相对 cursor** 的下标；找不到返回 -1。
     *
     * 等价于原实现的 `rest.indexOf("$$", startRel)`，其中 rest 是 `input.substring(cursor)`。
     */
    fun indexOfPairFrom(startRel: Int): Int {
        var i = cursor + startRel
        val last = input.length - 2
        while (i <= last) {
            if (input[i] == '$' && input[i + 1] == '$') return i - cursor
            i++
        }
        return -1
    }

    /**
     * 从 cursor + [startRel] 起找**配对的**单个 `$`，返回其相对 cursor 的下标；找不到返回 -1。
     *
     * ## 为什么不能简单地找「下一个 `$`」
     *
     * 模型经常写出这种形态（真机截图里的原话）：
     * ```
     * 由 $V_y = 10 V_x$ 求 $a$
     * ```
     * 而**外层又被 `$…$` 包住**时（行内公式的常见形态）：
     * ```
     * $\text{由 $V_y = 10 V_x$ 求 }a$
     * ```
     * 如果按「下一个 `$` 就是闭合符」来切，公式会被切成
     * `text{由 ` + `V_y = 10 V_x` + ` 求 }a` 三段——
     * 第一段是残缺的 `\text{`，KaTeX 直接失败，
     * 界面上就变成「黑体里冒出一串带字面 `$` 的东西」。
     *
     * ## 正确做法
     *
     * 遇到 `\text{` 时**跳到它配对的 `}`** 再继续找，
     * 这样 `\text{…}` 内部的 `$`（KaTeX 在 \text 里是合法的嵌套数学）不会被误当作闭合符。
     */
    fun indexOfDollarCloseFrom(startRel: Int): Int {
        var i = cursor + startRel
        while (i < input.length) {
            when {
                input[i] == '$' -> return i - cursor
                input.startsWith("\\text{", i) -> {
                    val close = findMatchingBrace(input, i + "\\text{".length)
                    if (close < 0) return -1
                    i = close + 1
                }
                else -> i++
            }
        }
        return -1
    }

    /**
     * 从 cursor + [startRel] 起找第一个 [token]，返回其**相对 cursor** 的下标；找不到返回 -1。
     *
     * 与 [indexOfPairFrom] 同族，供 `\(` `\)` / `\[` `\]` 这类两个字符的定界符用。
     */
    fun indexOfTokenFrom(token: String, startRel: Int): Int {
        var i = cursor + startRel
        val last = input.length - token.length
        while (i <= last) {
            var hit = true
            for (j in token.indices) {
                if (input[i + j] != token[j]) { hit = false; break }
            }
            if (hit) return i - cursor
            i++
        }
        return -1
    }

    while (cursor < input.length) {
        when {
            startsWithAt("**") -> {
                flush()
                bold = !bold
                cursor += 2
            }

            startsWithAt("`") -> {
                flush()
                code = !code
                cursor += 1
            }

            // LaTeX 标准定界符：`\[ ... \]`（display）与 `\( ... \)`（inline）。
            // 模型输出公式时四种定界符（$$、$、\(\)、\[\]）混用是常态——
            // o1/DeepSeek/GPT 系普遍发 `\(...\)`，只认 `$` 会让满屏 LaTeX 源码
            // 直接以文本形式显示（用户反馈"很基本的公式都没渲染出来"）。
            // 分支放在 `$$` 之前：`\` 开头不可能是其他任何分支。
            startsWithAt("\\[") -> {
                val end = indexOfTokenFrom("\\]", 2)
                if (end > 2) {
                    flush()
                    spans += InlineSpan.Math(slice(2, end).trim(), display = true)
                    cursor += end + 2
                } else {
                    buffer.append('\\')
                    cursor++
                }
            }

            startsWithAt("\\(") -> {
                val end = indexOfTokenFrom("\\)", 2)
                if (end > 2) {
                    flush()
                    spans += InlineSpan.Math(slice(2, end).trim())
                    cursor += end + 2
                } else {
                    buffer.append('\\')
                    cursor++
                }
            }

            startsWithAt("$$") -> {
                // 找**配对的第二个 `$$`**：即从 cursor+2 起的第一个 `$$`。
                // 原实现是 rest.indexOf("$$", 2) —— rest 就是 input.substring(cursor)，
                // 所以等价于从 cursor+2 起找长度为 2 的匹配。
                val end = indexOfPairFrom(2)
                if (end > 2) {
                    flush()
                    spans += InlineSpan.Math(slice(2, end).trim())
                    cursor += end + 2
                } else {
                    buffer.append('$')
                    cursor++
                }
            }

            startsWithAt("$") -> {
                // 找**配对的闭合 `$`**：见 [indexOfDollarCloseFrom] 的说明——
                // `\text{…}` 内部的 `$` 不能当闭合符，否则公式会被切碎。
                val end = indexOfDollarCloseFrom(1)
                if (end > 1) {
                    flush()
                    spans += InlineSpan.Math(slice(1, end).trim())
                    cursor += end + 1
                } else {
                    buffer.append('$')
                    cursor++
                }
            }

            startsWithAt("![") -> {
                // 图片语法在 `![` 之后才可能是完整的一整段，
                // 所以这里才允许切一次——命中的分支会立刻把 cursor 推过整张图，
                // 不会像 `else` 那样逐字符推进。
                val match = imageSpan.find(input, cursor)
                if (match != null && match.range.first == cursor) {
                    flush()
                    spans += InlineSpan.Image(match.groupValues[2].trim(), match.groupValues[1])
                    cursor = match.range.last + 1
                } else {
                    buffer.append(input[cursor])
                    cursor++
                }
            }

            startsWithAt("*") -> {
                flush()
                italic = !italic
                cursor += 1
            }

            else -> {
                buffer.append(input[cursor])
                cursor++
            }
        }
    }
    flush()
    return spans
}

/**
 * 找与 [start]（指向 `{` 之后）处开括号配对的 `}`；找不到返回 -1。
 *
 * 顶层函数：既被 [parseInline] 用，也被单元格解析复用。
 */
private fun findMatchingBrace(text: String, start: Int): Int {
    var depth = 1
    var i = start
    while (i < text.length) {
        when (text[i]) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) return i
            }
        }
        i++
    }
    return -1
}

/**
 * 图片语法 `![alt](path)`。
 *
 * 提成 `val` 是为了不再每次进入该分支都新建一个 [Regex] 对象——
 * 原实现在循环体内 `Regex("...").find(rest)`，每遇一个 `!` 就重新编译一次正则。
 */
private val imageSpan = Regex("!\\[([^\\]]*)\\]\\(([^)]+)\\)")

/**
 * 行内解析缓存。
 *
 * 与 [MarkdownParser.parseCached] 同一动机：LazyColumn 滚动时新可见 item
 * 在主线程跑 [parseInline]（逐字符扫描 + 分支判断），滑出去再滑回来重跑。
 * 解析纯函数、结果只读，整个列表缓存安全。
 */
private val inlineParseCache = LruCache<String, List<InlineSpan>>(INLINE_CACHE_ENTRIES)

private fun parseInlineCached(input: String): List<InlineSpan> {
    inlineParseCache[input]?.let { return it }
    val parsed = parseInline(input)
    inlineParseCache.put(input, parsed)
    return parsed
}

private const val INLINE_CACHE_ENTRIES = 128

/**
 * 公式批量渲染的最大尝试次数。
 *
 * KaTeX 页面首次 `loadUrl` 还没光栅化完、或 WebView 正被同屏其他
 * `RichText` 占用时，本批可能整体返回 null。这些都是**瞬时**故障，
 * 而 `mathKeys` 不变就不会再跑一遍渲染 effect——一次失败就把这次会话的
 * 公式永久钉成裸源码。
 */
private const val MAX_RENDER_ATTEMPTS = 3

/** 重试间隔（毫秒）。 */
private const val RETRY_DELAY_MS = 250L

/**
 * 流式文本防抖（v0.0.51 T3）：把调用方每 220ms 一次的文本增长合并成
 * 至少 [STREAM_DEBOUNCE_MS] 一次的重组输入。
 *
 * - `text` 快速变化时重组被合并，尾帧取最新值；
 * - `streaming` 为 false（生成结束 / 静态文本）时立即透传，
 *   最终文本无延迟落地；
 * - 按 key（消息 id）独立持有：只有流式中的那条气泡参与重组，
 *   历史气泡的 key 不变、state 保留、零重组。
 *
 * 解析本身仍在 RichText 的 LRU 缓存上做（parseCached），
 * 防抖让「每 220ms 一次的整篇 parse」降到「每 100ms 至多一次」。
 */
@Composable
fun rememberStreamTextDebounced(key: Any?, text: String, streaming: Boolean): String {
    var state by remember(key) { mutableStateOf(text) }
    if (!streaming) {
        // 终态同步落地：state 也要对齐，避免下次同 key 流式时闪旧文本
        if (state != text) state = text
        return text
    }
    // 下次允许提交的时刻（uptime ms）。
    val updatableAt = remember(key) { mutableLongStateOf(0L) }
    LaunchedEffect(key, text) {
        val wait = updatableAt.longValue - SystemClock.uptimeMillis()
        if (wait > 0) delay(wait)
        // 提交 → 等重组落帧 → 量出真实渲染耗时 → 下次间隔 = 耗时 × 2。
        // LaunchedEffect 以 text 为键：新内容到达时挂起的 delay 被取消重启，
        // 提交的永远是最新文本——连续输入自动合并（chat-demo 同语义）。
        val started = SystemClock.uptimeMillis()
        state = text
        withFrameNanos { }
        val cost = SystemClock.uptimeMillis() - started
        updatableAt.longValue = SystemClock.uptimeMillis() +
            streamThrottleIntervalMs(cost)
    }
    return state
}

/**
 * 流式文本两次提交的间隔（毫秒）——**自适应**节流。
 *
 * 移植自 deepseek-ai/chat-demo 的 useThrottleMarkdownRender：
 * `下次间隔 = 上次渲染耗时 × 2`，封顶 [STREAM_MAX_INTERVAL_MS]。
 * 与旧实现（固定 100ms，及生成端按长度的 50–150ms 曲线）的本质区别：
 * 这里量的是**本机真实的渲染成本**——旗舰机渲染快就高频刷新，
 * 性能一般的设备自动降频，同一个 App 在不同档位的手机上都顺。
 *
 * 50ms 下限与生成端发布曲线对齐：短回答必须跟手，不能因为
 * 「成本×2 算出来 32ms」而在低端机上高频空转。
 */
internal fun streamThrottleIntervalMs(costMs: Long): Long =
    (costMs * 2L).coerceIn(STREAM_MIN_INTERVAL_MS, STREAM_MAX_INTERVAL_MS)

/** 两次提交的最长间隔（chat-demo 的 MAX_WAIT=2000）。 */
private const val STREAM_MAX_INTERVAL_MS = 2000L

/** 短回答跟手的下限：对齐生成端发布曲线（streamPublishIntervalMs）的下限。 */
private const val STREAM_MIN_INTERVAL_MS = 50L
@Composable
private fun CodeBlock(
    text: String,
    language: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.ifBlank { "code" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .clickable {
                            clipboardManager.setText(AnnotatedString(text))
                            Toast.makeText(context, "代码已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = stringResource(R.string.action_copy),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                thickness = 0.5.dp
            )
            SelectionContainer {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                )
            }
        }
    }
}
