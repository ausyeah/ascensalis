package com.mistakebook.pipeline

import com.mistakebook.data.prefs.LlmProfile
import com.mistakebook.data.prefs.OcrProfile
import com.mistakebook.data.prefs.SettingsSnapshot
import com.mistakebook.domain.TaskStatus
import com.mistakebook.net.ApiError
import com.mistakebook.net.ApiErrorKind
import com.mistakebook.net.ApiResult
import com.mistakebook.net.mineru.ExtractResultsData
import com.mistakebook.net.mineru.MineruEnvelope
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.ByteArrayOutputStream

class RecognitionEngineMineruFlowTest {
    private val fixtures = mutableListOf<MineruFlowFixture>()

    @After
    fun tearDown() {
        fixtures.forEach { it.close() }
    }

    @Test
    fun `done with one item reaches LLM then DONE with original image`() = runBlocking {
        val fixture = fixture(llmResult = llmSuccess())
        val statuses = mutableListOf<TaskStatus>()
        val stages = mutableListOf<String>()
        val observer = launch(
            context = Dispatchers.Unconfined,
            start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED
        ) {
            fixture.repository.observeById(1L).collect { task ->
                if (task != null) {
                    statuses += task.status
                    if (task.stageText.isNotBlank()) stages += task.stageText
                }
            }
        }

        val engine = engine(fixture)
        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()
        observer.cancelAndJoin()

        assertEquals(TaskStatus.DONE, result.status)
        assertTrue(result.stageText.isBlank())
        assertTrue(result.markdown.orEmpty().contains("1 + 1"))
        assertTrue(result.refinedJson.orEmpty().contains("1+1=?"))
        assertTrue(
            "下载结果后必须进入 LLM 阶段: $statuses",
            statuses.indexOf(TaskStatus.LLM) > statuses.indexOf(TaskStatus.PARSING)
        )
        assertTrue("必须展示下载/解析阶段: $stages", stages.any { it.contains("下载并解析") })
        assertTrue(stages.any { it.contains("state=done") && it.contains("返回1项") })
        verifyLlmCalledWithImage(fixture.llm)
    }

