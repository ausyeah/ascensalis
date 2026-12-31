package com.mistakebook.wordbook.algo

import com.mistakebook.wordbook.data.ScopePreset
import com.mistakebook.wordbook.data.WordProgress
import com.mistakebook.wordbook.data.WordScope

/**
 * 取词范围候选词。
 *
 * 与 [com.mistakebook.wordbook.data.WordbookEntry] 形状对齐，但更轻：
 * 取词热路径只需要「词、分类、难度、词频」四项，不需要完整释义。
 */
data class ScopeCandidate(
    val word: String,
    /** 分类 / 标签，多个用竖线分隔。 */
    val category: String = "",
    /** 难度档位：1 易 / 2 中 / 3 难。 */
    val difficulty: Int = 1,
    /** 词频序号：越小越常见，0 = 无数据。 */
    val freq: Int = 0
) {
    /** 首字母（大写），非字母开头记为 `#`。 */
    val firstLetter: String
        get() {
            val first = word.firstOrNull()
            if (first == null) return "#"
            val upper = first.uppercaseChar()
            return if (upper.isLetter()) upper.toString() else "#"
        }

    /** 分类拆分（竖线分隔）。 */
    val categories: List<String>
        get() = category.split('|').map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * 选词范围过滤器。
 *
 * ## 为什么抽成纯函数
 *
 * 「选词范围是否真的生效」是本次改动的核心承诺之一，
 * 必须在单测里能**证明**：给一组候选词 + 一份范围配置，
 * 返回的词集合必须精确等于预期。纯函数没有 Android 依赖，
 * JVM 单测直接跑。
 *
 * ## 语义
 *
 * 见 [WordScope] 的说明：手动模式优先，其余条件求交集。
 */
object WordScopeFilter {

    /**
     * 按范围筛选候选词，返回**词名列表**（保持候选顺序）。
     *
     * @param candidates 当前词书的全部词条（已按词书顺序排列）。
     * @param scope 范围配置。
     * @param progressOf 取某个词的进度；没有进度记录时返回 null（= 未学）。
     * @param nowMs 当前时间（[ScopePreset.DUE] 用）。
     */
    fun select(
        candidates: List<ScopeCandidate>,
        scope: WordScope,
        progressOf: (String) -> WordProgress?,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        if (scope.isFullRange) return candidates.map { it.word }

        // ---- 手动模式：范围 = 勾选的词 - 排除的词 ----
        if (scope.isManualMode) {
            val include = scope.includeWords
            val exclude = scope.excludeWords
            return candidates
                .filter { it.word in include && it.word !in exclude }
                .map { it.word }
        }

        val exclude = scope.excludeWords
        // 首字母两边归一到大写再比：界面上的字母 chip 用大写，
        // 而持久化下来的范围可能来自旧版本或手写配置（小写）。
        val letters = scope.letters.map { it.trim().uppercase() }.toSet()
        return candidates
            .filter { candidate ->
                candidate.word !in exclude &&
                    matchesPreset(candidate.word, scope.preset, progressOf, nowMs) &&
                    matchesLetter(candidate, letters) &&
                    matchesCategory(candidate, scope.categories) &&
                    matchesDifficulty(candidate, scope.difficulties) &&
                    matchesFreq(candidate, scope.freqMax)
            }
            .map { it.word }
    }

    /**
     * 范围是否「什么都不剩」（取词会开天窗）。
     *
     * 界面用它提示用户「当前范围选不到词」。
     */
    fun isEmpty(
        candidates: List<ScopeCandidate>,
        scope: WordScope,
        progressOf: (String) -> WordProgress?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = select(candidates, scope, progressOf, nowMs).isEmpty()

    private fun matchesPreset(
        word: String,
        preset: ScopePreset,
        progressOf: (String) -> WordProgress?,
        nowMs: Long
    ): Boolean {
        val p = progressOf(word)
        return when (preset) {
            ScopePreset.ALL -> true
            ScopePreset.UNMASTERED -> p == null || (!p.isMastered && p.level < 3)
            ScopePreset.WRONG -> p?.isWrongBook == true
            ScopePreset.MASTERED -> p?.isMastered == true
            ScopePreset.DUE -> p != null && !p.isMastered && p.nextReviewAt in 1..nowMs
        }
    }

    private fun matchesLetter(candidate: ScopeCandidate, letters: Set<String>): Boolean {
        if (letters.isEmpty()) return true
        return candidate.firstLetter in letters
    }

    private fun matchesCategory(candidate: ScopeCandidate, categories: Set<String>): Boolean {
        if (categories.isEmpty()) return true
        return candidate.categories.any { it in categories }
    }

    private fun matchesDifficulty(candidate: ScopeCandidate, difficulties: Set<Int>): Boolean {
        if (difficulties.isEmpty()) return true
        return candidate.difficulty in difficulties
    }

    private fun matchesFreq(candidate: ScopeCandidate, freqMax: Int): Boolean {
        // 0 = 不限。
        // 词频未知（0）的词在「限定高频」时**不入选**——用户要的是高频词，
        // 把无词频数据的词混进来等于没筛。
        if (freqMax <= 0) return true
        return candidate.freq in 1..freqMax
    }
}
