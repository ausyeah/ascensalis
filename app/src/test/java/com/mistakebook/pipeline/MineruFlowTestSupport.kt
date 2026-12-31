package com.mistakebook.pipeline

import android.content.Context
import android.content.ContextWrapper
import com.mistakebook.data.AppFiles
import com.mistakebook.data.local.CaptureTaskDao
import com.mistakebook.data.local.entities.CaptureTask
import com.mistakebook.data.prefs.UsageStatsStore
import com.mistakebook.R
import com.mistakebook.domain.TaskStatus
import com.mistakebook.net.mineru.ExtractResultItem
import com.mistakebook.net.mineru.ExtractResultsData
import com.mistakebook.net.mineru.FileUrlsData
import com.mistakebook.net.mineru.FileUrlsRequest
import com.mistakebook.net.mineru.MineruApi
import com.mistakebook.net.mineru.MineruEnvelope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal class MineruFlowTestContext(private val root: File) : ContextWrapper(null) {
    override fun getString(resId: Int): String = when (resId) {
        R.string.task_stage_llm_polishing -> "AI 整理中"
        else -> resId.toString()
    }

    override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
    override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
    override fun getDatabasePath(name: String): File = File(getFilesDir(), name)
}

internal class FakeCaptureTaskDao(task: CaptureTask) : CaptureTaskDao {
    private val state = MutableStateFlow(task)
    private val mutex = Mutex()

    override suspend fun insert(task: CaptureTask): Long = error("not used")
    override suspend fun update(task: CaptureTask) = mutex.withLock {
        state.value = task
    }

    override fun observeById(id: Long): Flow<CaptureTask?> = state
    override suspend fun findById(id: Long): CaptureTask? = state.value
    override suspend fun listGroup(groupId: String): List<CaptureTask> = listOf(state.value)
    override fun observeGroup(groupId: String): Flow<List<CaptureTask>> = MutableStateFlow(listOf(state.value))
    override fun observeGroupOf(id: Long): Flow<List<CaptureTask>> = MutableStateFlow(listOf(state.value))
    override suspend fun listPending(): List<CaptureTask> =
        state.value.takeIf { it.status in ACTIVE_STATUSES }?.let(::listOf).orEmpty()

    override suspend fun updateStatus(id: Long, status: TaskStatus, message: String?, now: Long) =
        mutex.withLock {
            state.value = state.value.copy(status = status, errorMessage = message, updatedAt = now)
        }

    override suspend fun updateRefinedJson(id: Long, refinedJson: String, now: Long) = mutex.withLock {
        state.value = state.value.copy(refinedJson = refinedJson, updatedAt = now)
    }

    override suspend fun updateFailure(
        id: Long,
        status: TaskStatus,
        message: String?,
        kind: String?,
        now: Long
    ) = mutex.withLock {
        if (state.value.status != TaskStatus.DONE) {
            state.value = state.value.copy(
                status = status,
                errorMessage = message,
                errorKind = kind,
                updatedAt = now
            )
        }
    }

    override suspend fun moveToParsing(id: Long, now: Long) = mutex.withLock {
        if (state.value.status != TaskStatus.FAILED) {
            state.value = state.value.copy(status = TaskStatus.PARSING, updatedAt = now)
        }
    }

    override suspend fun updateStage(id: Long, stage: String, now: Long) = mutex.withLock {
        state.value = state.value.copy(stageText = stage, updatedAt = now)
    }

    override suspend fun failUnfinished(message: String, now: Long) = mutex.withLock {
        if (state.value.status in ACTIVE_STATUSES) {
            state.value = state.value.copy(
                status = TaskStatus.FAILED,
                errorMessage = message,
                updatedAt = now
            )
        }
    }

    override suspend fun deleteById(id: Long) = Unit
    override suspend fun clearAll() = Unit

    private companion object {
        val ACTIVE_STATUSES = setOf(
            TaskStatus.PENDING,
            TaskStatus.UPLOADING,
            TaskStatus.PARSING,
            TaskStatus.LLM
        )
    }
}

