package com.mistakebook.data.chat

import com.mistakebook.data.AppFiles
import com.mistakebook.data.prefs.SettingsSnapshot
import com.mistakebook.net.ApiError
import com.mistakebook.net.ApiErrorKind
import com.mistakebook.net.ApiResult
import com.mistakebook.net.mineru.ExtractResultItem
import com.mistakebook.net.mineru.ExtractResultsData
import com.mistakebook.net.mineru.FileUrlsData
import com.mistakebook.net.mineru.FileUrlsRequest
import com.mistakebook.net.mineru.MineruApi
import com.mistakebook.net.mineru.MineruEnvelope
import com.mistakebook.net.ocr.OcrEngineDeps
import com.mistakebook.pipeline.FakeMineruApi
import com.mistakebook.pipeline.MineruClient
import com.mistakebook.pipeline.MineruFlowTestContext
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.File
import java.nio.file.Files

class ChatImageOcrFlowTest {
    private val roots = mutableListOf<File>()

    @After
    fun tearDown() {
        roots.forEach { path ->
            path.walkBottomUp().onEnter { it.exists() }.filter { it.exists() }.forEach { it.delete() }
        }
    }

    @Test
    fun `done with one markdown item returns OCR text and caches success`() = runBlocking {
        val fixture = chatFixture()

        val result = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }

        assertTrue(result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).data.contains("1 + 1"))
        assertTrue(fixture.ocr.alreadyTried(fixture.image))
        assertEquals(1, fixture.api.downloadCalls)
        val second = fixture.ocr.recognize(1L, fixture.image, settings) {}
        assertTrue(second is ApiResult.Success)
        assertEquals(1, fixture.api.polls)
    }

    @Test
    fun `empty markdown ends as failure and remains retryable`() = runBlocking {
        val fixture = chatFixture()
        fixture.api.zipResponse = { Response.success(com.mistakebook.pipeline.resultZip("   ").toResponseBody()) }

        val result = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }

        assertTrue(result is ApiResult.Failure)
        assertTrue((result as ApiResult.Failure).error.serverMessage.orEmpty().contains("文字"))
        assertFalse(fixture.ocr.alreadyTried(fixture.image))
        fixture.api.zipResponse = {
            Response.success(com.mistakebook.pipeline.resultZip().toResponseBody())
        }
        val retried = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }
        assertTrue(retried is ApiResult.Success)
        assertEquals(2, fixture.api.downloadCalls)
    }

    @Test
    fun `download failure ends and remains retryable`() = runBlocking {
        val fixture = chatFixture()
        fixture.api.zipResponse = { Response.error(500, "failed".toResponseBody()) }

        val result = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }

        assertTrue(result is ApiResult.Failure)
        assertFalse(fixture.ocr.alreadyTried(fixture.image))
        fixture.api.zipResponse = { Response.success(com.mistakebook.pipeline.resultZip().toResponseBody()) }
        val retried = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }
        assertTrue(retried is ApiResult.Success)
        assertEquals(2, fixture.api.downloadCalls)
    }

    @Test
    fun `corrupt zip ends as failure and remains retryable`() = runBlocking {
        val fixture = chatFixture()
        fixture.api.zipResponse = { Response.success("not a zip".toResponseBody()) }

        val result = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }

        assertTrue(result is ApiResult.Failure)
        assertTrue((result as ApiResult.Failure).error.serverMessage.orEmpty().contains("损坏"))
        assertFalse(fixture.ocr.alreadyTried(fixture.image))
        fixture.api.zipResponse = {
            Response.success(com.mistakebook.pipeline.resultZip().toResponseBody())
        }
        val retried = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }
        assertTrue(retried is ApiResult.Success)
        assertEquals(2, fixture.api.downloadCalls)
    }

    @Test
    fun `cancellation propagates and does not mark image as tried`() = runBlocking {
        val fixture = chatFixture()
        val downloadStarted = CompletableDeferred<Unit>()
        fixture.api.onDownloadStarted = { downloadStarted.complete(Unit) }
        fixture.api.downloadSuspends = true

        val result = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }
        downloadStarted.await()
        result.cancel()
        val thrown = runCatching { result.await() }.exceptionOrNull()

        assertTrue(thrown is kotlinx.coroutines.CancellationException)
        assertFalse(fixture.ocr.alreadyTried(fixture.image))
    }

    @Test
    fun `failed poll ends instead of waiting forever`() = runBlocking {
        val fixture = chatFixture()
        fixture.api.pollResponses += { Response.error(400, "bad request".toResponseBody()) }

        val result = withTimeout(15_000L) {
            fixture.ocr.recognize(1L, fixture.image, settings) {}
        }

        assertTrue(result is ApiResult.Failure)
        assertEquals(1, fixture.api.polls)
        assertFalse(fixture.ocr.alreadyTried(fixture.image))
    }

    private fun chatFixture(): ChatFixture {
        val root = Files.createTempDirectory("chat-ocr-flow-test").toFile().also { roots += it }
        val context = MineruFlowTestContext(root)
        val files = AppFiles(context)
        val image = File(root, "chat.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val api = FakeMineruApi()
        val client = MineruClient(api, files, mockk(relaxed = true))
        return ChatFixture(
            image = image,
            api = api,
            ocr = ChatImageOcr(OcrEngineDeps(client), files)
        )
    }

    private data class ChatFixture(
        val image: File,
        val api: FakeMineruApi,
        val ocr: ChatImageOcr
    )

    private val settings = SettingsSnapshot(mineruKey = "fake-mineru-key")
}
