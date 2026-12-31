package com.mistakebook.wordbook.algo

import com.mistakebook.wordbook.data.Difficulty
import com.mistakebook.wordbook.data.ScopePreset
import com.mistakebook.wordbook.data.WordProgress
import com.mistakebook.wordbook.data.WordScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 选词范围过滤器的单测。
 *
 * 这是本次改动的核心承诺之一：「选词范围」必须**真的**缩小取词队列，
 * 不是界面上的假过滤。所以这里对每一种维度都给出精确的期望集合。
 */
class WordScopeFilterTest {

    private val candidates = listOf(
        ScopeCandidate(word = "abandon", category = "cet4|ky", difficulty = Difficulty.EASY, freq = 10),
        ScopeCandidate(word = "benefit", category = "cet6", difficulty = Difficulty.MEDIUM, freq = 200),
        ScopeCandidate(word = "cancer", category = "cet6|ky", difficulty = Difficulty.HARD, freq = 9000),
        ScopeCandidate(word = "dozen", category = "zk", difficulty = Difficulty.EASY, freq = 50),
        ScopeCandidate(word = "eagle", category = "gk", difficulty = Difficulty.MEDIUM, freq = 0)
    )

    private val progresses = mapOf(
        "abandon" to WordProgress(word = "abandon", level = 0),
        "benefit" to WordProgress(word = "benefit", level = 3, isMastered = true),
        "cancer" to WordProgress(word = "cancer", level = 0, isWrongBook = true, everWrong = true),
        "dozen" to WordProgress(word = "dozen", level = 2),
        "eagle" to WordProgress(word = "eagle", level = 0)
    )

    private fun progressOf(word: String): WordProgress? = progresses[word]

    private fun select(scope: WordScope): List<String> =
        WordScopeFilter.select(candidates, scope, ::progressOf, nowMs = 1_000L)

    @Test
    fun `全范围时返回全部候选词`() {
        val scope = WordScope(bookId = "b1")

        assertTrue(scope.isFullRange)
        assertEquals(listOf("abandon", "benefit", "cancer", "dozen", "eagle"), select(scope))
    }

    @Test
    fun `首字母筛选只留对应开头的词`() {
        val scope = WordScope(bookId = "b1", letters = setOf("c", "d"))

        assertEquals(listOf("cancer", "dozen"), select(scope))
    }

    @Test
    fun `分类筛选命中任一标签即可`() {
        val scope = WordScope(bookId = "b1", categories = setOf("cet6"))

        assertEquals(listOf("benefit", "cancer"), select(scope))
    }

    @Test
    fun `难度筛选按档位`() {
        val scope = WordScope(bookId = "b1", difficulties = setOf(Difficulty.HARD))

        assertEquals(listOf("cancer"), select(scope))
    }

    @Test
    fun `词频上限排除没有词频数据的词`() {
        val scope = WordScope(bookId = "b1", freqMax = 100)

        // eagle 的词频是 0（无数据），限定高频时不该混进来
        assertEquals(listOf("abandon", "dozen"), select(scope))
    }

    @Test
    fun `预设只背未掌握`() {
        val scope = WordScope(bookId = "b1", preset = ScopePreset.UNMASTERED)

        // benefit 已掌握（level 3 且 isMastered），不入选
        assertEquals(listOf("abandon", "cancer", "dozen", "eagle"), select(scope))
    }

    @Test
    fun `预设只背错词`() {
        val scope = WordScope(bookId = "b1", preset = ScopePreset.WRONG)

        assertEquals(listOf("cancer"), select(scope))
    }

    @Test
    fun `预设只背熟词`() {
        val scope = WordScope(bookId = "b1", preset = ScopePreset.MASTERED)

        assertEquals(listOf("benefit"), select(scope))
    }

    @Test
    fun `预设只背到期复习`() {
        val due = WordProgress(word = "dozen", level = 0, nextReviewAt = 500L)
        val scope = WordScope(bookId = "b1", preset = ScopePreset.DUE)

        val selected = WordScopeFilter.select(
            candidates,
            scope,
            { word -> if (word == "dozen") due else progresses[word] },
            nowMs = 1_000L
        )

        assertEquals(listOf("dozen"), selected)
    }

    @Test
    fun `手动勾选时只背勾选的词`() {
        val scope = WordScope(bookId = "b1", includeWords = setOf("abandon", "eagle"))

        assertTrue(scope.isManualMode)
        assertEquals(listOf("abandon", "eagle"), select(scope))
    }

    @Test
    fun `手动模式优先于其它筛选条件`() {
        // 首字母筛选与手动勾选同时存在时，手动勾选说了算
        val scope = WordScope(bookId = "b1", letters = setOf("c"), includeWords = setOf("abandon"))

        assertEquals(listOf("abandon"), select(scope))
    }

    @Test
    fun `手动排除在两种模式下都生效`() {
        val manual = WordScope(bookId = "b1", includeWords = setOf("abandon", "benefit"), excludeWords = setOf("benefit"))
        val filtered = WordScope(bookId = "b1", excludeWords = setOf("benefit"))

        assertEquals(listOf("abandon"), select(manual))
        assertFalse(select(filtered).contains("benefit"))
        assertEquals(listOf("abandon", "cancer", "dozen", "eagle"), select(filtered))
    }

    @Test
    fun `多个维度取交集`() {
        val scope = WordScope(
            bookId = "b1",
            letters = setOf("c"),
            categories = setOf("ky"),
            difficulties = setOf(Difficulty.HARD)
        )

        assertEquals(listOf("cancer"), select(scope))
    }

    @Test
    fun `范围为空时提示用户`() {
        val scope = WordScope(bookId = "b1", letters = setOf("z"))

        assertTrue(WordScopeFilter.isEmpty(candidates, scope, ::progressOf, 1_000L))
    }

    @Test
    fun `首字母按大写归一`() {
        assertEquals("A", ScopeCandidate(word = "abandon").firstLetter)
        assertEquals("A", ScopeCandidate(word = "Apple").firstLetter)
        assertEquals("#", ScopeCandidate(word = "3d").firstLetter)
        assertEquals("#", ScopeCandidate(word = "").firstLetter)
    }

    @Test
    fun `分类按竖线拆分`() {
        assertEquals(listOf("cet4", "ky"), ScopeCandidate(word = "x", category = "cet4|ky").categories)
        assertEquals(listOf("zk"), ScopeCandidate(word = "x", category = " zk ").categories)
    }

    @Test
    fun `范围配置的默认值是全范围`() {
        val scope = WordScope.defaultFor("b1")

        assertTrue(scope.isFullRange)
        assertEquals("b1", scope.bookId)
        assertEquals(ScopePreset.ALL, scope.preset)
    }
}
