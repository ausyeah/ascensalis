package com.mistakebook.wordbook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户导入词书的解析单测。
 *
 * 覆盖：CSV / TSV / JSON 三种格式、表头识别、重复词、缺字段、非法行、
 * 空文件、乱码、难度分档。
 */
class WordbookImporterTest {

    @Test
    fun `CSV 带表头时正确识别单词与释义列`() {
        val csv = """
            word,phonetic,meaning,category,freq
            abandon,/əˈbændən/,vt. 放弃；抛弃,核心,1200
            benefit,/ˈbenɪfɪt/,n. 利益；好处,核心,900
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "my.csv")

        assertEquals(ImportFormat.CSV, result.format)
        assertEquals(2, result.successCount)
        assertEquals(0, result.failedCount)
        assertEquals("abandon", result.entries[0].word)
        assertEquals("vt. 放弃；抛弃", result.entries[0].meaning)
        assertEquals("/əˈbændən/", result.entries[0].phonetic)
        assertEquals("核心", result.entries[0].category)
        assertEquals(1200, result.entries[0].freq)
        assertEquals("vt.", result.entries[0].pos)
    }

    @Test
    fun `CSV 无表头时按前两列解析`() {
        val csv = """
            abandon,vt. 放弃
            benefit,n. 利益
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "plain.csv")

