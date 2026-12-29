package com.mistakebook.data.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 拍题 PDF 的共享页渲染契约；资料库已不再调用 OCR 建索引。 */
class LibraryPdfRenderingContractTest {

    @Test
    fun `扫描 PDF 由资料库搜索结果跳过，不再触发索引 OCR`() {
        val search = readSource("src/main/java/com/mistakebook/data/library/LibrarySearch.kt")
        val container = readSource("src/main/java/com/mistakebook/di/AppContainer.kt")
        assertTrue("扫描 PDF 不能当成正文参与检索", search.contains("result.scannedPdf"))
        assertFalse("装配层不能保留资料库索引器", container.contains("LibraryIndexer"))
        assertFalse("装配层不能保留资料库索引 OCR", container.contains("pdfOcrFallback"))
    }

    @Test
    fun `渲染逻辑只此一份，PdfImporter 必须委托 PdfPageRenderer`() {
        val shared = readSource("src/main/java/com/mistakebook/data/pdf/PdfPageRenderer.kt")
        val importer = readSource("src/main/java/com/mistakebook/data/pdf/PdfImporter.kt")
        assertTrue(
            "共享渲染器必须带 OOM 降级（RGB_565 再试）",
            shared.contains("Bitmap.Config.RGB_565")
        )
        assertTrue(
            "PdfImporter 必须委托共享渲染器",
            importer.contains("PdfPageRenderer.render(pdfFile, wanted)")
        )
        assertFalse(
            "私有渲染副本必须删干净（两份渲染迟早改岔）",
            importer.contains("private fun renderOnePage(")
        )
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
