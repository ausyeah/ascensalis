package com.mistakebook.data.chat

/**
 * system 上下文拼装（纯函数，可 JVM 单测）。
 *
 * 顺序固定：长期记忆 → 题目上下文 → 功能入口指令 → 本轮临时资料。
 * 越具体的内容越靠后，模型读起来层次才是对的。
 *
 * 这里**只负责拼接**，不决定某个入口该注入哪段指令：功能指令由会话里
 * 那条 injected SYSTEM 消息提供（如 [ChatToolPrompts.GRADE]），全仓同一
 * 时间只允许存在一套最终规则——批改不允许再叠加第二份旧提示词。
 */
object ChatSystemContext {

    fun build(
        memoryBlock: String = "",
        questionContext: String? = null,
        toolInstruction: String = "",
        extraContext: String = ""
    ): String = buildString {
        if (memoryBlock.isNotBlank()) append(memoryBlock)
        if (!questionContext.isNullOrBlank()) {
            if (isNotEmpty()) append("\n\n")
            append(questionContext)
        }
        if (toolInstruction.isNotBlank()) {
            if (isNotEmpty()) append("\n\n")
            append(toolInstruction)
        }
        if (extraContext.isNotBlank()) {
            if (isNotEmpty()) append("\n\n")
            append(extraContext)
        }
    }
}
