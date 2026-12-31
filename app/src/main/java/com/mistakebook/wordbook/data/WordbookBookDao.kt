package com.mistakebook.wordbook.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 词书（book）+ 词条（entry）的数据访问层，以及**按词书隔离**的学习进度查询。
 *
 * ## 为什么与 [WordbookDao] 平级而不是继承
 *
 * [WordbookDao] 的抽象方法集合必须与 v0.0.160 完全一致：
 * 外部（既有单测里的手写 Fake）按它实现接口，往上加一个抽象方法
 * 就会让那些 Fake 编译不过，而它们不在本条改动线的归属范围内。
 * 所以这里新建一个平级 DAO，两者挂在同一个 [WordbookDatabase] 上——
 * 同一个 Room 实例、同一套失效通知（invalidation tracker），
 * 写入与读取不会互相看不见。
 */
@Dao
interface WordbookBookDao {

    // =========================================================================
    // 词书与词条
    // =========================================================================

    /** 全部词书（内置在前，按 sortOrder 排）。 */
    @Query("SELECT * FROM wordbook_book ORDER BY sortOrder ASC, createdAt ASC")
    fun observeBooks(): Flow<List<WordbookBook>>

    /** 一次性取全部词书（播种前用）。 */
    @Query("SELECT * FROM wordbook_book ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun observeBooksOnce(): List<WordbookBook>

    @Query("SELECT * FROM wordbook_book WHERE id = :bookId LIMIT 1")
    suspend fun getBook(bookId: String): WordbookBook?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: WordbookBook)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<WordbookBook>)

    /** 删除用户导入的词书（内置词书带 `isBuiltIn = 1` 保护，删不掉）。 */
    @Query("DELETE FROM wordbook_book WHERE id = :bookId AND isBuiltIn = 0")
    suspend fun deleteUserBook(bookId: String)

    @Query("SELECT * FROM wordbook_entry WHERE bookId = :bookId")
    suspend fun getEntries(bookId: String): List<WordbookEntry>

    @Query("SELECT COUNT(*) FROM wordbook_entry WHERE bookId = :bookId")
    suspend fun countEntries(bookId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<WordbookEntry>)

    @Query("DELETE FROM wordbook_entry WHERE bookId = :bookId")
    suspend fun deleteEntries(bookId: String)

    /**
     * 删除用户词书时，连同它的词条与学习进度一起清掉。
     *
     * 词条与词书在一个事务里删：不留孤儿词条。
     * 进度也要删——否则用户删掉词书后，同名单词在新词书里会「继承」旧进度，
     * 用户明确要求「进度互不污染」，删掉词书就该彻底消失。
     */
    @Transaction
    suspend fun deleteUserBookFully(bookId: String) {
        deleteEntries(bookId)
        deleteProgressOfBook(bookId)
        clearLogsOfBook(bookId)
        deleteUserBook(bookId)
    }

    // =========================================================================
    // 学习进度（按词书隔离）
    // =========================================================================

    /** 指定词书的全部进度。 */
    @Query("SELECT * FROM word_progress WHERE bookId = :bookId")
    fun observeProgressOfBook(bookId: String): Flow<List<WordProgress>>

    /** 指定词书的某个词的进度。 */
    @Query("SELECT * FROM word_progress WHERE bookId = :bookId AND word = :word LIMIT 1")
    suspend fun getProgressOfBook(bookId: String, word: String): WordProgress?

    @Query("SELECT * FROM word_progress WHERE bookId = :bookId AND isWrongBook = 1 ORDER BY updatedAt DESC")
    fun observeWrongBookOfBook(bookId: String): Flow<List<WordProgress>>

    @Query("SELECT * FROM word_progress WHERE bookId = :bookId AND everWrong = 1 AND isWrongBook = 0 ORDER BY updatedAt DESC")
    fun observeEverWrongOfBook(bookId: String): Flow<List<WordProgress>>

    @Query("SELECT * FROM word_progress WHERE bookId = :bookId AND isMastered = 1 ORDER BY updatedAt DESC")
    fun observeMasteredOfBook(bookId: String): Flow<List<WordProgress>>

    /** 生词本（手动收藏）。按收藏更新时间倒序，后收藏的排前面。 */
    @Query("SELECT * FROM word_progress WHERE bookId = :bookId AND isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavoriteOfBook(bookId: String): Flow<List<WordProgress>>

    /** 指定词书的今日已学去重词数。 */
    @Query("SELECT COUNT(DISTINCT word) FROM word_study_log WHERE bookId = :bookId AND answeredAt >= :startOfDayMs")
    fun observeStudiedTodayCountOfBook(bookId: String, startOfDayMs: Long): Flow<Int>

    /**
     * 指定词书的作答流水。
     *
     * 合并（按天分组、正确率）在 Kotlin 侧做：流水最多几千行，
     * groupBy 一次的成本远低于给 SQLite 方言差异（strftime 的
     * 'localtime' 修饰符在各 ROM 上行为不一）交的学费。
     */
    @Query("SELECT * FROM word_study_log WHERE bookId = :bookId AND answeredAt >= :sinceMs ORDER BY answeredAt ASC")
    suspend fun logsOfBookSince(bookId: String, sinceMs: Long): List<WordStudyLog>

    @Query("SELECT COUNT(*) FROM word_progress WHERE bookId = :bookId AND level >= 2")
    fun observeMasteredCountOfBook(bookId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM word_progress WHERE bookId = :bookId AND isWrongBook = 1")
    fun observeWrongBookCountOfBook(bookId: String): Flow<Int>

    /**
     * 到期待复习数（按词书口径）：nextReviewAt 已到点且未掌握。
     * nextReviewAt > 0 的条件把「从未调度过的存量词」（恒 0）排除在外——
     * 否则首次接入时整本词书都会被算成到期。
     */
    @Query(
        "SELECT COUNT(*) FROM word_progress WHERE bookId = :bookId AND isMastered = 0 AND nextReviewAt > 0 AND nextReviewAt <= :nowMs"
    )
    fun observeDueCountOfBook(bookId: String, nowMs: Long): Flow<Int>

    /** 生词本收藏数（错词本子标签角标用）。 */
    @Query("SELECT COUNT(*) FROM word_progress WHERE bookId = :bookId AND isFavorite = 1")
    fun observeFavoriteCountOfBook(bookId: String): Flow<Int>

    // =========================================================================
    // 清理
    // =========================================================================

    /** 清空某本词书的流水（删词书时用）。 */
    @Query("DELETE FROM word_study_log WHERE bookId = :bookId")
    suspend fun clearLogsOfBook(bookId: String)

    /** 清空某本词书自某时刻起的流水。 */
    @Query("DELETE FROM word_study_log WHERE bookId = :bookId AND answeredAt >= :startOfDayMs")
    suspend fun clearLogsOfBookSince(bookId: String, startOfDayMs: Long)

    /** 清空某本词书的学习进度（删词书时用）。 */
    @Query("DELETE FROM word_progress WHERE bookId = :bookId")
    suspend fun deleteProgressOfBook(bookId: String)

    /**
     * 重置**当前词书**的数据：只清这本词书的进度与流水。
     *
     * 其他词书的数据原样保留——用户可能同时用两本词书，
     * 「重置单词数据」不该把另一本的进度也抹掉。
     */
    @Transaction
    suspend fun resetBook(bookId: String) {
        deleteProgressOfBook(bookId)
        clearLogsOfBook(bookId)
    }
}