internal suspend fun FakeCaptureTaskDao.awaitTerminal(): CaptureTask = withTimeout(30_000L) {
    observeById(1L).first { task ->
        task != null && task.status in setOf(TaskStatus.DONE, TaskStatus.FAILED)
    }!!
}

internal class FakeMineruApi : MineruApi {
    val batches = mutableListOf<FileUrlsRequest>()
    val stages = mutableListOf<String>()
    var polls = 0
    var downloadCalls = 0
    var pollResponses: MutableList<() -> Response<MineruEnvelope<ExtractResultsData>>> = mutableListOf()
    var zipResponse: (() -> Response<ResponseBody>)? = null
    var onDownloadStarted: (() -> Unit)? = null
    var downloadSuspends = false

    override suspend fun fileUrlsBatch(
        authorization: String,
        request: FileUrlsRequest
    ): Response<MineruEnvelope<FileUrlsData>> {
        batches += request
        return Response.success(
            MineruEnvelope(data = FileUrlsData("fake-batch", listOf("https://upload.invalid/upload")))
        )
    }

    override suspend fun uploadFile(uploadUrl: String, body: okhttp3.RequestBody): Response<ResponseBody> =
        Response.success("".toResponseBody())

    override suspend fun extractResults(
        authorization: String,
        batchId: String
    ): Response<MineruEnvelope<ExtractResultsData>> {
        polls++
        stages += "poll:$polls"
        return if (pollResponses.isEmpty()) {
            Response.success(doneEnvelope(fileName = "scan.png", zipUrl = "https://result.invalid/result.zip"))
        } else {
            pollResponses.removeAt(0).invoke()
        }
    }

    override suspend fun downloadZip(zipUrl: String): Response<ResponseBody> {
        downloadCalls++
        onDownloadStarted?.invoke()
        if (downloadSuspends) kotlinx.coroutines.awaitCancellation()
        return zipResponse?.invoke() ?: Response.success(resultZip().toResponseBody("application/zip".toMediaType()))
    }

    fun doneEnvelope(fileName: String, zipUrl: String?) = MineruEnvelope(
        data = ExtractResultsData(
            listOf(ExtractResultItem(fileName = fileName, state = "done", fullZipUrl = zipUrl))
        )
    )
}

internal fun resultZip(markdown: String = "# 题目\n\n1 + 1 = ?"): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip ->
        listOf(
            "auto/full.md" to markdown,
            "auto/images/page.png" to "fake-image",
            "auto/auto_content_list.json" to "[]"
        ).forEach { (name, content) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }
    return output.toByteArray()
}

internal class MineruFlowFixture {
    val root = Files.createTempDirectory("mineru-flow-test").toFile()
    val context = MineruFlowTestContext(root)
    val files = AppFiles(context)
    val image = File(root, "scan.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    val task = CaptureTask(
        id = 1L,
        photoPath = image.absolutePath,
        status = TaskStatus.PENDING,
        createdAt = 0L,
        updatedAt = 0L
    )
    val dao = FakeCaptureTaskDao(task)
    val repository = com.mistakebook.data.repos.CaptureTaskRepository(dao)
    val api = FakeMineruApi()
    val usage = mockk<UsageStatsStore>(relaxed = true)
    val client = MineruClient(api, files, usage)
    val llm = mockk<LlmClient>(relaxed = true)
    val settingsStore = mockk<com.mistakebook.data.prefs.SettingsStore>()

    fun close() {
        // Windows 上临时目录可能在清理瞬间被 Defender/存储感知短暂锁定，
        // File.walkBottomUp() 会因 rootDir 属性读取失败直接抛 AssertionError。
        // 测试清理不应因此让用例失败：失败就留给系统临时目录清理。
        runCatching {
            root.listFiles()?.forEach { it.deleteRecursively() }
            root.delete()
        }
    }
}

internal fun verifyLlmCalledWithImage(llm: LlmClient, exactly: Int? = null) {
    coVerify(atLeast = 1, atMost = exactly ?: Int.MAX_VALUE) {
        llm.refineJson(
            profile = any(),
            systemPrompt = any(),
            userPrompt = any(),
            imageFile = match { it.exists() },
            longEdgePx = any(),
            attachImage = true
        )
    }
}
