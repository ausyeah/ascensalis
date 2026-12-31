package com.mistakebook.ui.chat

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistakebook.data.AppFiles
import com.mistakebook.data.local.MistakeBookDatabase
import com.mistakebook.data.repos.ChatRepository
import com.mistakebook.data.repos.ImageDataUrlProvider
import com.mistakebook.domain.MessageStatus
import com.mistakebook.net.llm.ToolRoundState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真实 Room 仓储回归：plot_function 注入 SVG 后，模型最终 SSE 正文为空，
 * 收尾 flush 必须把 SVG 写进数据库；关闭并重开数据库后仍能读到。
 *
 * 这是独立验收 BLOCKER 的仪器化版本（JVM 版见 ChatMessageFlusherTest）。
 */
@RunWith(AndroidJUnit4::class)
class ChatMessageFlusherInstrumentedTest {

    @Test
    fun plotSvgSurvivesDatabaseReopenWhenFinalContentIsEmpty() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "chat-flusher-test-${System.nanoTime()}.db"
        var database = Room.databaseBuilder(context, MistakeBookDatabase::class.java, dbName).build()
        try {
            var repository = repositoryOf(database, context)
            val sessionId = repository.openFreeSession()
            val messageId = repository.insertStreamingAssistantMessage(sessionId, "instrumented-test")

            val flusher = ChatMessageFlusher(
                persist = { content -> repository.updateAssistantContent(messageId, content) }
            )
            val rounds = ToolRoundState()
            // tool_call 成功后只注入跨轮正文，没有任何流式 delta。
            rounds.injectAnswer(
                "\n\n```svg\n<svg viewBox=\"0 0 720 440\"><path d=\"M0 0 L10 10\"/></svg>\n```\n\n"
            )
            assertTrue(flusher.flush(rounds.answer, rounds.thinking, rounds.thinkingMillis))
            repository.finishAssistantMessage(messageId, MessageStatus.DONE, null)

            // 关闭并重新打开同一个文件数据库。
            database.close()
            database = Room.databaseBuilder(context, MistakeBookDatabase::class.java, dbName).build()
            repository = repositoryOf(database, context)

            val reopened = database.chatDao().findMessage(messageId)
                ?: error("重开数据库后消息不存在")
            assertEquals(MessageStatus.DONE, reopened.status)
            assertTrue("重开后正文必须包含 SVG", reopened.content.contains("<svg"))
            assertTrue("重开后正文必须包含 svg 围栏", reopened.content.contains("```svg"))
        } finally {
            runCatching { database.close() }
            context.deleteDatabase(dbName)
        }
    }

    private fun repositoryOf(database: MistakeBookDatabase, context: android.content.Context) =
        ChatRepository(
            chatDao = database.chatDao(),
            questionDao = database.questionDao(),
            subjectDao = database.subjectDao(),
            memoryText = { "" },
            appFiles = AppFiles(context),
            imageDataUrls = ImageDataUrlProvider { null }
        )
}
