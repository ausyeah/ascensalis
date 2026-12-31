package com.mistakebook.ui.wordbook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.ui.theme.LocalAppSpacing
import com.mistakebook.ui.theme.appColors
import com.mistakebook.wordbook.data.Difficulty
import com.mistakebook.wordbook.data.ScopePreset
import com.mistakebook.wordbook.data.WordScope
import com.mistakebook.wordbook.data.WordbookTagLabels

// 选词范围弹层。
//
// 支持的维度：预设、首字母、分类标签、词频难度区间、手动勾选与手动排除。
// 弹层内改的是草稿，点「应用」才落盘（范围会持久化，重启后仍在）。
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WordbookScopeSheet(
    scope: WordScope,
    categories: List<String>,
    selectedCount: Int,
    onSearchWords: suspend (String) -> List<String>,
    onApply: (WordScope) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    var manualMode by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    val searchResults = remember { mutableStateListOf<String>() }

    LaunchedEffect(query) {
        searchResults.clear()
        searchResults.addAll(onSearchWords(query))
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        WordbookScopeContent(
            scope = scope,
            categories = categories,
            selectedCount = selectedCount,
            manualMode = manualMode,
            query = query,
            searchResults = searchResults,
            onManualModeChange = { manualMode = it },
            onQueryChange = { query = it },
            onReset = {
                onReset()
                onDismiss()
            },
            onApply = { finalScope ->
                onApply(finalScope)
                onDismiss()
            }
        )
    }
}

// 选词范围的内容（不含底部弹层外壳）。
//
// 单独拆出来是为了让 Paparazzi 能直接渲染它：
// ModalBottomSheet 跑在独立的窗口里，截图工具只拍主窗口，拍不到。
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordbookScopeContent(
    scope: WordScope,
    categories: List<String>,
    selectedCount: Int,
    manualMode: Int,
    query: String,
    searchResults: List<String>,
    onManualModeChange: (Int) -> Unit,
    onQueryChange: (String) -> Unit,
    onReset: () -> Unit,
    onApply: (WordScope) -> Unit
) {
    val spacing = LocalAppSpacing.current
    var draft by remember(scope) { mutableStateOf(scope) }
    val colors = appColors()
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = spacing.screen),
            contentPadding = PaddingValues(bottom = spacing.xl)
        ) {
            item { ScopeHeader(selectedCount) }
            item { ScopePresetSection(draft) { draft = it } }
            item { ScopeLetterSection(draft) { draft = it } }
            if (categories.isNotEmpty()) {
                item { ScopeCategorySection(draft, categories) { draft = it } }
            }
            item { ScopeDifficultySection(draft) { draft = it } }
            item {
                ScopeManualSection(draft, manualMode, query, searchResults) { newDraft, mode, q ->
                    draft = newDraft
                    onManualModeChange(mode)
                    onQueryChange(q)
                }
            }
            item {
                HorizontalDivider()
                Spacer(Modifier.height(spacing.md))
                ScopeFooter(onReset = {
                    onReset()
                }, onApply = {
                    onApply(draft)
                })
            }
        }
    }
}

// 弹层头部：标题 + 当前范围词数。
@Composable
private fun ScopeHeader(selectedCount: Int) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    Text(
        text = stringResource(R.string.wordbook_scope_title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(spacing.xs))
    Text(
        text = stringResource(R.string.wordbook_scope_selected_n, selectedCount),
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSecondary
    )
    Spacer(Modifier.height(spacing.md))
}

// 预设区：全部 / 只背未掌握 / 只背错词 / 只背熟词 / 只背到期复习。
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScopePresetSection(scope: WordScope, onChange: (WordScope) -> Unit) {
    val spacing = LocalAppSpacing.current
    ScopeSectionTitle(stringResource(R.string.wordbook_scope_preset))
    Spacer(Modifier.height(spacing.xs))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        listOf(
            ScopePreset.ALL to R.string.wordbook_scope_preset_all,
            ScopePreset.UNMASTERED to R.string.wordbook_scope_preset_unmastered,
            ScopePreset.WRONG to R.string.wordbook_scope_preset_wrong,
            ScopePreset.MASTERED to R.string.wordbook_scope_preset_mastered,
            ScopePreset.DUE to R.string.wordbook_scope_preset_due
        ).forEach { (preset, label) ->
            FilterChip(
                selected = scope.preset == preset,
                onClick = { onChange(scope.copy(preset = preset)) },
                label = { Text(stringResource(label)) }
            )
        }
    }
    Spacer(Modifier.height(spacing.lg))
}

