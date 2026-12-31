package com.mistakebook.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mistakebook.R
import com.mistakebook.data.chat.ChatToolPrompts

/**
 * 对话左侧的功能快捷动作（v0.0.160 收敛为三项）。
 *
 * 每一项都不是独立页面，而是「把用户送到一条新对话里，并替他把第一句
 * 指令写好」。题目批改同时覆盖普通题目与作文：作文按用户给的题目要求
 * 评分，普通题按步骤批改——不需要再单独留「作文批改」入口。
 */
internal enum class ChatTool(
    val labelRes: Int,
    val icon: ImageVector,
    /** 发给模型的隐藏指令（[ChatToolPrompts]），以 SYSTEM 消息注入会话，不进输入框。 */
    val instruction: String,
    /** 拍题 / 翻译 / 批改都从一张照片开始：进对话页后自动拉起相机，拍完自动发送。 */
    val needsCamera: Boolean,
    val needsLlm: Boolean,
    val needsOcr: Boolean
) {
    PHOTO(
        labelRes = R.string.chat_tool_photo,
        icon = Icons.Default.PhotoCamera,
        instruction = ChatToolPrompts.ASK,
        needsCamera = true,
        needsLlm = true,
        needsOcr = true
    ),
    TRANSLATE(
        labelRes = R.string.chat_tool_translate,
        icon = Icons.Default.Translate,
        instruction = ChatToolPrompts.TRANSLATE,
        needsCamera = true,
        needsLlm = true,
        needsOcr = false
    ),
    GRADE(
        labelRes = R.string.chat_tool_grade,
        icon = Icons.Default.TaskAlt,
        instruction = ChatToolPrompts.GRADE,
        // 题目批改的拍摄节奏：先拍题目（作文题也要先拍要求），再拍手写答案。
        needsCamera = true,
        needsLlm = true,
        // 发送路径会对照片跑 OCR（纯文本模型也能批），识别没配就真的用不了
        needsOcr = true
    )
}

/**
 * 这个入口现在点得动吗。纯函数，单测直接钉（见 ChatToolsTest）。
 *
 * 缺的是**模型**还是**识别**要分开说：两者的修法完全不同，
 * 一句笼统的「服务未配置」只会让用户去设置页翻半天。
 */
internal fun ChatTool.blockReason(
    llmConfigured: Boolean,
    ocrConfigured: Boolean
): ChatToolBlock = when {
    needsLlm && !llmConfigured -> ChatToolBlock.NEEDS_LLM
    needsOcr && !ocrConfigured -> ChatToolBlock.NEEDS_OCR
    else -> ChatToolBlock.READY
}

internal enum class ChatToolBlock { READY, NEEDS_LLM, NEEDS_OCR }

/**
 * 一行行的功能入口（v0.0.96 改为抽屉布局）：图标 + 文字，右侧标可用状态。
 *
 * 不可用的入口**仍可点击**：点进去会给具体缺什么，而不是把按钮锁死让用户猜。
 */
@Composable
internal fun ChatToolRows(
    llmConfigured: Boolean,
    ocrConfigured: Boolean,
    onPick: (ChatTool) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ChatTool.entries.forEach { tool ->
            val block = tool.blockReason(llmConfigured, ocrConfigured)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = { onPick(tool) })
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = tool.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = stringResource(tool.labelRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
                if (block != ChatToolBlock.READY) {
                    Text(
                        text = stringResource(
                            when (block) {
                                ChatToolBlock.NEEDS_LLM -> R.string.chat_tool_needs_llm
                                else -> R.string.chat_tool_needs_ocr
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
