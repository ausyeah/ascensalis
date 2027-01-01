package com.mistakebook.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 临时对话按钮可切换（v0.0.163 用户反馈：「进入临时对话就不能恢复正常功能」）。
 *
 * 根因：顶栏临时对话按钮只做「新建一条临时会话」，不判断当前是否在临时
 * 会话里；进入后点同一按钮只会再叠一条临时会话，没有退出入口。
 * 现在同一入口按状态切换——普通会话进入、临时会话退出并回到普通对话。
 */
class ChatTemporaryToggleTest {

    private val screen = readSource("src/main/java/com/mistakebook/ui/chat/ChatScreen.kt")
    private val nav = readSource("src/main/java/com/mistakebook/MistakeBookNavHost.kt")
    private val strings = readSource("src/main/res/values/strings.xml")

    /** 顶栏那段（navigationIcon 到 snackbarHost），只在这里看按钮接线。 */
    private val topBar: String = screen
        .substringAfter("navigationIcon = {")
        .substringBefore("snackbarHost = {")

    @Test
    fun `普通会话点按钮进入临时对话、临时会话再点退出`() {
        assertEquals(TemporaryChatToggleAction.ENTER, temporaryChatToggleAction(isTemporary = false))
        assertEquals(TemporaryChatToggleAction.EXIT, temporaryChatToggleAction(isTemporary = true))
        assertTrue(
            "顶栏按钮必须按当前是否临时对话走切换判定",
            topBar.contains("temporaryChatToggleAction(state.temporary)")
        )
        assertTrue("进入分支必须接 onNewTemporaryConversation", topBar.contains("onNewTemporaryConversation()"))
        assertTrue("退出分支必须接 onExitTemporaryConversation", topBar.contains("onExitTemporaryConversation()"))
    }

    @Test
    fun `临时对话状态提供不同的无障碍说明且沿用虚线气泡图标`() {
        assertTrue(topBar.contains("R.string.chat_temporary_new"))
        assertTrue(topBar.contains("R.string.chat_temporary_exit"))
        assertTrue(
            "临时对话图标沿用虚线对话气泡",
            topBar.contains("R.drawable.ic_temp_chat_bubble")
        )
        assertTrue("退出文案必须在 strings.xml", strings.contains("name=\"chat_temporary_exit\""))
    }

    @Test
    fun `临时对话横幅提供明确的退出按钮`() {
        assertTrue("横幅挂载点仍在且把退出回调传进去", screen.contains("TemporaryChatBanner(onExit = onExitTemporaryConversation)"))
        val banner = screen.substringAfter("private fun TemporaryChatBanner(")
        assertTrue("横幅内必须有可点击退出按钮", banner.contains("TextButton("))
        assertTrue("退出按钮文案走资源", banner.contains("R.string.chat_temporary_exit"))
    }

    @Test
    fun `NavHost 退出临时对话后归档并回到普通对话`() {
        assertTrue("必须接住退出回调", nav.contains("onExitTemporaryConversation = {"))
        assertTrue(
            "退出路径要归档当前临时会话（空会话由仓库直接丢弃）",
            nav.contains("container.chatRepository.archiveTemporaryOnExit(leaving)")
        )
        assertTrue(
            "返回普通对话的落点逻辑必须存在",
            nav.contains("returnToNormalChatFromTemporary()")
        )
        val helper = nav.substringAfter("suspend fun returnToNormalChatFromTemporary()")
        assertTrue(
            "优先回到进入临时对话前的普通会话（返回栈保留其状态）",
            helper.contains("previousBackStackEntry") && helper.contains("navController.popBackStack()")
        )
        assertTrue(
            "栈里没有普通会话时开一条普通自由会话，而不是困在临时模式或甩回首页",
            helper.contains("openFreeSession()")
        )
        assertTrue(
            "判断上一条会话是否为普通会话",
            helper.contains("sessionById(previousSessionId)?.temporary == false")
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