// 首字母区：多选 chips，另给「清空 / 全选」。
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScopeLetterSection(scope: WordScope, onChange: (WordScope) -> Unit) {
    val spacing = LocalAppSpacing.current
    ScopeSectionTitle(stringResource(R.string.wordbook_scope_letters))
    Spacer(Modifier.height(spacing.xs))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ('A'..'Z').forEach { letter ->
            val key = letter.toString()
            FilterChip(
                selected = key in scope.letters,
                onClick = {
                    val next = scope.letters.toMutableSet()
                    if (!next.add(key)) next.remove(key)
                    onChange(scope.copy(letters = next))
                },
                label = { Text(key) }
            )
        }
    }
    Spacer(Modifier.height(spacing.xs))
    Row {
        TextButton(onClick = { onChange(scope.copy(letters = emptySet())) }) {
            Text(stringResource(R.string.wordbook_scope_clear))
        }
        Spacer(Modifier.width(spacing.sm))
        TextButton(onClick = {
            onChange(scope.copy(letters = ('A'..'Z').map { it.toString() }.toSet()))
        }) {
            Text(stringResource(R.string.wordbook_scope_select_all))
        }
    }
    Spacer(Modifier.height(spacing.lg))
}

// 分类 / 标签区。
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScopeCategorySection(scope: WordScope, categories: List<String>, onChange: (WordScope) -> Unit) {
    val spacing = LocalAppSpacing.current
    ScopeSectionTitle(stringResource(R.string.wordbook_scope_categories))
    Spacer(Modifier.height(spacing.xs))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        categories.forEach { category ->
            FilterChip(
                selected = category in scope.categories,
                onClick = {
                    val next = scope.categories.toMutableSet()
                    if (!next.add(category)) next.remove(category)
                    onChange(scope.copy(categories = next))
                },
                label = { Text(WordbookTagLabels.label(category)) }
            )
        }
    }
    Spacer(Modifier.height(spacing.lg))
}

// 词频 / 难度区：易、中、难三档。
//
// 可见性放宽到 internal：弹层整体是 LazyColumn，这两段在首屏之外，
// 截图工具拍不到——单独渲染它们才能目检有没有溢出（见截图测试）。
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScopeDifficultySection(scope: WordScope, onChange: (WordScope) -> Unit) {
    val spacing = LocalAppSpacing.current
    ScopeSectionTitle(stringResource(R.string.wordbook_scope_difficulty))
    Spacer(Modifier.height(spacing.xs))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        listOf(
            Difficulty.EASY to R.string.wordbook_scope_difficulty_easy,
            Difficulty.MEDIUM to R.string.wordbook_scope_difficulty_medium,
            Difficulty.HARD to R.string.wordbook_scope_difficulty_hard
        ).forEach { (level, label) ->
            FilterChip(
                selected = level in scope.difficulties,
                onClick = {
                    val next = scope.difficulties.toMutableSet()
                    if (!next.add(level)) next.remove(level)
                    onChange(scope.copy(difficulties = next))
                },
                label = { Text(stringResource(label)) }
            )
        }
    }
    Spacer(Modifier.height(spacing.lg))
}

// 手动勾选 / 排除区。
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScopeManualSection(
    scope: WordScope,
    manualMode: Int,
    query: String,
    searchResults: List<String>,
    onChange: (WordScope, Int, String) -> Unit
) {
    val spacing = LocalAppSpacing.current
    val colors = appColors()
    ScopeSectionTitle(stringResource(R.string.wordbook_scope_manual))
    Spacer(Modifier.height(spacing.xs))
    Text(
        text = stringResource(R.string.wordbook_scope_manual_desc),
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSecondary
    )
    Spacer(Modifier.height(spacing.sm))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        listOf(
            0 to R.string.wordbook_scope_manual_none,
            1 to R.string.wordbook_scope_manual_include,
            2 to R.string.wordbook_scope_manual_exclude
        ).forEach { (mode, label) ->
            FilterChip(
                selected = manualMode == mode,
                onClick = { onChange(scope, mode, query) },
                label = { Text(stringResource(label)) }
            )
        }
    }
    Spacer(Modifier.height(spacing.sm))
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(scope, manualMode, it) },
        label = { Text(stringResource(R.string.wordbook_scope_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(spacing.sm))
    if (manualMode != 0) {
        searchResults.forEach { word ->
            val checked = if (manualMode == 1) word in scope.includeWords else word in scope.excludeWords
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { on ->
                        onChange(
                            if (manualMode == 1) {
                                val next = scope.includeWords.toMutableSet()
                                if (on) next.add(word) else next.remove(word)
                                scope.copy(includeWords = next)
                            } else {
                                val next = scope.excludeWords.toMutableSet()
                                if (on) next.add(word) else next.remove(word)
                                scope.copy(excludeWords = next)
                            },
                            manualMode,
                            query
                        )
                    }
                )
                Spacer(Modifier.width(spacing.sm))
                Text(
                    text = word,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    Spacer(Modifier.height(spacing.md))
}

// 底部：重置为全范围 / 应用。
@Composable
private fun ScopeFooter(onReset: () -> Unit, onApply: () -> Unit) {
    val spacing = LocalAppSpacing.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onReset) {
            Text(stringResource(R.string.wordbook_scope_reset))
        }
        TextButton(onClick = onApply) {
            Text(
                text = stringResource(R.string.wordbook_scope_apply),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// 分区标题。
@Composable
private fun ScopeSectionTitle(text: String) {
    val colors = appColors()
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = colors.textPrimary
    )
}
