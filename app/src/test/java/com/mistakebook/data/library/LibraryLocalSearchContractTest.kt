package com.mistakebook.data.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LibraryLocalSearchContractTest {

    @Test
    fun `运行时不再引用向量化或资料库索引器`() {
        val root = File("src/main/java/com/mistakebook")
        val candidates = listOf(root, File("../$root"), File("app/src/main/java/com/mistakebook"))
        val sourceRoot = candidates.firstOrNull { it.exists() }
            ?: error("Cannot find Kotlin source root")
        val forbidden = Regex(
            """EmbeddingClient|EmbeddingConfig|EmbeddingDto|EmbeddingEndpoint|LibraryIndexer|LibrarySearchFusion|VectorMath|embeddingConfigNow|setEmbeddingConfig|libraryPdfOcrCacheDir"""
        )
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.relativeTo(sourceRoot).path.startsWith("data${File.separator}local").not() }
            .filter { it.relativeTo(sourceRoot).path.startsWith("data${File.separator}prefs${File.separator}SettingsStore").not() }
            .forEach { file ->
                assertFalse("${file.path} 仍引用已移除的向量化实现", forbidden.containsMatchIn(file.readText()))
            }
    }

    @Test
    fun `资料库页面与工具只描述本地关键词检索`() {
        val screen = readSource("src/main/java/com/mistakebook/ui/library/LibraryScreen.kt")
        val tools = readSource("src/main/java/com/mistakebook/data/library/LibraryTools.kt")
        assertTrue(screen.contains("LibrarySearch.search(root, query)"))
        assertTrue(screen.contains("LibraryStore.resolveLibraryPath(root, hit.docName)"))
        assertTrue(tools.contains("本地关键词检索"))
        assertFalse(tools.contains("建立索引"))
        assertFalse(tools.contains("语义相似"))
    }

    @Test
    fun `资料库徽章按真实文件数判断且保留旧徽章 key`() {
        val badge = readSource("src/main/java/com/mistakebook/domain/BadgeEngine.kt")
        val repository = readSource("src/main/java/com/mistakebook/data/library/BadgeRepository.kt")
        assertTrue(badge.contains("FIRST_DOC(\"first_doc\", \"首次入库\""))
        assertFalse(badge.contains("FIRST_DOC(\"first_doc\", \"建立索引\""))
        assertTrue(repository.contains("LibraryStore.list(LibraryStore.ensureDir(container.files.rootDir)).size"))
        assertFalse(repository.contains("libraryChunkDao().countDocs()"))
    }

    @Test
    fun `旧 Room 索引表与数据库版本保留以兼容升级`() {
        val database = readSource("src/main/java/com/mistakebook/data/local/MistakeBookDatabase.kt")
        assertTrue(database.contains("MISTAKE_BOOK_DB_VERSION = 13"))
        assertTrue(database.contains("library_chunks"))
    }

    private fun readSource(path: String): String {
        val candidates = listOf(
            File(path),
            File("../$path"),
            File(path.removePrefix("app/")),
            File("../" + path.removePrefix("app/"))
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: throw IllegalArgumentException("Cannot find file: $path among $candidates")
        return file.readText()
    }
}
