package com.mistakebook.wordbook.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 内置词书数据文件的单测。
 *
 * 直接读 app/src/main/assets 下真实打包的文件（单测的工作目录是 app/），
 * 所以这里验的是**真的**随包发出去的数据，而不是一份复制品。
 *
 * 盯住几件事：词条数量与元信息对得上、每条都有单词与释义、
 * 难度落在 1..3、考研词书绝大多数词能拿到考试级别标签、体积可控。
 */
class WordbookAssetTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun asset(name: String): File {
        val candidates = listOf(
            File("src/main/assets/$name"),
            File("app/src/main/assets/$name")
        )
        return candidates.firstOrNull { it.exists() } ?: error("找不到 assets/$name")
    }

    private fun load(name: String): WordbookAssetFile =
        json.decodeFromString(asset(name).readText())

    @Test
    fun `四六级词书结构正确`() {
        val file = load("wordbook-cet46.json")

        assertEquals("cet46", file.meta?.id)
        assertEquals("四六级高频词", file.meta?.name)
        assertEquals("MIT", file.meta?.license)
        assertTrue("词条不应为空", file.words.isNotEmpty())
        assertEquals(file.meta?.total, file.words.size)
    }

    @Test
    fun `初中词书结构正确`() {
        val file = load("wordbook-basic.json")

        assertEquals("basic", file.meta?.id)
        assertEquals("初中核心词", file.meta?.name)
        assertEquals("MIT", file.meta?.license)
        assertTrue("词条不应为空", file.words.isNotEmpty())
        assertEquals(file.meta?.total, file.words.size)
    }

    @Test
    fun `每条词条都有单词释义且难度合法`() {
        listOf("wordbook-cet46.json", "wordbook-basic.json").forEach { name ->
            val file = load(name)
            file.words.forEach { row ->
                assertTrue("$name 里有空单词", row.getOrNull(0)?.isNotBlank() == true)
                assertTrue("$name 里有空释义", row.getOrNull(1)?.isNotBlank() == true)
                val difficulty = row.getOrNull(5)?.trim()?.toIntOrNull() ?: 0
                assertTrue("$name 里的难度越界：$difficulty", difficulty in 1..3)
                val freq = row.getOrNull(4)?.trim()?.toIntOrNull() ?: 0
                assertTrue("$name 里的词频为负", freq >= 0)
            }
        }
    }

    @Test
    fun `词条里的单词唯一`() {
        listOf("wordbook-cet46.json", "wordbook-basic.json").forEach { name ->
            val words = load(name).words.map { it[0].lowercase() }
            assertEquals("$name 里有重复单词", words.size, words.toSet().size)
        }
    }

    @Test
    fun `考研词书标签覆盖绝大多数词`() {
        val tags = load("wordbook-kaoyan-tags.json")
        val vocab = json.decodeFromString<VocabFile>(asset("vocab.json").readText())

        assertTrue("标签名表不应为空", tags.tagNames.isNotEmpty())
        assertTrue("标签映射不应为空", tags.tagMap.isNotEmpty())
        val covered = vocab.words.count { tags.tagMap.containsKey(it.word) }
        assertTrue("考研词书的标签覆盖率过低：$covered", covered * 10 >= vocab.words.size * 9)
    }

    @Test
    fun `内置词库体积可控`() {
        // 用户刚抱怨过安装包体积：新增的三份词书数据合计不许超过 300 KB。
        val sizes = listOf("wordbook-cet46.json", "wordbook-basic.json", "wordbook-kaoyan-tags.json")
            .map { asset(it).length() }
        val total = sizes.sum()
        assertTrue("新增词书数据合计 $total 字节，超出预算", total <= 300L * 1024)
    }

    @Test
    fun `标签中文名映射`() {
        assertEquals("四级", WordbookTagLabels.label("cet4"))
        assertEquals("考研", WordbookTagLabels.label("KY"))
        assertEquals("自定义分类", WordbookTagLabels.label("自定义分类"))
    }
}
