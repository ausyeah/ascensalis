package com.mistakebook.ui.chat

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「发送后必须回到最新」的滚动契约（v0.0.160）。
 *
 * 为什么需要单独一根钉子：`latestMessageKey` 在用户按下发送那一刻**不会变**
 * （最新一条还是上一轮的回答），只看它无法区分「用户发送」与普通重组。
 * `sendEpoch` 因此成为唯一的发送信号；这条链路任何一环丢了，用户上翻历史后
 * 发送就会停在半空，流式回复在屏幕外生长。
 *
 * 本仓库的 ChatViewModel 依赖 Android 服务与 Room，JVM 上无法实例化完整
 * 对象，因此这里用源码契约钉住四段链路；真机行为另由 MuMu 冒烟验证。
 */
class ChatSendScrollContractTest {

    private val viewModel = readSource("src/main/java/com/mistakebook/ui/chat/ChatViewModel.kt")
    private val screen = readSource("src/main/java/com/mistakebook/ui/chat/ChatScreen.kt")
    private val coordinator = readSource("src/main/java/com/mistakebook/ui/chat/AutoScrollCoordinator.kt")

    @Test
    fun `发送状态带单调递增的 sendEpoch`() {
        assertTrue(
            "ChatUiState 必须有 sendEpoch 字段",
            viewModel.contains("val sendEpoch: Long = 0")
        )
        assertTrue(
            "send() 在通过校验后必须立即 +1（点击当帧，不等模型配置）",
            viewModel.contains("_state.value.copy(sendEpoch = _state.value.sendEpoch + 1)")
        )
    }

    @Test
    fun `对话页把 sendEpoch 接进自动滚动`() {
        assertTrue(
            "ChatScreen 必须把 state.sendEpoch 传给 rememberAutoScrollEffect",
            screen.contains("rememberAutoScrollEffect(listState, latestMessageKey, state.sendEpoch)")
        )
        assertTrue(
            "自动滚动函数必须接收 sendEpoch",
            coordinator.contains("sendEpoch: Long = 0L")
        )
    }

    @Test
    fun `发送信号无条件回底并恢复跟随`() {
        val block = coordinator.substringAfter("LaunchedEffect(sendEpoch)").substringBefore("LaunchedEffect(state)")
        assertTrue("发送时必须打开跟随锁（resume + 锁定到用户手势）", block.contains("coordinator.lockFollow()"))
        assertTrue("发送时必须直接滚到 index 0", block.contains("state.scrollToItem(0)"))
        // 不能重复旧行为：只在本来就贴底时才滚。发送是显式意图，必须无条件。
        assertTrue(
            "发送回底不许被 wasFollowing 挡住",
            !block.contains("wasFollowing")
        )
    }

    @Test
    fun `键盘或视口变化时只要还在跟随就重新贴底`() {
        val block = coordinator.substringAfter("LaunchedEffect(state)").substringBefore("// ④")
        assertTrue(
            "必须监听 viewportSize 变化（键盘弹出/收起、旋转、分屏）",
            block.contains("snapshotFlow { state.layoutInfo.viewportSize }")
        )
        assertTrue(
            "视口变化后仍在跟随才重新贴底",
            block.contains("if (coordinator.following)") && block.contains("state.scrollToItem(0)")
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
