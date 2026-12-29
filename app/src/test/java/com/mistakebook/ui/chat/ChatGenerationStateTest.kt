package com.mistakebook.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGenerationStateTest {

    @Test
    fun `idle 接受正在生成的快照并忽略旧终态`() {
        val idle = ChatGenerationState()
        assertFalse(idle.active)
        assertTrue(
            chatSnapshotApplies(
                ChatGenerationBus.Snapshot(assistantId = 3L),
                currentMessageId = null,
                generation = idle
            )
        )
        assertFalse(
            chatSnapshotApplies(
                ChatGenerationBus.Snapshot(assistantId = 3L, finished = true),
                currentMessageId = null,
                generation = idle
            )
        )
    }

    @Test
    fun `starting 接受首条消息快照包括直接失败或取消`() {
        val starting = ChatGenerationState().starting(now = 100L)
        listOf(false, true).forEach { finished ->
            listOf(false, true).forEach { failed ->
                listOf(false, true).forEach { canceled ->
                    assertTrue(
                        chatSnapshotApplies(
                            ChatGenerationBus.Snapshot(
                                assistantId = 5L,
                                finished = finished,
                                failed = failed,
                                canceled = canceled
                            ),
                            currentMessageId = null,
                            generation = starting
                        )
                    )
                }
            }
        }
    }

    @Test
    fun `streaming 完成后回到 idle 并清除消息归属`() {
        val streaming = ChatGenerationState().starting(now = 100L).streaming(messageId = 7L)
        assertTrue(streaming.active)
        assertEquals(7L, streaming.trackedMessageId)
        val settled = streaming.settled()
        assertFalse(settled.active)
        assertEquals(null, settled.trackedMessageId)
    }

    @Test
    fun `streaming 只接受当前消息的快照`() {
        val streaming = ChatGenerationState().starting(now = 100L).streaming(messageId = 7L)
        assertTrue(
            chatSnapshotApplies(
                ChatGenerationBus.Snapshot(assistantId = 7L, finished = true),
                currentMessageId = null,
                generation = streaming
            )
        )
        assertFalse(
            chatSnapshotApplies(
                ChatGenerationBus.Snapshot(assistantId = 8L),
                currentMessageId = null,
                generation = streaming
            )
        )
        assertFalse(
            chatSnapshotApplies(
                ChatGenerationBus.Snapshot(assistantId = 7L),
                currentMessageId = 8L,
                generation = streaming
            )
        )
    }

    @Test
    fun `启动宽限期内不误判僵尸 超过宽限期且服务已停则恢复发送`() {
        val starting = ChatGenerationState().starting(now = 100L)
        assertEquals(
            starting,
            starting.recoverIfAbandoned(
                serviceRunning = false,
                now = 100L + ChatGenerationState.STARTUP_GRACE_MS
            )
        )
        assertFalse(
            starting.recoverIfAbandoned(
                serviceRunning = false,
                now = 100L + ChatGenerationState.STARTUP_GRACE_MS + 1L
            ).active
        )
        assertTrue(
            starting.recoverIfAbandoned(
                serviceRunning = true,
                now = 100L + ChatGenerationState.STARTUP_GRACE_MS * 10L
            ).active
        )
    }

    @Test
    fun `完成失败和取消快照都恢复 idle`() {
        listOf(false, true).forEach { failed ->
            listOf(false, true).forEach { canceled ->
                val state = generationAfterSnapshot(
                    ChatGenerationBus.Snapshot(
                        assistantId = 7L,
                        finished = true,
                        failed = failed,
                        canceled = canceled
                    )
                )
                assertEquals(ChatGenerationPhase.IDLE, state.phase)
                assertEquals(null, state.trackedMessageId)
            }
        }
    }

    @Test
    fun `未完成快照进入流式并保留消息归属`() {
        val state = generationAfterSnapshot(ChatGenerationBus.Snapshot(assistantId = 9L))
        assertEquals(ChatGenerationPhase.STREAMING, state.phase)
        assertEquals(9L, state.trackedMessageId)
        assertTrue(state.active)
    }

    @Test
    fun `流式生成超过宽限期且无服务时恢复发送`() {
        val streaming = ChatGenerationState().starting(now = 100L).streaming(messageId = 7L)
        val recovered = streaming.recoverIfAbandoned(
            serviceRunning = false,
            now = 100L + ChatGenerationState.STARTUP_GRACE_MS + 1L
        )
        assertEquals(ChatGenerationPhase.IDLE, recovered.phase)
        assertEquals(null, recovered.trackedMessageId)
    }

    @Test
    fun `其他会话的服务不能阻止当前会话恢复`() {
        val streaming = ChatGenerationState().starting(now = 100L).streaming(messageId = 7L)
        val running = generationServiceRunning(
            serviceRunning = true,
            runningSessionId = 2L,
            currentSessionId = 1L
        )
        assertFalse(running)
        assertFalse(
            streaming.recoverIfAbandoned(
                serviceRunning = running,
                now = 100L + ChatGenerationState.STARTUP_GRACE_MS + 1L
            ).active
        )
    }

    @Test
    fun `同会话或未知会话的服务保持生成状态`() {
        val streaming = ChatGenerationState().starting(now = 100L).streaming(messageId = 7L)
        val now = 100L + ChatGenerationState.STARTUP_GRACE_MS + 1L
        listOf(0L, 1L).forEach { runningSessionId ->
            assertTrue(
                streaming.recoverIfAbandoned(
                    serviceRunning = generationServiceRunning(
                        serviceRunning = true,
                        runningSessionId = runningSessionId,
                        currentSessionId = 1L
                    ),
                    now = now
                ).active
            )
        }
    }

    @Test
    fun `界面残留流式标记但本地归属已丢失也能恢复`() {
        val recovered = recoverChatGeneration(
            generation = ChatGenerationState(),
            isStreaming = true,
            serviceRunning = false,
            now = 10_000L
        )
        assertEquals(ChatGenerationPhase.IDLE, recovered?.phase)
    }

    @Test
    fun `真正空闲或仍有服务时不触发恢复`() {
        assertEquals(
            null,
            recoverChatGeneration(
                generation = ChatGenerationState(),
                isStreaming = false,
                serviceRunning = false,
                now = 10_000L
            )
        )
        assertEquals(
            null,
            recoverChatGeneration(
                generation = ChatGenerationState().starting(now = 100L),
                isStreaming = true,
                serviceRunning = true,
                now = 100L + ChatGenerationState.STARTUP_GRACE_MS + 1L
            )
        )
    }

    @Test
    fun `显式停止后忽略迟到的流式快照`() {
        val snapshot = ChatGenerationBus.Snapshot(assistantId = 7L, sessionId = 1L)
        assertFalse(
            chatSnapshotApplies(
                snapshot = snapshot,
                currentMessageId = 7L,
                generation = ChatGenerationState(),
                accepting = false
            )
        )
    }
}
