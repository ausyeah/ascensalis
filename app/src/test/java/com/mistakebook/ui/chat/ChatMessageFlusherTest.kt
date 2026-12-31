package com.mistakebook.ui.chat

import com.mistakebook.data.local.ChatDao
import com.mistakebook.data.local.QuestionDao
import com.mistakebook.data.local.SubjectDao
import com.mistakebook.data.local.entities.ChatMessage
import com.mistakebook.data.repos.ChatRepository
import com.mistakebook.data.repos.ImageDataUrlProvider
import com.mistakebook.domain.ChatRole
import com.mistakebook.domain.MessageStatus
import com.mistakebook.net.llm.ToolRoundState
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流式助手消息落库的回归：工具注入（plot_function 的 SVG）后，即便模型
 * 最终 SSE content 为空、没有任何流式 delta，收尾 flush 也必须落库。
 *
 * 用真实的 [ChatRepository.updateAssistantContent] / [ChatRepository.finishAssistantMessage]
 * 代码路径（仅 DAO 用内存桩），模拟完整链路：
 * tool_call 成功 → injectAnswer 注入 SVG → 空正文收尾 → 重新打开仓储读消息。
 */
class ChatMessageFlusherTest {

    private companion object {
        const val MESSAGE_ID = 42L
    }

    @Test
    fun `没有任何内容时 flush 不写库`() = runBlocking {
        var writes = 0
        val flusher = ChatMessageFlusher(persist = { writes++ })

        assertFalse(flusher.flush("", "", 0L))
        assertEquals(0, writes)
    }

    @Test
    fun `只有工具注入了 SVG 且没有流式 delta 时仍然判脏`() {
        val rounds = ToolRoundState()
        val flusher = ChatMessageFlusher(persist = {})

        rounds.injectAnswer("\n\n```svg\n<svg></svg>\n```\n\n")

        assertTrue(
            "注入内容改变了 rounds.answer，必须与已持久化快照不同",
            flusher.isDirty(rounds.answer, rounds.thinking, rounds.thinkingMillis)
        )
    }

    @Test
    fun `工具调用成功后最终 SSE 为空_数据库重开后仍能看到 SVG`() = runBlocking {
        val store = MessageRowStore()
        val dao = store.dao()
        val repository = newRepository(dao)
        val flusher = ChatMessageFlusher(
            persist = { content -> repository.updateAssistantContent(MESSAGE_ID, content) }
        )
        val rounds = ToolRoundState()
        rounds.onThinking("先画个图")
        rounds.markThinkingStop()
        rounds.beginNextRound()
        // 模拟 plot_function 成功：只往跨轮正文注入，不经过 onDelta。
        rounds.injectAnswer(
            "\n\n```svg\n<svg viewBox=\"0 0 720 440\"><path d=\"M0 0 L10 10\"/></svg>\n```\n\n"
        )

        // 模型最终正文为空：只有 finally 里的一次收尾 flush。
        assertTrue(flusher.flush(rounds.answer, rounds.thinking, rounds.thinkingMillis))
        repository.finishAssistantMessage(MESSAGE_ID, MessageStatus.DONE, null)

        // 模拟重新打开数据库再读：房间行由同一 DAO 的持久化状态提供，
        // 读取不依赖生成服务的内存状态。
        val message = dao.findMessage(MESSAGE_ID)
            ?: error("重开后消息不存在")
        assertEquals(MessageStatus.DONE, message.status)
        assertTrue(
            "DONE 消息正文必须保留注入的 SVG，实际=${message.content.take(40)}",
            message.content.contains("<svg")
        )
        assertTrue(message.content.contains("```svg"))
    }

    private fun newRepository(dao: ChatDao) = ChatRepository(
        chatDao = dao,
        questionDao = mockk<QuestionDao>(relaxed = true),
        subjectDao = mockk<SubjectDao>(relaxed = true),
        memoryText = { "" },
        appFiles = mockk(relaxed = true),
        imageDataUrls = ImageDataUrlProvider { null }
    )

    /** 把 Room 行替换成内存里的可重读状态；接口只模拟本测试用到的三个方法。 */
    private class MessageRowStore {
        private var content = ""
        private var status = MessageStatus.STREAMING

        fun dao(): ChatDao {
            val dao = mockk<ChatDao>(relaxed = true)
            coEvery { dao.appendContent(any(), any(), any(), any()) } answers {
                if (arg<Long>(0) == MESSAGE_ID) {
                    content = arg(1)
                    status = arg(2)
                }
            }
            coEvery { dao.markStatus(any(), any(), any(), any()) } answers {
                if (arg<Long>(0) == MESSAGE_ID) {
                    status = arg(1)
                }
            }
            coEvery { dao.findMessage(any()) } answers {
                val id = arg<Long>(0)
                if (id != MESSAGE_ID) null else ChatMessage(
                    id = id,
                    sessionId = 1L,
                    role = ChatRole.ASSISTANT,
                    content = content,
                    status = status,
                    createdAt = 0L,
                    updatedAt = 0L
                )
            }
            coEvery { dao.refreshSessionStats(any(), any()) } returns Unit
            return dao
        }
    }
}
