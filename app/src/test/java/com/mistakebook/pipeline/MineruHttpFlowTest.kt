package com.mistakebook.pipeline

import com.mistakebook.data.AppFiles
import com.mistakebook.data.prefs.UsageStatsStore
import com.mistakebook.net.ApiErrorKind
import com.mistakebook.net.ApiResult
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlin.concurrent.thread

class MineruHttpFlowTest {
    private lateinit var serverSocket: ServerSocket
    private lateinit var root: File
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var pollResponse: () -> TestResponse = {
        json(
            """{"code":0,"msg":"ok","data":{"extract_result":[{"file_name":"scan.png","state":"done","full_zip_url":"${url("download?signature=test")}"}]}}"""
        )
    }
    private var downloadResponse: () -> TestResponse = {
        TestResponse(contentType = "application/zip", body = resultZip())
    }

    @Before
    fun setUp() {
        serverSocket = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true, name = "mineru-fake-http") {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: java.io.IOException) {
                    break
                }
                thread(isDaemon = true, name = "mineru-fake-connection") {
                    socket.use { serve(it) }
                }
            }
        }
        root = Files.createTempDirectory("mineru-http-flow").toFile()
    }

    @After
    fun tearDown() {
        serverSocket.close()
        root.walkBottomUp().onEnter { it.exists() }.filter { it.exists() }.forEach { it.delete() }
    }

    @Test
    fun `real http done with one item reaches markdown success`() = runBlocking {
        val result = recognize()

        assertTrue("expected success, got $result", result is ApiResult.Success)
        val outcome = (result as ApiResult.Success).data
        assertEquals("batch-http", outcome.batchId)
        assertTrue("unexpected markdown: ${outcome.markdown}", outcome.markdown.contains("1 + 1"))
        assertTrue(File(root, "files/mineru/1/auto/full.md").readText().contains("1 + 1"))
        assertEquals(
            listOf("/file-urls/batch", "/upload", "/extract-results/batch/batch-http", "/download"),
            requests.map { it.path }
        )
        assertEquals(listOf("POST", "PUT", "GET", "GET"), requests.map { it.method })
        assertTrue(
            "signed download must not carry Authorization",
            requests.filter { it.path != "/upload" && it.path != "/download" }
                .all { it.authorization.startsWith("Bearer ") }
        )
        assertEquals("", requests.single { it.path == "/download" }.authorization)
        assertEquals("", requests.single { it.path == "/upload" }.authorization)
    }

    @Test
    fun `real http download failure ends with rate limit error`() = runBlocking {
        downloadResponse = { TestResponse(status = 503, body = "unavailable".toByteArray()) }

        val result = recognize()

        assertTrue(result is ApiResult.Failure)
        assertFalse(File(root, "files/mineru/1/auto/full.md").exists())
        assertEquals(
            "unexpected download failure: ${(result as ApiResult.Failure).error}",
            ApiErrorKind.RATE_LIMIT,
            (result as ApiResult.Failure).error.kind
        )
        assertEquals(4, requests.size)
    }

    @Test
    fun `real http empty result then one done item still downloads and succeeds`() = runBlocking {
        val emptyPoll = json("""{"code":0,"msg":"ok","data":{"extract_result":[]}}""")
        var firstPoll = true
        pollResponse = {
            if (firstPoll) {
                firstPoll = false
                emptyPoll
            } else {
                defaultDoneResponse()
            }
        }

        val result = recognize()

        assertTrue("expected success, got $result", result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).data.markdown.contains("1 + 1"))
        assertEquals(
            listOf(
                "/file-urls/batch",
                "/upload",
                "/extract-results/batch/batch-http",
                "/extract-results/batch/batch-http",
                "/download"
            ),
            requests.map { it.path }
        )
        assertEquals(1, requests.count { it.path == "/download" })
    }

    @Test
    fun `real http persistent non success polls end with failure and no download`() = runBlocking {
        pollResponse = { TestResponse(status = 503, body = "unavailable".toByteArray()) }

        val result = recognize()

        assertTrue(result is ApiResult.Failure)
        assertEquals(ApiErrorKind.RATE_LIMIT, (result as ApiResult.Failure).error.kind)
        assertEquals(
            MineruClient.MAX_POLL_ERRORS,
            requests.count { it.path == "/extract-results/batch/batch-http" }
        )
        assertEquals(0, requests.count { it.path == "/download" })
    }

    private suspend fun recognize(): ApiResult<MineruOutcome> {
        val contentType = "application/json".toMediaType()
        val api = Retrofit.Builder()
            .baseUrl(url("/"))
            .client(OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build())
            .addConverterFactory(Json.asConverterFactory(contentType))
            .build()
            .create(com.mistakebook.net.mineru.MineruApi::class.java)
        val files = AppFiles(MineruFlowTestContext(root))
        val image = File(root, "scan.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val client = MineruClient(api, files, mockk<UsageStatsStore>(relaxed = true))
        return withTimeout(20_000L) {
            client.recognize(
                taskId = 1L,
                file = image,
                fileName = "scan.png",
                mineruKey = "fake-llm-key",
                modelVersion = "vlm",
                language = "zh",
                forceOcr = true,
                onStage = {}
            )
        }
    }

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val requestLine = input.readLine().orEmpty()
        if (requestLine.isBlank()) return
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            val separator = line.indexOf(':')
            if (separator > 0) {
                headers[line.substring(0, separator).lowercase()] = line.substring(separator + 1).trim()
            }
        }
        var remaining = headers["content-length"]?.toIntOrNull() ?: 0
        while (remaining > 0) {
            val read = input.read()
            if (read < 0) break
            remaining--
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrElse(0) { "" }
        val path = parts.getOrElse(1) { "" }
        val route = path.substringBefore('?')
        requests += RecordedRequest(method, route, headers["authorization"].orEmpty())
        val response = when (route) {
            "/file-urls/batch" -> json(
                """{"code":0,"msg":"ok","data":{"batch_id":"batch-http","file_urls":["${url("upload")}"]}}"""
            )
            "/upload" -> TestResponse()
            "/extract-results/batch/batch-http" -> pollResponse()
            "/download" -> downloadResponse()
            else -> TestResponse(status = 404)
        }
        val reason = when (response.status) {
            200 -> "OK"
            404 -> "Not Found"
            503 -> "Service Unavailable"
            else -> "Test"
        }
        val output = socket.getOutputStream()
        val header = buildString {
            append("HTTP/1.1 ").append(response.status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(response.contentType).append("\r\n")
            append("Content-Length: ").append(response.body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.ISO_8859_1))
        output.write(response.body)
        output.flush()
    }

    private fun url(path: String): String =
        "http://127.0.0.1:${serverSocket.localPort}/${path.removePrefix("/")}"

    private fun json(body: String): TestResponse = TestResponse(body = body.toByteArray())

    private fun defaultDoneResponse(): TestResponse = json(
        """{"code":0,"msg":"ok","data":{"extract_result":[{"file_name":"scan.png","state":"done","full_zip_url":"${url("download?signature=test")}"}]}}"""
    )

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val authorization: String
    )

    private data class TestResponse(
        val status: Int = 200,
        val contentType: String = "application/json",
        val body: ByteArray = ByteArray(0)
    )
}
