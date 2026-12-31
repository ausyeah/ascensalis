package com.mistakebook.ui.chat

/**
 * 一条流式助手消息的「正文 / 思考」合并与落库节流。
 *
 * ## 为什么需要独立的 dirty 状态
 *
 * 工具调用（尤其是 `plot_function`）会把计算结果**直接注入跨轮正文**
 * （[com.mistakebook.net.llm.ToolRoundState.injectAnswer]），而不经过流式
 * delta。若只看「本轮还有没有待写缓冲」判断要不要落库，就会出现：
 * 模型调用工具成功、最后一条 SSE 的 content 为空——缓冲一直是空的，
 * 收尾 flush 提前返回，数据库里那条消息以 DONE 状态停在空正文上。
 *
 * 所以这里维护「已持久化的正文 / 思考」快照：只要当前累积内容与快照
 * 有任何差异（包括工具注入），flush 就必须写库。纯 Kotlin、无 Android
 * 依赖，JVM 单测可直接覆盖。
 */
internal fun joinThinkingAndAnswer(
    answer: String,
    thought: String,
    thinkingMillis: Long = 0L
): String = when {
    thought.isBlank() -> answer
    answer.isBlank() -> ChatThinking.tags(thought, thinkingMillis)
    else -> ChatThinking.tags(thought, thinkingMillis) + "\n\n" + answer
}

class ChatMessageFlusher(
    private val persist: suspend (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis
) {
    private var persistedAnswer = ""
    private var persistedThinking = ""
    private var persistedThinkingMillis = 0L

    /** 上一次真正写库的时间（0 表示还没写过），供调用方做写入节流。 */
    var lastWriteAt: Long = 0L
        private set

    fun isDirty(answer: String, thinking: String, thinkingMillis: Long): Boolean =
        answer != persistedAnswer ||
            thinking != persistedThinking ||
            thinkingMillis != persistedThinkingMillis

    /**
     * 把当前内容写入数据库；与上次完全一致时不重复写。
     *
     * @return 真的写了一次返回 true。
     */
    suspend fun flush(answer: String, thinking: String, thinkingMillis: Long): Boolean {
        if (!isDirty(answer, thinking, thinkingMillis)) return false
        persist(joinThinkingAndAnswer(answer, thinking, thinkingMillis))
        persistedAnswer = answer
        persistedThinking = thinking
        persistedThinkingMillis = thinkingMillis
        lastWriteAt = now()
        return true
    }
}
