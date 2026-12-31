package com.mistakebook.wordbook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 词书清单合并规则的回归测试（v0.0.162 修的崩溃）。
 *
 * ## 曾经的崩溃
 *
 * v0.0.161 里，导入词书后打开「词书」列表会**直接把 App 崩掉**：
 *
 * ```
 * java.lang.IllegalArgumentException: Key "user_1798704847587" was already used.
 * If you are using LazyColumn/Row please make sure you provide a unique key for each item.
 * ```
 *
 * 根因：词书清单有两个来源——Room 变更通知（整体替换一次）与
 * 导入后的乐观追加（`books = it.books + book`）。两者撞车时，
 * 清单里会出现**两条同 id 的记录**；列表按 `key = { it.id }` 渲染，
 * 同 key 被 Compose 判为「重复 key」，直接抛异常把 App 打死。
 *
 * 修法：合并规则改成「同 id 就地替换」（[withBook]），
 * 两种时序算出来的清单完全一样，且同一本词书永远只有一条。
 */
class WordbookBookListTest {

    private fun book(
        id: String,
        name: String = "词书-$id",
        count: Int = 10,
        builtIn: Boolean = false
    ) = WordbookBook(
        id = id,
        name = name,
        source = if (builtIn) "内置" else "用户导入",
        license = "MIT",
        isBuiltIn = builtIn,
        entryCount = count
    )

    private val kaoyan = book("builtin_kaoyan", "考研核心词", 4356, builtIn = true)
    private val cet46 = book("builtin_cet46", "四六级高频词", 1200, builtIn = true)
    private val mine = book("user_1", "my-vocab", 6)

    @Test
    fun `清单里没有这本词书时追加到末尾`() {
        val result = listOf(kaoyan, cet46).withBook(mine)
        assertEquals(3, result.size)
        assertEquals(listOf("builtin_kaoyan", "builtin_cet46", "user_1"), result.map { it.id })
    }

    @Test
    fun `清单里已有同 id 的词书时就地替换而不是再追加一条`() {
        val result = listOf(kaoyan, mine, cet46).withBook(mine)
        assertEquals("同 id 只能有一条，否则 Compose 会判重复 key 直接崩", 3, result.size)
        assertEquals(1, result.count { it.id == "user_1" })
    }

    @Test
    fun `替换时用新数据覆盖旧数据`() {
        val stale = mine.copy(name = "旧名字", entryCount = 3)
        val fresh = mine.copy(name = "新名字", entryCount = 6)
        val result = listOf(kaoyan, stale).withBook(fresh)
        assertEquals(2, result.size)
        assertEquals("新名字", result.first { it.id == "user_1" }.name)
        assertEquals(6, result.first { it.id == "user_1" }.entryCount)
    }

    @Test
    fun `连续并入同一本词书结果稳定（乐观追加与 Room 通知两种时序都要对）`() {
        // 时序一：乐观追加先到，随后 Room 通知整体替换
        val optimistic = listOf(kaoyan).withBook(mine)
        val afterRoom = listOf(kaoyan, mine) // Room 发来的清单里已经有这本
        // 时序二：Room 通知先到，随后乐观追加
        val optimisticLate = afterRoom.withBook(mine)

        assertEquals(optimistic.map { it.id }, optimisticLate.map { it.id })
        assertEquals(1, optimisticLate.count { it.id == "user_1" })
    }

    @Test
    fun `并入后清单里所有 id 唯一`() {
        val result = listOf(kaoyan, cet46)
            .withBook(mine)
            .withBook(mine.copy(name = "再导一次"))
            .withBook(book("user_2", "另一本", 3))
        val ids = result.map { it.id }
        assertEquals("id 不能重复", ids.size, ids.distinct().size)
        assertTrue(result.any { it.id == "user_2" })
    }

    @Test
    fun `移除词书会清掉全部同 id 的残留`() {
        val result = listOf(kaoyan, mine, mine).withoutBook("user_1")
        assertEquals(1, result.size)
        assertEquals("builtin_kaoyan", result.first().id)
    }
}
