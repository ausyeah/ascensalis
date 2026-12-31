package com.mistakebook.wordbook.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 单词书数据访问层（**跨词书**的历史接口面）。
 *
 * ## 这个接口为什么保持「不带 bookId」
 *
 * v0.0.160 时这个接口只有 `word` 一个维度，所有查询都是「这个词背过没有」。
 * 词书体系上线后，**按词书隔离**的查询全部搬到了 [WordbookBookDao]：
 * 背单词页、词书清单、导入 / 删除走新接口；这里保留的是
 * 「跨词书聚合」的那一类查询——它们的语义天生与词书无关：
 *
 * - 成就徽章：「我一共背过多少个词」不该按词书切开；
 * - 题目 ↔ 单词书联动：用户在题目里看到一个词，只要**任何一本**词书里
 *   背过就算背过。
 *
 * ## 为什么不让新接口继承这个接口
 *
 * Room 的 DAO 是接口，外部（既有单测里的手写 Fake）会实现它。
 * 只要往 [WordbookDao] 上加新的抽象方法，所有手写 Fake 都得跟着改——
 * 而那些 Fake 不在本条改动线的归属范围内。
 * 所以新接口**平级**（[WordbookBookDao]），不继承、不加方法，
 * 老接口的抽象方法集合与 v0.0.160 **完全一致**，外部实现者不受影响。
 */
@Dao
interface WordbookDao {

    /**
     * 跨词书的全部进度（成就徽章用）。
     *
     * 背单词页的进度一律走 [WordbookBookDao] 里带 bookId 的版本。
     */
    @Query("SELECT * FROM word_progress")
    fun observeAllProgress(): Flow<List<WordProgress>>

    /**
     * 跨词书查某个词的进度（取最近更新的一条）。
     *
     * 给「题目里的生词 ↔ 单词书」联动用：只要任何一本词书里背过就算背过。
     */
    @Query("SELECT * FROM word_progress WHERE word = :word ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getProgress(word: String): WordProgress?

    @Query("SELECT * FROM word_progress WHERE isWrongBook = 1 ORDER BY updatedAt DESC")
    fun observeWrongBook(): Flow<List<WordProgress>>

    @Query("SELECT * FROM word_progress WHERE everWrong = 1 AND isWrongBook = 0 ORDER BY updatedAt DESC")
    fun observeEverWrong(): Flow<List<WordProgress>>

    @Query("SELECT * FROM word_progress WHERE isMastered = 1 ORDER BY updatedAt DESC")
    fun observeMastered(): Flow<List<WordProgress>>

    /** 生词本（手动收藏）。按收藏更新时间倒序，后收藏的排前面。 */
    @Query("SELECT * FROM word_progress WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorite(): Flow<List<WordProgress>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: WordProgress)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllProgress(list: List<WordProgress>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStudyLog(log: WordStudyLog)

    /** 跨词书的今日已学去重词数（成就徽章用）。 */
    @Query("SELECT COUNT(DISTINCT word) FROM word_study_log WHERE answeredAt >= :startOfDayMs")
    fun observeStudiedTodayCount(startOfDayMs: Long): Flow<Int>

    /** 跨词书的作答流水（成就徽章用）。 */
    @Query("SELECT * FROM word_study_log WHERE answeredAt >= :sinceMs ORDER BY answeredAt ASC")
    suspend fun logsSince(sinceMs: Long): List<WordStudyLog>

    @Query("SELECT COUNT(*) FROM word_progress WHERE level >= 2")
    fun observeMasteredCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM word_progress WHERE isWrongBook = 1")
    fun observeWrongBookCount(): Flow<Int>

    /**
     * 到期待复习数（v0.0.64 SRS 接入）：nextReviewAt 已到点且未掌握。
     * nextReviewAt > 0 的条件把「从未调度过的存量词」（恒 0）排除在外——
     * 否则首次接入时全库都会被算成到期。
     */
    @Query(
        "SELECT COUNT(*) FROM word_progress WHERE isMastered = 0 AND nextReviewAt > 0 AND nextReviewAt <= :nowMs"
    )
    fun observeDueCount(nowMs: Long): Flow<Int>

    /** 生词本收藏数（错词本子标签角标用）。 */
    @Query("SELECT COUNT(*) FROM word_progress WHERE isFavorite = 1")
    fun observeFavoriteCount(): Flow<Int>

    @Query("DELETE FROM word_study_log")
    suspend fun clearLogs()

    /**
     * 清空某天零点以来的作答流水（设置页「清空今日记录」用）。
     *
     * 只清流水不动进度：今天学过的词（已错的词、已记的词）的**长期判断**
     * 不该被「重置今天」这种操作改变。学习量与打卡、连续天数都是**全新的**，
     * 进度条是**全量的**，两边不打架。
     */
    @Query("DELETE FROM word_study_log WHERE answeredAt >= :startOfDayMs")
    suspend fun clearLogsSince(startOfDayMs: Long)

    /** 清空全部学习进度。 */
    @Query("DELETE FROM word_progress")
    suspend fun clearAllProgress()

    /**
     * 全部重置：进度与流水**同一个事务**一起清。
     *
     * 两步分开跑在 UI 层有 race：先清流水再取进度中间可能又答了一题，
     * 留下流水没进度（或反过来）的半截状态。
     * 事务保证要么全清，要么全不清。
     */
    @Transaction
    suspend fun resetAll() {
        clearAllProgress()
        clearLogs()
    }
}
