package com.mistakebook.data.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 资料库本地关键词检索：不联网、不依赖历史索引数据。 */
object LibrarySearch {

    data class Hit(
        val docName: String,
        val chunkIndex: Int,
        val text: String,
        val score: Double
    )

    suspend fun search(root: File, query: String, topK: Int = 6): List<Hit> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || topK <= 0) return emptyList()
        return withContext(Dispatchers.IO) {
            val needle = trimmed.lowercase()
            LibraryStore.list(root)
                .flatMap { file ->
                    val result = runCatching { LibraryStore.readDetailed(file) }.getOrNull()
                        ?: return@flatMap emptyList()
                    if (result.scannedPdf || result.text.isBlank()) return@flatMap emptyList()
                    LibraryChunker.chunk(file.name, result.text)
                        .mapIndexedNotNull { index, chunk ->
                            if (!chunk.lowercase().contains(needle)) {
                                null
                            } else {
                                val score = trimmed.length.toDouble() /
                                    chunk.length.coerceAtLeast(1).toDouble()
                                Hit(file.name, index + 1, chunk, score)
                            }
                        }
                }
                .sortedWith(
                    compareByDescending<Hit> { it.score }
                        .thenBy { it.docName.lowercase() }
                        .thenBy { it.chunkIndex }
                )
                .take(topK)
        }
    }
}
