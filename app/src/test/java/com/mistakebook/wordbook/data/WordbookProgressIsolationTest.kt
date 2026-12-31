package com.mistakebook.wordbook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「内置词书与导入词书进度互不污染」的契约单测。
 *
 * 三层保证：
 *
 * 1. **数据模型层**：[WordProgress] 的主键是 (bookId, word)，
 *    同一个单词在不同词书下是两条互不相干的记录；
 * 2. **查询层**：[WordbookBookDao] 里每一条进度 / 流水的 SELECT 都必须带
 *    bookId 过滤，否则界面上的「错词本 / 生词本 / 熟词本」会跨词书串味；
 * 3. **接口面**：[WordbookDao] 的抽象方法集合与 v0.0.160 **完全一致**，
 *    外部手写 Fake（既有单测里的）不用改就能继续编译。
 */
class WordbookProgressIsolationTest {

    private fun sourceOf(relative: String): String {
        val candidates = listOf(
            File("src/main/java/com/mistakebook/wordbook/data/$relative"),
            File("app/src/main/java/com/mistakebook/wordbook/data/$relative")
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("找不到 $relative")
    }

    private val daoSource: String by lazy { sourceOf("WordbookDao.kt") }
    private val bookDaoSource: String by lazy { sourceOf("WordbookBookDao.kt") }

    @Test
    fun `同一单词在不同词书下是两条独立进度`() {
        val inKaoyan = WordProgress(bookId = BuiltinBooks.KAOYAN, word = "abandon", level = 3, isMastered = true)
        val inUserBook = WordProgress(bookId = "user_1", word = "abandon", level = 0, isWrongBook = true)

        assertNotEquals("不同词书的进度不能相等", inKaoyan, inUserBook)
        assertEquals("abandon", inKaoyan.word)
        assertEquals("abandon", inUserBook.word)
    }

    @Test
    fun `按词书分别存放时互不覆盖`() {
        val store = mutableMapOf<Pair<String, String>, WordProgress>()
        val key1 = BuiltinBooks.KAOYAN to "abandon"
        val key2 = "user_1" to "abandon"
        store[key1] = WordProgress(bookId = key1.first, word = key1.second, level = 3)
        store[key2] = WordProgress(bookId = key2.first, word = key2.second, level = 0)

        assertEquals(2, store.size)
        assertEquals(3, store[key1]!!.level)
        assertEquals(0, store[key2]!!.level)
    }

    @Test
    fun `流水也按词书隔离`() {
        val inKaoyan = WordStudyLog(bookId = BuiltinBooks.KAOYAN, word = "abandon", isCorrect = true, studyMode = "quiz")
        val inUserBook = WordStudyLog(bookId = "user_1", word = "abandon", isCorrect = false, studyMode = "quiz")

        assertNotEquals(inKaoyan, inUserBook)
        assertEquals(BuiltinBooks.KAOYAN, inKaoyan.bookId)
        assertEquals("user_1", inUserBook.bookId)
    }

    @Test
    fun `老实体的构造参数顺序保持不变`() {
        // v3 之前第一个位置参数是 word。词书字段必须排在最后，
        // 否则既有代码里的 WordProgress("abandon", level = 2) 会静默错位。
        val progress = WordProgress("abandon", 2)
        assertEquals("abandon", progress.word)
        assertEquals(2, progress.level)
        assertEquals(BuiltinBooks.LEGACY_DEFAULT, progress.bookId)

        val log = WordStudyLog(0L, "abandon", true, "quiz", 123L)
        assertEquals("abandon", log.word)
        assertEquals(BuiltinBooks.LEGACY_DEFAULT, log.bookId)
    }

    @Test
    fun `按词书隔离的 DAO 里每条进度与流水查询都带 bookId`() {
        val progressQueries = Regex("""@Query\("([^"]*word_progress[^"]*)"""")
            .findAll(bookDaoSource)
            .map { it.groupValues[1] }
            .filter { it.contains("FROM word_progress") && !it.contains("DELETE") }
            .toList()
        assertTrue("应当有按词书的进度查询", progressQueries.isNotEmpty())
        progressQueries.forEach { sql ->
            assertTrue("进度查询必须按 bookId 过滤：$sql", sql.contains("bookId"))
        }

        val logQueries = Regex("""@Query\("([^"]*word_study_log[^"]*)"""")
            .findAll(bookDaoSource)
            .map { it.groupValues[1] }
            .filter { it.contains("FROM word_study_log") && !it.contains("DELETE") }
            .toList()
        assertTrue("应当有按词书的流水查询", logQueries.isNotEmpty())
        logQueries.forEach { sql ->
            assertTrue("流水查询必须按 bookId 过滤：$sql", sql.contains("bookId"))
        }
    }

    @Test
    fun `按词书隔离的查询方法都存在`() {
        listOf(
            "fun observeProgressOfBook(bookId: String)",
            "suspend fun getProgressOfBook(bookId: String, word: String)",
            "suspend fun logsOfBookSince(bookId: String, sinceMs: Long)",
            "fun observeStudiedTodayCountOfBook(bookId: String, startOfDayMs: Long)",
            "fun observeWrongBookOfBook(bookId: String)",
            "fun observeEverWrongOfBook(bookId: String)",
            "fun observeMasteredOfBook(bookId: String)",
            "fun observeFavoriteOfBook(bookId: String)",
            "fun observeMasteredCountOfBook(bookId: String)",
            "fun observeWrongBookCountOfBook(bookId: String)",
            "fun observeFavoriteCountOfBook(bookId: String)",
            "fun observeDueCountOfBook(bookId: String, nowMs: Long)"
        ).forEach { signature ->
            assertTrue("缺少按词书隔离的查询：$signature", bookDaoSource.contains(signature))
        }
    }

    @Test
    fun `历史 DAO 的抽象方法集合没有变`() {
        // 这些方法在 v0.0.160 就是这个签名，外部手写 Fake 按它们实现。
        // 加任何一个新抽象方法都会让那些 Fake 编译不过，所以只能新增平级 DAO。
        listOf(
            "fun observeAllProgress(): Flow<List<WordProgress>>",
            "suspend fun getProgress(word: String): WordProgress?",
            "fun observeWrongBook(): Flow<List<WordProgress>>",
            "fun observeEverWrong(): Flow<List<WordProgress>>",
            "fun observeMastered(): Flow<List<WordProgress>>",
            "fun observeFavorite(): Flow<List<WordProgress>>",
            "suspend fun upsertProgress(progress: WordProgress)",
            "suspend fun upsertAllProgress(list: List<WordProgress>)",
            "suspend fun insertStudyLog(log: WordStudyLog)",
            "fun observeStudiedTodayCount(startOfDayMs: Long): Flow<Int>",
            "suspend fun logsSince(sinceMs: Long): List<WordStudyLog>",
            "fun observeMasteredCount(): Flow<Int>",
            "fun observeWrongBookCount(): Flow<Int>",
            "fun observeDueCount(nowMs: Long): Flow<Int>",
            "fun observeFavoriteCount(): Flow<Int>",
            "suspend fun clearLogs()",
            "suspend fun clearLogsSince(startOfDayMs: Long)",
            "suspend fun clearAllProgress()"
        ).forEach { signature ->
            assertTrue("历史 DAO 方法不能改名或改签名：$signature", daoSource.contains(signature))
        }
        // 反向检查：历史 DAO 里不许出现 bookId 维度的新查询
        assertTrue(
            "历史 DAO 不该新增带 bookId 的查询",
            !daoSource.contains("observeProgressOfBook") &&
                !daoSource.contains("observeWrongBookOfBook") &&
                !daoSource.contains("observeBooks()")
        )
    }

    @Test
    fun `按词书重置只清当前词书`() {
        assertTrue("必须提供按词书重置的方法", bookDaoSource.contains("suspend fun resetBook(bookId: String)"))
        assertTrue("删除词书要连进度一起删", bookDaoSource.contains("suspend fun deleteUserBookFully(bookId: String)"))
    }

    @Test
    fun `内置词书清单固定`() {
        assertEquals(listOf(BuiltinBooks.KAOYAN, BuiltinBooks.CET46, BuiltinBooks.BASIC), BuiltinBooks.ALL)
    }
}
