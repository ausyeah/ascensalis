package com.mistakebook.wordbook.data

import kotlinx.serialization.Serializable

/**
 * 选词范围预设。
 *
 * 预设是「一句话就能说清」的快捷入口（如「只背未掌握」），
 * 真正的取词逻辑在 [com.mistakebook.wordbook.algo.WordScopeFilter]。
 */
@Serializable
enum class ScopePreset {
    /** 全部（默认）。 */
    ALL,

    /** 只背未掌握的词（level < 3 且未标记熟词）。 */
    UNMASTERED,

    /** 只背错词本里的词。 */
    WRONG,

    /** 只背已标记熟词的词（复习巩固）。 */
    MASTERED,

    /** 只背到期需要复习的词（SRS 到点）。 */
    DUE
}

/**
 * 选词范围配置。
 *
 * ## 语义（重要）
 *
 * - [includeWords] **非空**时：范围 = 手动勾选的词 − [excludeWords]。
 *   这是「手动模式」，其余筛选条件一律不生效（用户明确说「就背这些」）。
 * - [includeWords] **为空**时：范围 = 同时满足下列全部条件的词 − [excludeWords]：
 *   - 预设条件（[preset] != [ScopePreset.ALL] 时）
 *   - 首字母在 [letters] 内（[letters] 为空 = 不限）
 *   - 分类命中 [categories]（[categories] 为空 = 不限；多个分类用「任一命中」）
 *   - 难度命中 [difficulties]（[difficulties] 为空 = 不限）
 *   - 词频序号 ≤ [freqMax]（0 = 不限）
 * - [excludeWords] 在两种模式下都生效（手动排除优先）。
 *
 * 配置整体持久化在 SharedPreferences（重启后仍在），并可一键重置为全范围。
 */
@Serializable
data class WordScope(
    /** 该范围所属词书（切词书时各自保存自己的范围）。 */
    val bookId: String = "",

    /** 快捷预设。 */
    val preset: ScopePreset = ScopePreset.ALL,

    /** 首字母白名单（空 = 不限）。 */
    val letters: Set<String> = emptySet(),

    /** 分类 / 标签白名单（空 = 不限）。 */
    val categories: Set<String> = emptySet(),

    /** 难度档位白名单（空 = 不限）：1 易 / 2 中 / 3 难。 */
    val difficulties: Set<Int> = emptySet(),

    /** 词频序号上限（越小越常见）；0 = 不限。 */
    val freqMax: Int = 0,

    /** 手动勾选的词（非空 = 手动模式）。 */
    val includeWords: Set<String> = emptySet(),

    /** 手动排除的词（两种模式都生效）。 */
    val excludeWords: Set<String> = emptySet()
) {
    /** 是否处于「手动勾选」模式。 */
    val isManualMode: Boolean get() = includeWords.isNotEmpty()

    /** 是否为「全范围」（无任何筛选条件）。 */
    val isFullRange: Boolean
        get() = preset == ScopePreset.ALL &&
            letters.isEmpty() &&
            categories.isEmpty() &&
            difficulties.isEmpty() &&
            freqMax <= 0 &&
            includeWords.isEmpty() &&
            excludeWords.isEmpty()

    companion object {
        /** 该词书的默认范围（= 全范围）。 */
        fun defaultFor(bookId: String) = WordScope(bookId = bookId)
    }
}