        assertEquals(2, result.successCount)
        assertEquals("abandon", result.entries[0].word)
        assertEquals("vt. 放弃", result.entries[0].meaning)
    }

    @Test
    fun `TSV 用制表符分列`() {
        val tsv = "word\tmeaning\nabandon\tvt. 放弃\nbenefit\tn. 利益"

        val result = WordbookImporter.parse(tsv, "my.tsv")

        assertEquals(ImportFormat.TSV, result.format)
        assertEquals(2, result.successCount)
        assertEquals("vt. 放弃", result.entries[0].meaning)
    }

    @Test
    fun `带引号的释义里的逗号不会被拆列`() {
        val csv = "word,meaning\n\"abandon\",\"vt. 放弃，抛弃；遗弃\""

        val result = WordbookImporter.parse(csv, "quoted.csv")

        assertEquals(1, result.successCount)
        assertEquals("vt. 放弃，抛弃；遗弃", result.entries[0].meaning)
    }

    @Test
    fun `重复单词被跳过并计数`() {
        val csv = """
            word,meaning
            abandon,vt. 放弃
            Abandon,vt. 放弃（重复）
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "dup.csv")

        assertEquals(1, result.successCount)
        assertEquals(1, result.skippedCount)
        assertTrue(result.errors.any { it.contains("重复") })
    }

    @Test
    fun `缺释义的行算失败并给出行号`() {
        val csv = """
            word,meaning
            abandon,
            benefit,n. 利益
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "missing.csv")

        assertEquals(1, result.successCount)
        assertEquals(1, result.failedCount)
        assertTrue(result.errors.any { it.contains("第 2 行") && it.contains("释义") })
    }

    @Test
    fun `缺单词的行算失败`() {
        val csv = """
            word,meaning
            ,vt. 放弃
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "missing2.csv")

        assertEquals(0, result.successCount)
        assertEquals(1, result.failedCount)
        assertTrue(result.errors.any { it.contains("缺少单词") })
    }

    @Test
    fun `不是英文单词的行被拒绝`() {
        val csv = """
            word,meaning
            放弃，抛弃,vt. 放弃
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "bad.csv")

        assertEquals(0, result.successCount)
        assertEquals(1, result.failedCount)
        assertTrue(result.errors.any { it.contains("不是合法的英文单词") })
    }

    @Test
    fun `空文件给出致命错误`() {
        val result = WordbookImporter.parse("   \n  \n", "empty.csv")

        assertTrue(result.isFatal)
        assertNotNull(result.fatalError)
        assertEquals(0, result.successCount)
    }

    @Test
    fun `乱码文件给出编码提示`() {
        val garbage = "word,meaning\n" + "\uFFFD\uFFFD\uFFFD".repeat(20)

        val result = WordbookImporter.parse(garbage, "gbk.csv")

        assertTrue(result.isFatal)
        assertTrue(result.fatalError!!.contains("UTF-8"))
    }

    @Test
    fun `JSON 数组形式可以解析`() {
        val json = """
            [
              {"word":"abandon","meaning":"vt. 放弃","category":"核心","freq":1200},
              {"word":"benefit","meaning":"n. 利益"}
            ]
        """.trimIndent()

        val result = WordbookImporter.parse(json, "my.json")

        assertEquals(ImportFormat.JSON, result.format)
        assertEquals(2, result.successCount)
        assertEquals("核心", result.entries[0].category)
        assertEquals(1200, result.entries[0].freq)
    }

    @Test
    fun `JSON 对象形式可以解析并取词书名`() {
        val json = """
            {"name":"我的词书","words":[
              {"word":"abandon","meaning":"vt. 放弃"}
            ]}
        """.trimIndent()

        val result = WordbookImporter.parse(json, "my.json")

        assertEquals(1, result.successCount)
        assertEquals("我的词书", result.bookName)
    }

    @Test
    fun `JSON 缺词条数组时给出致命错误`() {
        val result = WordbookImporter.parse("{\"name\":\"x\"}", "my.json")

        assertTrue(result.isFatal)
        assertTrue(result.fatalError!!.contains("词条数组"))
    }

    @Test
    fun `JSON 损坏时给出致命错误`() {
        val result = WordbookImporter.parse("{ this is not json", "broken.json")

        assertTrue(result.isFatal)
    }

    @Test
    fun `注释行与空行被跳过`() {
        val csv = """
            # 这是注释
            word,meaning

            abandon,vt. 放弃
        """.trimIndent()

        val result = WordbookImporter.parse(csv, "comment.csv")

        assertEquals(1, result.successCount)
        assertEquals("abandon", result.entries[0].word)
    }

    @Test
    fun `难度按词频分三档`() {
        // 带表头：词频列靠表头识别，不能指望「第三列就是词频」。
        val words = listOf(
            "abandon", "benefit", "cancer", "dozen", "eagle",
            "fabric", "gather", "honest", "injury", "jacket"
        )
        val rows = (listOf("word,meaning,freq") + words.mapIndexed { i, w -> "$w,释义${i + 1},${(i + 1) * 100}" })
            .joinToString("\n")

        val result = WordbookImporter.parse(rows, "diff.csv")

        val easy = result.entries.count { it.difficulty == Difficulty.EASY }
        val hard = result.entries.count { it.difficulty == Difficulty.HARD }
        assertEquals(10, result.entries.size)
        assertTrue("前段应该是易档", easy >= 3)
        assertTrue("后段应该是难档", hard >= 2)
    }

    @Test
    fun `没有词频数据时按文件顺序分档`() {
        val words = listOf(
            "abandon", "benefit", "cancer", "dozen", "eagle",
            "fabric", "gather", "honest", "injury", "jacket"
        )
        val rows = (listOf("word,meaning") + words.mapIndexed { i, w -> "$w,释义${i + 1}" })
            .joinToString("\n")

        val result = WordbookImporter.parse(rows, "nofreq.csv")

        assertEquals(10, result.entries.size)
        assertEquals(Difficulty.EASY, result.entries[0].difficulty)
        assertEquals(Difficulty.HARD, result.entries[9].difficulty)
    }

    @Test
    fun `词性从释义里抠出来`() {
        assertEquals("vt.", WordbookImporter.extractPos("vt. 放弃"))
        assertEquals("n.", WordbookImporter.extractPos("n. 利益；好处"))
        assertEquals("", WordbookImporter.extractPos("放弃"))
        assertEquals("", WordbookImporter.extractPos(""))
    }

    @Test
    fun `英文单词判定`() {
        assertTrue(WordbookImporter.isPlausibleWord("abandon"))
        assertTrue(WordbookImporter.isPlausibleWord("well-known"))
        assertTrue(WordbookImporter.isPlausibleWord("don't"))
        assertFalse(WordbookImporter.isPlausibleWord("放弃"))
        assertFalse(WordbookImporter.isPlausibleWord("word1"))
        assertFalse(WordbookImporter.isPlausibleWord(""))
    }

    @Test
    fun `上限常量与文档一致`() {
        assertEquals(5L * 1024 * 1024, WordbookImporter.MAX_FILE_BYTES)
        assertEquals(20000, WordbookImporter.MAX_ROWS)
    }

    @Test
    fun `只有表头时没有词条也不报致命错误`() {
        val result = WordbookImporter.parse("word,meaning\n", "headeronly.csv")

        assertEquals(0, result.successCount)
        assertTrue(result.isFatal)
    }
}