    @Test
    fun `cached markdown skips MinerU but still finishes through LLM`() = runBlocking {
        val fixture = fixture(llmResult = llmSuccess())
        fixture.dao.update(fixture.task.copy(markdown = "# 缓存题目\n\n2 + 2 = ?"))
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.DONE, result.status)
        assertEquals(0, fixture.api.batches.size)
        coVerify(exactly = 1) { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) }
        verifyLlmCalledWithImage(fixture.llm)
    }

    @Test
    fun `empty markdown falls back to vision and reaches terminal`() = runBlocking {
        val fixture = fixture(llmResult = llmSuccess())
        fixture.api.zipResponse = { Response.success(resultZip("   ").toResponseBody()) }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.DONE, result.status)
        coVerify(exactly = 1) { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) }
        verifyLlmCalledWithImage(fixture.llm)
    }

    @Test
    fun `empty markdown without a usable fallback ends with clear error`() = runBlocking {
        val fixture = fixture(
            llmResult = ApiResult.Failure(
                ApiError(ApiErrorKind.NETWORK, serverMessage = "大模型连接失败")
            )
        )
        fixture.api.zipResponse = { Response.success(resultZip("").toResponseBody()) }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.errorMessage.orEmpty().contains("文字"))
        assertTrue(result.errorMessage.orEmpty().contains("大模型"))
        assertFalse(result.stageText.orEmpty().contains("state=done"))
    }

    @Test
    fun `download HTTP failure ends with error`() = runBlocking {
        val fixture = fixture(llmResult = llmFailure("大模型连接失败"))
        fixture.api.zipResponse = { Response.error(503, "unavailable".toResponseBody()) }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.errorMessage.orEmpty().contains("大模型"))
        assertEquals(1, fixture.api.downloadCalls)
    }

    @Test
    fun `corrupt zip ends with a readable error`() = runBlocking {
        val fixture = fixture(llmResult = llmFailure("大模型连接失败"))
        fixture.api.zipResponse = { Response.success("not a zip".toResponseBody()) }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.errorMessage.orEmpty().contains("损坏"))
        assertTrue(result.errorMessage.orEmpty().contains("大模型"))
    }

    @Test
    fun `zip without full markdown ends with a readable error`() = runBlocking {
        val fixture = fixture(llmResult = llmFailure("大模型连接失败"))
        val zipWithoutMarkdown = ByteArrayOutputStream().also { output ->
            java.util.zip.ZipOutputStream(output).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("images/page.png"))
                zip.write(byteArrayOf(1, 2, 3))
                zip.closeEntry()
            }
        }.toByteArray()
        fixture.api.zipResponse = { Response.success(zipWithoutMarkdown.toResponseBody()) }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.errorMessage.orEmpty().contains("full.md"))
        assertTrue(result.errorMessage.orEmpty().contains("大模型"))
    }

    @Test
    fun `poll HTTP failure ends instead of remaining loading`() = runBlocking {
        val fixture = fixture(llmResult = llmFailure("大模型连接失败"))
        fixture.api.pollResponses += { Response.error(400, "bad request".toResponseBody()) }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertEquals(1, fixture.api.polls)
        assertTrue(result.errorMessage.orEmpty().contains("大模型"))
    }

    @Test
    fun `empty poll result followed by done continues normally`() = runBlocking {
        val fixture = fixture(llmResult = llmSuccess())
        fixture.api.pollResponses += {
            Response.success(MineruEnvelope(data = ExtractResultsData(emptyList())))
        }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.DONE, result.status)
        assertEquals(2, fixture.api.polls)
    }

    @Test
    fun `cancel during download stops and never invokes LLM fallback`() = runBlocking {
        val fixture = fixture(llmResult = llmSuccess())
        val downloadStarted = CompletableDeferred<Unit>()
        fixture.api.onDownloadStarted = { downloadStarted.complete(Unit) }
        fixture.api.downloadSuspends = true
        val engine = engine(fixture)
        engine.submit(1L)

        downloadStarted.await()
        engine.cancel(1L)
        val result = fixture.dao.awaitTerminal()
        delay(100L)

        assertEquals(TaskStatus.FAILED, result.status)
        assertEquals(RecognitionEngine.CANCELLED_MESSAGE, result.errorMessage)
        coVerify(exactly = 0) { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `cancel during LLM polishing ends as cancelled`() = runBlocking {
        val fixture = fixture()
        val polishingStarted = CompletableDeferred<Unit>()
        coEvery { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) } coAnswers {
            polishingStarted.complete(Unit)
            awaitCancellation()
        }
        val engine = engine(fixture)
        engine.submit(1L)

        polishingStarted.await()
        engine.cancel(1L)
        val result = fixture.dao.awaitTerminal()
        delay(100L)

        assertEquals(RecognitionEngine.CANCELLED_MESSAGE, result.errorMessage)
        coVerify(exactly = 1) { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `successful OCR with failing LLM falls back to vision rather than loading forever`() = runBlocking {
        val fixture = fixture(
            llmResults = listOf(
                ApiResult.Failure(ApiError(ApiErrorKind.NETWORK, serverMessage = "整理请求失败")),
                llmSuccess()
            )
        )
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.DONE, result.status)
        coVerify(exactly = 2) { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) }
        verifyLlmCalledWithImage(fixture.llm)
    }

    @Test
    fun `done without a result URL ends with an error`() = runBlocking {
        val fixture = fixture(llmResult = llmFailure("大模型连接失败"))
        fixture.api.pollResponses += {
            Response.success(fixture.api.doneEnvelope("scan.png", zipUrl = null))
        }
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.errorMessage.orEmpty().contains("结果包地址"))
        assertEquals(0, fixture.api.downloadCalls)
    }

    @Test
    fun `mineru without a configured LLM ends before upload with configuration error`() = runBlocking {
        val fixture = fixture()
        coEvery { fixture.settingsStore.snapshotNow() } returns SettingsSnapshot(
            mineruKey = "fake-mineru-key",
            ocrProfiles = listOf(OcrProfile.defaultMineru("fake-mineru-key"))
        )
        val engine = engine(fixture)

        engine.submit(1L)
        val result = fixture.dao.awaitTerminal()

        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.errorMessage.orEmpty().contains("大模型"))
        assertFalse(result.stageText.orEmpty().contains("state=done"))
        assertEquals(0, fixture.api.batches.size)
        assertEquals(0, fixture.api.downloadCalls)
        coVerify(exactly = 0) { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) }
    }

    private fun fixture(
        llmResult: ApiResult<String> = llmSuccess(),
        llmResults: List<ApiResult<String>>? = null
    ): MineruFlowFixture = runBlocking {
        val fixture = MineruFlowFixture().also { fixtures += it }
        val settings = SettingsSnapshot(
            mineruKey = "fake-mineru-key",
            ocrProfiles = listOf(OcrProfile.defaultMineru("fake-mineru-key")),
            llmProfiles = listOf(
                LlmProfile(
                    name = "Fake multimodal",
                    baseUrl = "http://10.0.2.2:9999/v1",
                    apiKey = "fake-llm-key",
                    model = "fake-vision-model"
                )
            )
        )
        coEvery { fixture.settingsStore.snapshotNow() } returns settings
        if (llmResults == null) {
            coEvery { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) } returns llmResult
        } else {
            coEvery { fixture.llm.refineJson(any(), any(), any(), any(), any(), any()) } returnsMany llmResults
        }
        fixture
    }

    private fun engine(fixture: MineruFlowFixture) = RecognitionEngine(
        taskRepository = fixture.repository,
        mineruClient = fixture.client,
        llmClient = fixture.llm,
        settingsStore = fixture.settingsStore,
        files = fixture.files,
        appContext = fixture.context
    )

    private fun llmSuccess() = ApiResult.Success("{\"items\":[{\"stem\":\"1+1=?\",\"answer\":\"2\"}]}")
    private fun llmFailure(message: String) = ApiResult.Failure(
        ApiError(ApiErrorKind.NETWORK, serverMessage = message)
    )
}
