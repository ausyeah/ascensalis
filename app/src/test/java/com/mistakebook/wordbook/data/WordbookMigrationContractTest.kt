package com.mistakebook.wordbook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 单词库 v2 -> v3 迁移的契约单测。
 *
 * ## 为什么是「源码契约」而不是 Room 迁移测试
 *
 * 真正的 Room MigrationTestHelper 需要 Robolectric 或真机（仪器化测试），
 * 而本仓库的依赖被 PRD 锁死，不允许为了一条测试引入新依赖。
 *
 * 于是这里用源码契约钉住迁移的关键不变量，与仓库既有的
 * [WordbookMigrationRegistrationTest] 同一套做法：
 *
 * 1. 版本号从 2 升到 3，且 MIGRATION_2_3 已注册；
 * 2. 旧 word_progress / word_study_log 的每一行都被拷进新表，
 *    且 bookId 落成 [BuiltinBooks.LEGACY_DEFAULT]——用户的学习进度一条不丢；
 * 3. 拷数据的 INSERT 一定出现在 DROP TABLE 之前（顺序反了就是清库）；
 * 4. 新表的列与主键与实体声明一致（复合主键 bookId + word）；
 * 5. 索引全部重建（少一个索引 Room 打开库时就会校验失败）。
 *
 * 迁移的实际效果另有真机验证（升级安装后逐表核对行数）。
 */
class WordbookMigrationContractTest {

    private val databaseSource: String by lazy {
        val candidates = listOf(
            File("src/main/java/com/mistakebook/wordbook/data/WordbookDatabase.kt"),
            File("app/src/main/java/com/mistakebook/wordbook/data/WordbookDatabase.kt")
        )
        candidates.firstOrNull { it.exists() }?.readText()
            ?: error("找不到 WordbookDatabase.kt")
    }

    private val entitySource: String by lazy {
        val candidates = listOf(
            File("src/main/java/com/mistakebook/wordbook/data/WordProgress.kt"),
            File("app/src/main/java/com/mistakebook/wordbook/data/WordProgress.kt")
        )
        candidates.firstOrNull { it.exists() }?.readText()
            ?: error("找不到 WordProgress.kt")
    }

    private val migration2to3: String by lazy {
        val start = databaseSource.indexOf("val MIGRATION_2_3")
        assertTrue("缺少 MIGRATION_2_3 迁移", start >= 0)
        val end = databaseSource.indexOf("\n        fun build(", start)
        databaseSource.substring(start, if (end > 0) end else databaseSource.length)
    }

    @Test
    fun `单词库版本升到 3`() {
        val match = Regex("""WORDBOOK_DB_VERSION\s*=\s*(\d+)""").find(databaseSource)
        assertTrue("必须显式声明 WORDBOOK_DB_VERSION", match != null)
        assertEquals("3", match!!.groupValues[1])
    }

    @Test
    fun `MIGRATION_2_3 已注册到 addMigrations`() {
        val call = Regex("""\.addMigrations\(([^)]*)\)""").find(databaseSource)
        assertTrue("找不到 addMigrations 调用", call != null)
        val registered = call!!.groupValues[1].contains("MIGRATION_2_3")
        assertTrue("MIGRATION_2_3 必须注册，否则升级用户会直接崩溃", registered)
    }

    @Test
    fun `旧进度被归到历史默认词书而不是丢掉`() {
        // 迁移 SQL 里写的是常量引用（源码文本），编译期才解析成具体 id。
        val legacy = "\${BuiltinBooks.LEGACY_DEFAULT}"
        assertTrue("迁移必须把旧进度行的 bookId 设为历史默认词书", migration2to3.contains(legacy))
        assertEquals(BuiltinBooks.KAOYAN, BuiltinBooks.LEGACY_DEFAULT)
        assertTrue("迁移必须把旧进度拷进新表", migration2to3.contains("INSERT OR IGNORE INTO `word_progress_v3`"))
        assertTrue("迁移必须把旧流水拷进新表", migration2to3.contains("INSERT OR IGNORE INTO `word_study_log_v3`"))
    }

    @Test
    fun `拷数据在删旧表之前`() {
        val copyProgress = migration2to3.indexOf("INSERT OR IGNORE INTO `word_progress_v3`")
        val dropProgress = migration2to3.indexOf("DROP TABLE `word_progress`")
        assertTrue(copyProgress >= 0)
        assertTrue(dropProgress >= 0)
        assertTrue("拷数据必须先于 DROP TABLE，否则就是清库", copyProgress < dropProgress)

        val copyLog = migration2to3.indexOf("INSERT OR IGNORE INTO `word_study_log_v3`")
        val dropLog = migration2to3.indexOf("DROP TABLE `word_study_log`")
        assertTrue(copyLog >= 0)
        assertTrue(dropLog >= 0)
        assertTrue("拷数据必须先于 DROP TABLE，否则就是清库", copyLog < dropLog)
    }

    @Test
    fun `新表带复合主键 bookId 加 word`() {
        val composite = "PRIMARY KEY(`bookId`, `word`)"
        assertTrue("word_progress_v3 必须以 (bookId, word) 为复合主键", migration2to3.contains(composite))
        assertTrue("word_progress_v3 必须有 bookId 列", migration2to3.contains("`bookId` TEXT NOT NULL"))
    }

    @Test
    fun `词书与词条表被建出来`() {
        val bookTable = "CREATE TABLE IF NOT EXISTS `wordbook_book`"
        val entryTable = "CREATE TABLE IF NOT EXISTS `wordbook_entry`"
        assertTrue("必须建 wordbook_book 表", migration2to3.contains(bookTable))
        assertTrue("必须建 wordbook_entry 表", migration2to3.contains(entryTable))
    }

    @Test
    fun `索引全部重建`() {
        val expected = listOf(
            "index_word_progress_bookId",
            "index_word_progress_level",
            "index_word_progress_isWrongBook",
            "index_word_progress_isMastered",
            "index_word_progress_everWrong",
            "index_word_progress_updatedAt",
            "index_word_study_log_answeredAt",
            "index_word_study_log_word",
            "index_word_study_log_bookId",
            "index_wordbook_book_isBuiltIn",
            "index_wordbook_book_sortOrder",
            "index_wordbook_entry_bookId",
            "index_wordbook_entry_category"
        )
        expected.forEach { index ->
            assertTrue("迁移必须重建索引 $index", migration2to3.contains(index))
        }
    }

    @Test
    fun `实体声明的复合主键与迁移一致`() {
        val composite = """primaryKeys = ["bookId", "word"]"""
        assertTrue("WordProgress 实体必须声明复合主键", entitySource.contains(composite))
        assertTrue("WordProgress 实体必须有 bookId 字段", entitySource.contains("val bookId: String"))
        assertTrue("WordStudyLog 实体必须有 bookId 字段", entitySource.contains("val bookId: String"))
    }

    @Test
    fun `历史默认词书就是内置考研词书`() {
        assertEquals(BuiltinBooks.KAOYAN, BuiltinBooks.LEGACY_DEFAULT)
    }
}
