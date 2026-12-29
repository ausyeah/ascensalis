package com.mistakebook.data.library

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibrarySearchTest {

    @get:Rule
    val temp = TemporaryFolder()

    @After
    fun cleanup() {
        temp.root.deleteRecursively()
    }

    @Test
    fun `无需索引配置或历史块即可完成本地检索`() = runBlocking {
        val root = temp.newFolder("library")
        LibraryStore.write(File(root, "notes.md"), "矩阵求逆是线性代数的重要内容。")
        val hits = LibrarySearch.search(root, "矩阵求逆")
        assertEquals(1, hits.size)
        assertEquals("notes.md", hits[0].docName)
        assertEquals(1, hits[0].chunkIndex)
        assertTrue(hits[0].text.contains("矩阵求逆"))
    }

    @Test
    fun `检索忽略大小写并匹配完整连续查询`() = runBlocking {
        val root = temp.newFolder("library")
        LibraryStore.write(File(root, "english.md"), "Matrix Inverse and determinant.")
        assertEquals(1, LibrarySearch.search(root, "matrix inverse").size)
        assertTrue(LibrarySearch.search(root, "matrix determinant").isEmpty())
    }

    @Test
    fun `按命中密度排序并遵守 topK`() = runBlocking {
        val root = temp.newFolder("library")
        LibraryStore.write(File(root, "long.md"), "关键词。" + "背景".repeat(80) + "关键词。")
        LibraryStore.write(File(root, "short.md"), "关键词。")
        val hits = LibrarySearch.search(root, "关键词")
        assertEquals("short.md", hits[0].docName)
        assertEquals("long.md", hits[1].docName)
        assertEquals(listOf("short.md"), LibrarySearch.search(root, "关键词", topK = 1).map { it.docName })
        assertTrue(LibrarySearch.search(root, "关键词", topK = 0).isEmpty())
    }

    @Test
    fun `空查询与无匹配资料返回空结果`() = runBlocking {
        val root = temp.newFolder("library")
        LibraryStore.write(File(root, "notes.md"), "矩阵求逆。")
        assertTrue(LibrarySearch.search(root, "   ").isEmpty())
        assertTrue(LibrarySearch.search(root, "不存在").isEmpty())
    }
}
