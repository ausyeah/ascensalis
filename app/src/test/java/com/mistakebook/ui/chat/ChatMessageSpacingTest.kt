package com.mistakebook.ui.chat

import com.mistakebook.domain.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 对话消息间距节奏（v0.0.163 用户反馈）：
 * 「用户消息 → 其回复」空隙太大，「上一轮回复 → 下一轮用户消息」又太近。
 *
 * 规则：同轮（用户 → 助手）收紧，轮次之间（助手 → 用户等）拉大。
 */
class ChatMessageSpacingTest {

    @Test
    fun `同轮消息间距收紧且明显小于轮次间距`() {
        val sameTurn = chatMessageGapDp(ChatRole.USER, ChatRole.ASSISTANT)
        val nextTurn = chatMessageGapDp(ChatRole.ASSISTANT, ChatRole.USER)
        assertEquals("用户消息到回复取收紧值", CHAT_MESSAGE_SAME_TURN_GAP_DP, sameTurn)
        assertEquals("上一轮回复到下一轮用户消息取轮次值", CHAT_MESSAGE_TURN_GAP_DP, nextTurn)
        assertTrue("轮次间距必须明显大于同轮间距", nextTurn - sameTurn >= 12)
        assertTrue("同轮间距必须比旧版统一 10dp 更紧", sameTurn < 10)
        assertTrue("轮次间距必须比旧版统一 10dp 更大", nextTurn > 10)
    }

    @Test
    fun `连续同角色与系统消息之间都按轮次间距分隔`() {
        assertEquals(CHAT_MESSAGE_TURN_GAP_DP, chatMessageGapDp(ChatRole.USER, ChatRole.USER))
        assertEquals(CHAT_MESSAGE_TURN_GAP_DP, chatMessageGapDp(ChatRole.ASSISTANT, ChatRole.ASSISTANT))
        assertEquals(CHAT_MESSAGE_TURN_GAP_DP, chatMessageGapDp(ChatRole.SYSTEM, ChatRole.USER))
        assertEquals(CHAT_MESSAGE_TURN_GAP_DP, chatMessageGapDp(ChatRole.ASSISTANT, ChatRole.ASSISTANT))
        assertFalse(
            "非「用户→助手」不得误用同轮收紧值",
            chatMessageGapDp(ChatRole.ASSISTANT, ChatRole.USER) == CHAT_MESSAGE_SAME_TURN_GAP_DP
        )
    }

    @Test
    fun `列表按相邻角色逐条注入间距而不是统一 spacedBy`() {
        val list = readSource("src/main/java/com/mistakebook/ui/chat/ChatMessageList.kt")
        assertTrue("列表必须调用 chatMessageGapDp 计算相邻消息间距", list.contains("chatMessageGapDp("))
        assertTrue(
            "间距要挂在较低那条消息的 top padding 上",
            list.contains("Modifier.padding(top = gapAbove.dp)")
        )
        assertFalse(
            "旧的统一 Arrangement.spacedBy(10.dp) 已废弃，否则节奏又被拉平",
            list.contains("Arrangement.spacedBy(10.dp)")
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
