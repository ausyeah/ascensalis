package com.mistakebook.ui.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.data.local.figurePaths
import com.mistakebook.data.local.options
import com.mistakebook.di.AppContainer
import com.mistakebook.domain.ReviewResult
import com.mistakebook.ui.common.QuestionThumb
import com.mistakebook.ui.common.RichText
import com.mistakebook.ui.common.containerViewModel
import com.mistakebook.ui.theme.LocalAppSpacing
import com.mistakebook.ui.theme.appColors
import com.mistakebook.ui.theme.Danger
import com.mistakebook.ui.theme.PaperLv1
import com.mistakebook.ui.theme.SuccessGreen

/**
 * 独立复习做题页（T1 复习闭环的前端半边）。
 *
 * 页面形态是「回忆自测」而非做题判分：题目与选项展示出来，答案默认被
 * 浅色遮罩盖住，用户回忆后手动展开，再按 会/模糊/不会 三键自评。
 * 三键在答案展开前不可点（半透明）——没看答案就评分是无效数据。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onGoNotebook: () -> Unit
) {
    val viewModel: ReviewViewModel = containerViewModel(container) { ReviewViewModel(it) }
    val state by viewModel.uiState.collectAsState()
    val spacing = LocalAppSpacing.current

    // 滚动期间把公式渲染**暂缓**掉。
    //
    // 公式渲染是「WebView 往返 + 等帧 + 长卷软件光栅化」，整段跑在主线程上；
    // 滚动时抢这段主线程，掉帧就是用户说的「卡卡的」。
    // 暂缓期间公式保持占位（版式稳定），滚动一停立刻补渲染成真公式。
    val listState = rememberLazyListState()
    val scrolling by remember { derivedStateOf { listState.isScrollInProgress } }

    // 预热 KaTeX 页面：冷启动加载页面 + 20 个字体要 2 秒多，
    // 提前加载可以让第一条公式不必等它。
    LaunchedEffect(container.mathRenderer) {
        container.mathRenderer.prewarm()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.review_screen_title))
                        if (!state.finished && state.queue.isNotEmpty()) {
                            Text(
                                text = stringResource(
                                    R.string.review_progress_format,
                                    state.index + 1,
                                    state.queue.size
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(appColors().surfaceLow)
        ) {
            when {
                // 空队列：今天没有到期题
                state.isEmpty -> EmptyReviewState(onGoNotebook = onGoNotebook)

                // 队列走完：结算页
                state.finished -> ReviewFinishState(
                    state = state,
                    onDone = onBack,
                    onRetry = viewModel::restartUnmastered,
                    onContinue = viewModel::continueMore
                )

                // 过题
                else -> ReviewQuestionBody(
                    state = state,
                    mathRenderer = container.mathRenderer,
                    listState = listState,
                    scrolling = scrolling,
                    onReveal = viewModel::reveal,
                    onRate = viewModel::rate
                )
            }
        }
    }
}

/** 过题主体：题干卡 + 附图 + 选项 + 答案遮罩 + 三键自评条。 */
@Composable
private fun ReviewQuestionBody(
    state: ReviewUiState,
    mathRenderer: com.mistakebook.math.MathRenderer,
    listState: androidx.compose.foundation.lazy.LazyListState,
    scrolling: Boolean,
    onReveal: () -> Unit,
    onRate: (ReviewResult) -> Unit
) {
    val question = state.queue[state.index]
    val options = remember(question.id) { question.options }
    val spacing = LocalAppSpacing.current

    Box(contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = spacing.contentMaxWidth).fillMaxSize(),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(spacing.screen),
            verticalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(spacing.lg)) {
                    RichText(
                        text = question.stem,
                        mathRenderer = mathRenderer,
                        style = MaterialTheme.typography.bodyLarge,
                        renderDeferred = scrolling
                    )
                    // 附图：与详情页一致，横向缩略图可点开看大图
                    val figures = remember(question.id) { question.figurePaths }
                    if (figures.isNotEmpty()) {
                        Spacer(Modifier.height(spacing.md))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            items(figures) { ref ->
                                QuestionThumb(
                                    imagePath = ref,
                                    contentDescription = stringResource(R.string.edit_figures),
                                    modifier = Modifier
                                        .height(120.dp)
                                        .clip(MaterialTheme.shapes.extraSmall)
                                )
                            }
                        }
                    }
                    // 选项只展示不可点：本页是回忆自测，不是做题判分
                    if (options.isNotEmpty()) {
                        Spacer(Modifier.height(spacing.md))
                        options.forEach { option ->
                            RichText(
                                text = "${option.label}. ${option.text}",
                                mathRenderer = mathRenderer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = spacing.xs),
                                renderDeferred = scrolling
                            )
                        }
                    }
                }
            }
        }

        // 答案区：未展开时盖浅色遮罩 + 居中「显示答案」按钮
        item {
            if (state.revealed) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(spacing.lg)) {
                        if (question.answer.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.review_answer_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(spacing.xs))
                            RichText(
                                text = question.answer,
                                mathRenderer = mathRenderer,
                                style = MaterialTheme.typography.bodyMedium,
                                renderDeferred = scrolling
                            )
                        }
                        if (question.analysis.isNotBlank()) {
                            Spacer(Modifier.height(spacing.md))
                            Text(
                                text = stringResource(R.string.review_analysis_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(spacing.xs))
                            RichText(
                                text = question.analysis,
                                mathRenderer = mathRenderer,
                                style = MaterialTheme.typography.bodyMedium,
                                renderDeferred = scrolling
                            )
                        }
                    }
                }
            } else {
                // 遮罩：浅色块 + 居中按钮。不透亮背景，防止答案从视觉缝隙里「透」出来
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Button(
                            onClick = onReveal,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Text(
                                stringResource(R.string.review_show_answer),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // 三键自评条：必须先显示答案才可评
        item {
            RateBar(
                enabled = state.revealed,
                onRate = onRate
            )
            if (!state.revealed) {
                Spacer(Modifier.height(spacing.xs))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.review_rate_locked_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        }
    }
}

/** 三键自评：会（绿）/ 模糊（橙）/ 不会（红），观感对齐背单词页 RateButton。 */
@Composable
private fun RateBar(enabled: Boolean, onRate: (ReviewResult) -> Unit) {
    val spacing = LocalAppSpacing.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        ReviewRateButton(
            title = stringResource(R.string.review_rate_correct),
            color = SuccessGreen,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = { onRate(ReviewResult.CORRECT) }
        )
        ReviewRateButton(
            title = stringResource(R.string.review_rate_vague),
            color = PaperLv1,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = { onRate(ReviewResult.VAGUE) }
        )
        ReviewRateButton(
            title = stringResource(R.string.review_rate_wrong),
            color = Danger,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = { onRate(ReviewResult.WRONG) }
        )
    }
}

@Composable
private fun ReviewRateButton(
    title: String,
    color: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val spacing = LocalAppSpacing.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = spacing.control),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            disabledContainerColor = color.copy(alpha = 0.35f)
        )
    ) {
        Text(title, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
    }
}

/** 空状态：今天没有到期题。 */
@Composable
private fun EmptyReviewState(onGoNotebook: () -> Unit) {
    val spacing = LocalAppSpacing.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = spacing.contentMaxWidth)
            .padding(spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.review_empty_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(spacing.lg))
        OutlinedButton(onClick = onGoNotebook) {
            Text(stringResource(R.string.review_go_notebook))
        }
    }
}

/**
 * 结算页。
 *
 * 「立即重刷未掌握」的数据源在 ViewModel 里是内存快照（评了模糊/不会的 id），
 * 不能重查 dueQuestions——那些题的 nextReviewAt 已推到明天，重查必空。
 */
@Composable
private fun ReviewFinishState(
    state: ReviewUiState,
    onDone: () -> Unit,
    onRetry: () -> Unit,
    onContinue: () -> Unit
) {
    val spacing = LocalAppSpacing.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = spacing.contentMaxWidth)
            .padding(spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(
                        R.string.review_finish_title,
                        state.correctCount,
                        state.vagueCount,
                        state.wrongCount
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(spacing.sm))
                Text(
                    text = stringResource(R.string.review_finish_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(spacing.xl))
        // 队列上限（200）没轮完时：主按钮变成「继续复习」
        val moreDue = state.remainingDueCount > 0
        Button(
            onClick = if (moreDue) onContinue else onDone,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (moreDue) {
                    stringResource(R.string.review_finish_continue, state.remainingDueCount)
                } else {
                    stringResource(R.string.review_finish_done)
                }
            )
        }
        if (state.retryIds.isNotEmpty()) {
            Spacer(Modifier.height(spacing.sm))
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.review_finish_retry))
            }
        }
    }
}
