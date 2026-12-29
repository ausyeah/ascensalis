package com.mistakebook.ui.chat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mistakebook.MainActivity
import com.mistakebook.MistakeBookApp
import com.mistakebook.R
import com.mistakebook.data.chat.ChatLoopDetector
import com.mistakebook.data.chat.OutgoingMessage
import com.mistakebook.domain.ChatRole
import com.mistakebook.domain.MessageStatus
import com.mistakebook.net.ApiErrorKind
import com.mistakebook.net.displayMessage
import com.mistakebook.net.llm.ChatCompletionStream
import com.mistakebook.net.llm.ChatContentPart
import com.mistakebook.net.llm.ChatRequest
import com.mistakebook.net.llm.ChatStreamEvent
import com.mistakebook.net.llm.ImageUrl
import com.mistakebook.net.llm.SearchTools
import com.mistakebook.net.llm.MediaTools
import java.io.File
import com.mistakebook.net.llm.ToolLoopPolicy
import com.mistakebook.net.llm.ToolRoundState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/**
 * 后台生成（前台服务）。
 *
 * ## 为什么必须有它
 *
 * 用户反馈：「处于后台就停止模型输出的问题仍然没有解决……不要求你能够
 * 继续，只要求你能让它在后台把它跑完」。
 *
 * 根因不在网络，而在**进程优先级**：
 * - 流式请求原本跑在 `viewModelScope` 里。切后台时 Activity 只是 `stop`，
 *   ViewModel 与协程都还活着——但**进程随时会被系统回收**（后台无服务、
 *   内存吃紧时先杀它）。进程一死，正在收的流直接断，模型那半截回答就废了。
 * - 退出 App（划掉任务）时 ViewModel 被销毁，协程被取消，生成彻底停掉。
 *
 * 前台服务解决这两点：进程因此拿到**前台优先级**，系统不会随手回收；
 * 而服务不随界面销毁——**用户划掉任务，生成照跑，跑完落库**，
 * 回来打开会话就能看到完整答案。
 *
 * ## 职责划分
 *
 * - 生成（请求、收流、落库）在本服务里；
 * - 实时预览通过 [ChatGenerationBus] 交给界面；
 * - 最终内容以数据库为准，界面本来就在观察 Room 的消息流，
 *   所以「生成完成 → 界面出现完整消息」是自动的，不需要额外通知。
 *
 * ## 通知为什么常驻
 *
 * 它不是「一条通知」，而是「用户主动发起的一次持续任务」——
 * 和番茄钟同理（见 `PomodoroService`）：静默、常驻、带一个「停止」动作，
 * 让用户随时能掐掉这次生成。
 */
/**
 * 循环输出被 [com.mistakebook.data.chat.ChatLoopDetector] 确认时抛出，
 * 用来跳出 tool loop（v0.0.135）。
 *
 * 单独一个类型而不是复用取消/失败：三种情况收尾语义完全不同——取消保留内容
 * 且 rethrow、失败落 FAILED、循环中断落 DONE + 补说明。用类型区分最不容易写错。
 */
private class LoopDetectedException : Exception("loop detected")

class ChatGenerationService : Service() {

    /** 服务自己的作用域：与界面生命周期无关，界面死了它照样跑。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 当前这次生成的任务；「停止」动作取消它。 */
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // 用**进程级**的 job，而不是本实例的 job：
                // 停止动作到达时，服务实例可能已被系统重建，
                // 本实例的 job 是新的空壳，取消它等于什么都没停。
                stopGeneration.incrementAndGet()
                currentJob?.cancel()
                currentJob = null
                runningSessionId = 0L
                return START_NOT_STICKY
            }
        }

        val sessionId = intent?.getLongExtra(EXTRA_SESSION_ID, 0L) ?: 0L
        val questionId = intent?.getLongExtra(EXTRA_QUESTION_ID, -1L) ?: -1L
        // 本次请求用的模型；空表示用配置里的默认模型
        val modelOverride = intent?.getStringExtra(EXTRA_MODEL)?.takeIf { it.isNotBlank() }
        // @资料库 选中的文件路径（v0.0.57）：由服务自己读原文，避免
        // 在 Intent 里塞几十 KB 正文（可能撞 binder 大小上限）。
        val libraryPaths = intent?.getStringArrayListExtra(EXTRA_LIBRARY_PATHS).orEmpty()
        if (sessionId == 0L) {
            stopSelf()
            return START_NOT_STICKY
        }

        // 必须先 startForeground 再做耗时工作：
        // Android 要求 startForegroundService 后 5 秒内调用 startForeground，
        // 否则系统抛 ANR/异常。
        startForeground(NOTIFICATION_ID, buildNotification())

        // 记下启动代际：如果 stop 在 launch 与赋值之间到达（竞态窗口），
        // 代际已变——刚启的 job 必须立刻取消，否则「停止」静默失效，
        // 生成继续跑完白烧 token（v0.0.66 修复）。
        val myGeneration = stopGeneration.get()
        job = scope.launch {
            try {
                runGeneration(sessionId, questionId.takeIf { it >= 0 }, modelOverride, libraryPaths)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                ChatGenerationBus.publish(
                    ChatGenerationBus.Snapshot(
                        assistantId = 0L,
                        finished = true,
                        failed = true,
                        errorText = error.message?.takeIf { it.isNotBlank() }
                            ?: "生成过程出现异常",
                        sessionId = sessionId
                    )
                )
                clearRunningSlot(sessionId)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        if (stopGeneration.get() != myGeneration) {
            job?.cancel()
            return START_NOT_STICKY
        }
        // 记到**进程级**的静态槽位：停止动作是静态方法，拿不到服务实例。
        //
        // 之前靠「总线快照是否 finished」判断要不要发停止动作，
        // 那玩意儿有两个洞：快照为 null 时（还没发第一帧、或已被新一轮覆盖）
        // 会当成「没有生成」→ 点停止毫无反应；快照属于别的会话时
        // 又会停错对象。现在以**服务自己手里的 job** 为准。
        currentJob = job
        runningSessionId = sessionId
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * 跑完一次生成：组装上下文 → 插助手消息 → 收流 → 节流落库 → 落终态。
     *
     * 与原先写在 ViewModel 里的 `collectStream` 是同一套逻辑，只是
     * 「往哪写预览」从 ViewModel 的 state 换成了 [ChatGenerationBus]。
     *
     * **顺序要紧**：先构建上下文、后插助手消息。反了的话那条空的
     * STREAMING 助手消息会被算进历史，模型收到一条莫名其妙的空回复。
     */
    private suspend fun runGeneration(
        sessionId: Long,
        questionId: Long?,
        modelOverride: String? = null,
        /** @资料库 选中的文件路径；服务自己读原文注入本轮 system 上下文。 */
        libraryPaths: List<String> = emptyList()
    ) {
        val app = application as? MistakeBookApp ?: return
        val container = app.container
        val repository = container.chatRepository

        val baseProfile = container.settingsStore.settings.first().activeProfile
        // 模型覆盖：用户在本轮临时切了模型（一个 provider 供应多个模型）。
        // 只改 model 字段，URL / Key 池 / 看图能力都沿用当前配置。
        val profile = baseProfile?.let { p ->
            if (modelOverride.isNullOrBlank() || modelOverride == p.model) p
            else p.copy(model = modelOverride)
        }
        if (profile == null || !profile.isConfigured()) {
            // 连模型都没配，就不留一条空助手消息了——直接在库里记一条失败。
            val failedId = repository.insertStreamingAssistantMessage(sessionId, profile?.model ?: "")
            finishWith(
                assistantId = failedId,
                content = "",
                status = MessageStatus.FAILED,
                errorText = getString(R.string.chat_service_no_model),
                sessionId = sessionId
            )
            clearRunningSlot(sessionId)
            return
        }

        val context = repository.buildContext(
            sessionId = sessionId,
            questionId = questionId,
            supportsVision = profile.supportsVision,
            visionToolAvailable = container.settingsStore.snapshotNow().llmConfigured,
            ocrToolAvailable = container.settingsStore.snapshotNow().ocrConfigured,
            // @资料库 文件原文：读盘在这里（服务跑在 IO 线程），拼进 system。
            // 不落库、不进用户气泡（v0.0.57 修复「发 docx 文字倒进气泡」）。
            extraContext = com.mistakebook.data.library.LibraryStore.buildContextBlock(
                libraryPaths.map { java.io.File(it) }.filter { it.isFile }
            )
        )
        val assistantId = repository.insertStreamingAssistantMessage(sessionId, profile.model)

        // 发一条「开始」快照：界面据此把气泡切到生成中，
        // 也让「停止」按钮能判断出当前确有活跃生成。
        ChatGenerationBus.publish(
            ChatGenerationBus.Snapshot(assistantId = assistantId, content = "", sessionId = sessionId)
        )

        // ---- 联网搜索（v0.0.43）：改为 function calling，模型自主决策 ----
        //
        // 旧机制（v0.0.41）是「请求前盲目搜一次再注入」：该搜不该搜的都搜，
        // query 还是客户端拿最后一条提问硬当的。现在把搜索包成 web_search
        // 工具交给模型自己决定（DeepSeek tool_calls / Tavily 同款用法），
        // 执行与结果回传见下面的 tool loop。
        val settings = container.settingsStore.settings.first()
        val searchEnabled = settings.chatSearchEnabled
        val effort = settings.reasoningEffort
        // 循环输出保护（v0.0.135）：模型卡在重复片段上打转时自动中断。
        val loopGuardEnabled = settings.loopGuardEnabled

        // 媒体工具按配置给。
        //
        // v0.0.56 改了策略：**不再**用 `!profile.supportsVision` 把识图/OCR
        // 工具挡掉。用户反馈「大模型在对话里居然说自己没有看图的工具」——
        // 根因就是 `supportsVision` 默认 true，用户配了纯文本模型却忘了关，
        // 于是图片 DataURL 发不进去（转换失败或服务端不收），而工具与附件清单
        // 又都被这个标志跳过了，模型只能回一句「我没有看图的工具」。
        //
        // 现在两条降级路径**只要有配置就一直挂上**（用户要求的「两种」：
        // 可读图的当前大模型 / 配好的 MinerU OCR）。担心多烧额度的顾虑交给工具
        // 描述去约束：明确写「只有当图片读不到时才调用，能直接看到就不要调」。
        // 模型对这类指令的遵循度远高于「宁可不用工具」的隐式期望。
        val mediaTools = MediaTools.all(
            visionConfigured = settings.llmConfigured,
            imageConfigured = settings.imageConfigured,
            mineruConfigured = settings.mineruConfigured
        )

        // 本次会话最近一张用户发的图（识图 / OCR 工具的输入）。
        val sessionImageFile = latestImageFile(container, sessionId)

        // 生图工具产出的图片路径：循环结束后以 Markdown 接到回答末尾。
        val generatedImages = mutableListOf<String>()

        // 本轮是否已经写过记忆（v0.0.128，issue #42）：模型自己用工具写过，
        // 关闭后的自动提取就不再重复记一遍。
        var memoryWrittenThisTurn = false

        // tool loop 的消息链走 **DTO 层**：中途要追加 assistant(tool_calls)
        // 与 role=tool 两种本地域模型（OutgoingMessage）表达不了的消息。
        val llmMessages = context.messages.map { it.toLlm() }.toMutableList()

        // 用户这条原始问题：搜索时作为 ori_question 传给 DeepSeek Search API，
        // 官方用它改进 query 理解（模型生成的 query 有时过度精简）。
        val lastUserQuestion = context.messages.lastOrNull { it.role == ChatRole.USER }
            ?.text?.takeIf { it.isNotBlank() }

        val buffer = StringBuilder()
        val thinking = StringBuilder()
        // 工具循环的跨轮累积：见 [ToolRoundState]。
        // 一次提问可能「思考→搜索→再思考→作答」多轮请求，但用户眼里
        // 始终是**一条连续消息**——各轮内容拼接，轮界绝不清零。
        val rounds = ToolRoundState()
        var lastWriteAt = 0L
        var lastPreviewAt = 0L
        var status = MessageStatus.DONE
        var errorText: String? = null
        var promptTokens = 0
        var completionTokens = 0
        var wasTruncated = false
        // 回答与思考各一个检测器：打转可能发生在正文，也可能发生在思考里。
        val answerLoopDetector = ChatLoopDetector()
        val thinkingLoopDetector = ChatLoopDetector()

        fun joinThinkingAndAnswer(
            answer: String,
            thought: String,
            thinkingMillis: Long = 0L
        ): String = when {
            thought.isBlank() -> answer
            answer.isBlank() -> ChatThinking.tags(thought, thinkingMillis)
            else -> ChatThinking.tags(thought, thinkingMillis) + "\n\n" + answer
        }

        suspend fun flush() {
            if (buffer.isEmpty() && thinking.isEmpty()) return
            buffer.setLength(0)
            thinking.setLength(0)
            lastWriteAt = System.currentTimeMillis()
            repository.updateAssistantContent(
                assistantId,
                joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis)
            )
        }

        /**
         * 工具执行期间的进度提示。
         *
         * **必须带着已生成的内容**（同搜索的教训）：界面是整体替换语义，
         * 发空 content 会把正在流的回答清空，看着像「断了」。
         */
        fun publishStage(content: String, stage: String) {
            ChatGenerationBus.publish(
                ChatGenerationBus.Snapshot(
                    assistantId = assistantId,
                    content = content,
                    sessionId = sessionId,
                    stage = stage
                )
            )
        }

        suspend fun publishPreview() {
            // 预览节流：每个 delta 都发一次 StateFlow 会让界面每个 token 重组一次。
            // 间隔随内容长度自适应（见 streamPublishIntervalMs）——固定 220ms
            // 在短回答上慢得能数出「一跳一跳」，在长回答上又快得没必要。
            val now = System.currentTimeMillis()
            if (now - lastPreviewAt <
                streamPublishIntervalMs(rounds.answer.length + rounds.thinking.length)
            ) {
                return
            }
            lastPreviewAt = now
            ChatGenerationBus.publish(
                ChatGenerationBus.Snapshot(
                    assistantId = assistantId,
                    content = joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis),
                    sessionId = sessionId
                )
            )
        }

        try {
            // ---- tool loop：模型要工具 → 客户端执行 → 回传 → 续请求 ----
            //
            // 上限 [SearchTools.MAX_TOOL_ROUNDS]：模型偶尔会「再搜一次确认」，
            // 不设上限的话一次提问能烧掉十几次搜索配额。
            var toolRound = 0
            while (true) {
                val request = ChatRequest(
                    model = profile.model,
                    messages = llmMessages.toList(),
                    temperature = ChatCompletionStream.TEMPERATURE,
                    max_tokens = ChatCompletionStream.MAX_TOKENS,
                    responseFormat = null,
                    stream = true,
                    tools = buildList {
                        if (searchEnabled) addAll(SearchTools.all())
                        addAll(mediaTools)
                        // 资料库只读工具（v0.0.57）：模型可自行列出 / 读取资料。
                        // 与 web_search 同一条 tool loop，无副作用，始终提供。
                        addAll(com.mistakebook.data.library.LibraryTools.all())
                        // 数学计算器（v0.0.114）：算术外包给确定性求值器。
                        // 大模型心算多步算术错一位就是整题全错；无副作用，始终提供。
                        add(com.mistakebook.data.chat.MathTools.calculatorTool())
                        // 理科工具链（v0.0.151）：精确分数、方程求解、多项式求导、
                        // 统计量、数列、单位换算——ToRA/PoT 路线的结论是把计算
                        // 外包给确定性工具，越弱的模型收益越大。无副作用，始终提供。
                        addAll(com.mistakebook.data.chat.ScienceTools.all())
                        // 长期记忆写入（v0.0.128，issue #42）：模型可把用户的身份/
                        // 目标/偏好记进记忆库；此前只有用户在设置里手写一条路。
                        addAll(com.mistakebook.data.chat.MemoryTools.all())
                        // 反问用户（v0.0.128，issue #46）：需要澄清时抛选项卡片，
                        // 用户在界面上点选，结果回到工具结果里；超时自动跳过。
                        add(com.mistakebook.data.chat.AskUserTools.tool())
                        // 函数图像（v0.0.143，issue #54）：模型给表达式，采样与
                        // 刻度由本站精确计算，避免「手写 SVG 曲线靠猜」与
                        // 「生图模型画出对不上刻度的插画」。纯计算、无副作用，
                        // 也不需要任何 Key，始终提供。
                        addAll(com.mistakebook.data.chat.PlotTools.all())
                        // 对话存成错题（v0.0.143，issue #55）：模型可把讲清楚的
                        // 一道题直接写进错题本，取代「靠用户手动存备注」。
                        addAll(com.mistakebook.data.chat.SaveQuestionTools.all())
                    }.takeIf { it.isNotEmpty() }
                )
                // 本轮模型请求的工具调用（finish_reason=tool_calls 时非空）。
                // 用**替换**语义：正常路径一次流只发一个 ToolCalls 事件
                // （drainSse 已把整轮的分片累积成一个列表）；唯一的多次
                // 场景是流中途失败后退回非流式重发——那时旧列表属于已废弃的
                // 尝试，必须被重试结果覆盖，否则同一轮会执行两批调用。
                var pendingCalls: List<com.mistakebook.net.llm.AccumulatedToolCall> =
                    emptyList()

                container.chatCompletionStream.complete(profile, request, effort)
                    .collect { event ->
                        when (event) {
                            is ChatStreamEvent.Thinking -> {
                                if (event.text.isNotEmpty()) {
                                    // 思考计时（v0.0.153，学 chat-demo 的「已思考（用时 N 秒）」）
                                    rounds.markThinkingStart()
                                    thinking.append(event.text)
                                    rounds.onThinking(event.text)
                                    publishPreview()
                                    if (System.currentTimeMillis() - lastWriteAt >= WRITE_THROTTLE_MS) flush()
                                    // 思考里打转同样掐掉（v0.0.135）
                                    if (loopGuardEnabled && thinkingLoopDetector.observe(rounds.thinking)) {
                                        throw LoopDetectedException()
                                    }
                                }
                            }

                            is ChatStreamEvent.Delta -> {
                                if (event.text.isNotEmpty()) rounds.markThinkingStop()
                                buffer.append(event.text)
                                rounds.onDelta(event.text)
                                publishPreview()
                                if (System.currentTimeMillis() - lastWriteAt >= WRITE_THROTTLE_MS) flush()
                                // 循环输出中断（v0.0.135）：尾部连续四轮等长
                                // 重复即确认打转，抛出专用异常跳出 tool loop。
                                if (loopGuardEnabled && answerLoopDetector.observe(rounds.answer)) {
                                    throw LoopDetectedException()
                                }
                            }

                            is ChatStreamEvent.ToolCalls -> {
                                rounds.markThinkingStop()
                                pendingCalls = event.calls
                            }

                            is ChatStreamEvent.Done -> {
                                // 工具循环里每轮是一次独立 API 调用，用量要**累加**；
                                // 早先直接覆盖，多轮搜索时只记到最后一轮。
                                promptTokens += event.promptTokens
                                completionTokens += event.completionTokens
                                container.usageStatsStore.recordLlm(
                                    promptTokens = event.promptTokens,
                                    completionTokens = event.completionTokens,
                                    cachedTokens = event.cachedTokens
                                )
                                wasTruncated = wasTruncated ||
                                    event.finishReason == FINISH_REASON_LENGTH
                                // 安全策略终止（学 chat-demo 的 refusal 处理）：
                                // 已流出的内容保留，正文尾部追加一句说明——
                                // 直接 injectAnswer（不走 onDelta，不回传 API）。
                                if (event.finishReason == FINISH_REASON_CONTENT_FILTER) {
                                    rounds.injectAnswer(
                                        "\n\n" + getString(R.string.chat_content_filter_suffix)
                                    )
                                    publishPreview()
                                }
                            }

                            is ChatStreamEvent.Failed -> {
                                status = if (event.error.kind == ApiErrorKind.CANCELLED) {
                                    MessageStatus.CANCELED
                                } else {
                                    MessageStatus.FAILED
                                }
                                // displayMessage：服端 msg → 异常 detail → 枚举名。
                                // 只读 serverMessage 会把「连不上/超时/返回非 JSON」
                                // 全吞成空白，用户只看到一句「失败」。
                                errorText = event.error.displayMessage.takeIf { it.isNotBlank() }
                            }
                        }
                    }

                // 失败 / 取消 / 模型没要工具 / 轮数用尽：结束循环，走收尾
                if (status != MessageStatus.DONE) break
                if (pendingCalls.isEmpty()) break
                if (toolRound >= SearchTools.MAX_TOOL_ROUNDS) break

                // ---- 回传 assistant 消息（模型侧的原样回声）----
                //
                // DeepSeek 思考模式带 tools 时，**后续每个请求都必须完整回传
                // reasoning_content**，否则 API 400（官方文档硬性要求）。
                // 且官方样例里每条 assistant 消息只带**自己那一轮**的
                // reasoning_content——所以 echo 用本轮缓冲（[ToolRoundState.roundThinking]），
                // 跨轮累积只归 UI/DB。渠道判定见 [ToolLoopPolicy.needsReasoningEcho]：
                // 官方端点（baseUrl）与中转站 serving deepseek 模型（model 名）都覆盖。
                llmMessages += com.mistakebook.net.llm.ChatMessage(
                    role = "assistant",
                    content = JsonPrimitive(rounds.roundAnswer),
                    toolCalls = pendingCalls.map { call ->
                        com.mistakebook.net.llm.ToolCall(
                            id = call.id,
                            function = com.mistakebook.net.llm.ToolCallFunction(
                                name = call.name,
                                arguments = call.arguments
                            )
                        )
                    },
                    reasoningContent = rounds.roundThinking
                        .takeIf {
                            it.isNotBlank() && ToolLoopPolicy.needsReasoningEcho(
                                profile.baseUrl,
                                profile.model
                            )
                        }
                )
                // 本轮已回声完毕：重置**本轮**缓冲（跨轮累积保留，见 [ToolRoundState]）。
                // 早先在这里把 fullAnswer/fullThinking 一起清零，导致第一轮的
                // 开场白与思考被后续 flush 整体替换掉——永久丢失。
                rounds.beginNextRound()

                // ---- 客户端执行工具，结果以 role=tool 消息回传 ----
                pendingCalls.forEach { call ->
                    // 气泡先显示 stage：搜索这几秒不是「没反应」。
                    //
                    // **stage 快照必须带着已生成的内容**。早先这里发 content=""，
                    // 而界面是整体替换语义（ChatViewModel: streamingContent = snap.content）
                    // ——正在流的回答瞬间清空、只剩一行「正在联网搜索…」，
                    // 用户看到的就是「调用搜索之后断输出」。内容一直在，只是去搜了个索。
                    val currentText = joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis)
                    // stage 文案按工具类型给：早先固定写「正在联网搜索…」，
                    // 传图 / 生图 / 读资料时也这么显示，用户会以为在搜网页。
                    val stageLabel = when {
                        call.name == SearchTools.WEB_SEARCH -> "正在联网搜索…"
                        com.mistakebook.data.chat.MathTools.handles(call.name) -> "正在精确计算…"
                        com.mistakebook.data.chat.ScienceTools.handles(call.name) ->
                            com.mistakebook.data.chat.ScienceTools.stageLabel(call.name)
                        call.name == com.mistakebook.data.library.LibraryTools.SEARCH -> "正在检索资料库…"
                        com.mistakebook.data.library.LibraryTools.handles(call.name) -> "正在读取资料库…"
                        call.name == MediaTools.DESCRIBE_IMAGE ||
                            call.name == MediaTools.OCR_IMAGE -> "正在查看图片…"
                        call.name == MediaTools.GENERATE_IMAGE -> "正在生成图片…"
                        call.name == com.mistakebook.data.chat.MemoryTools.SAVE -> "正在记下这条…"
                        call.name == com.mistakebook.data.chat.AskUserTools.ASK_USER -> "等你选一下…"
                        com.mistakebook.data.chat.PlotTools.handles(call.name) -> "正在画函数图像…"
                        com.mistakebook.data.chat.SaveQuestionTools.handles(call.name) -> "正在存进错题本…"
                        else -> "正在调用工具…"
                    }
                    ChatGenerationBus.publish(
                        ChatGenerationBus.Snapshot(
                            assistantId = assistantId,
                            content = currentText,
                            sessionId = sessionId,
                            stage = stageLabel
                        )
                    )
                    val result = when (call.name) {
                        com.mistakebook.data.chat.MathTools.CALCULATOR -> {
                            val expression = com.mistakebook.data.chat.MathTools
                                .parseExpression(call.arguments)
                            if (expression == null) {
                                "计算未执行：参数缺少 expression 字段，请修正后重试。"
                            } else {
                                com.mistakebook.data.chat.MathTools.evaluate(expression)
                            }
                        }

                        SearchTools.WEB_SEARCH -> {
                            val query = SearchTools.parseSearchQuery(call.arguments)
                            if (query == null) {
                                "搜索未执行：参数缺少 query 字段，请修正后重试。"
                            } else {
                                executeWebSearch(
                                    container, settings, profile, query,
                                    oriQuestion = lastUserQuestion
                                )
                            }
                        }

                        MediaTools.DESCRIBE_IMAGE -> executeDescribeImage(
                            container = container,
                            sessionId = sessionId,
                            settings = settings,
                            question = MediaTools.argument(call.arguments, "question"),
                            imageFile = pickImageFile(
                                container,
                                sessionId,
                                MediaTools.integerArgument(call.arguments, "image_index"),
                                sessionImageFile
                            ),
                            stage = { stage -> publishStage(currentText, stage) }
                        )

                        MediaTools.OCR_IMAGE -> executeOcrImage(
                            container = container,
                            sessionId = sessionId,
                            settings = settings,
                            question = MediaTools.argument(call.arguments, "question"),
                            imageFile = pickImageFile(
                                container,
                                sessionId,
                                MediaTools.integerArgument(call.arguments, "image_index"),
                                sessionImageFile
                            ),
                            stage = { stage -> publishStage(currentText, stage) }
                        )

                        MediaTools.GENERATE_IMAGE -> {
                            val before = generatedImages.size
                            val result = executeGenerateImage(
                                container = container,
                                settings = settings,
                                prompt = MediaTools.argument(call.arguments, "prompt"),
                                generated = generatedImages,
                                stage = { stage -> publishStage(currentText, stage) }
                            )
                            // v0.0.126（issue #38）：生图当场落成会话附件，**不等
                            // tool loop 结束**。旧实现在循环结束后才复制落库，
                            // 模型拿着图继续讲几十秒，用户这边一直白着——
                            // 「画完图第一时间没有渲染出来」正是这一段。
                            // 落库即触发附件 Flow，气泡图片下一帧就出来。
                            generatedImages.drop(before).forEach { path ->
                                runCatching {
                                    persistGeneratedImage(container, sessionId, assistantId, path)
                                }
                            }
                            result
                        }

                        // 资料库检索：与资料库页共用本地关键词检索。
                        com.mistakebook.data.library.LibraryTools.SEARCH -> {
                            val query = com.mistakebook.data.library.LibraryTools
                                .parseSearchQuery(call.arguments)
                            if (query == null) {
                                "检索未执行：参数缺少 query 字段，请修正后重试。"
                            } else {
                                val hits = com.mistakebook.data.library.LibrarySearch.search(
                                    root = com.mistakebook.data.library.LibraryStore
                                        .ensureDir(container.files.rootDir),
                                    query = query,
                                    topK = 6
                                )
                                com.mistakebook.data.library.LibraryTools.formatHits(query, hits)
                            }
                        }

                        // 资料库只读工具（v0.0.57）。目录在这里解析：
                        // AppFiles.rootDir + "library"，与资料库页面同一处。
                        com.mistakebook.data.library.LibraryTools.LIST,
                        com.mistakebook.data.library.LibraryTools.READ ->
                            com.mistakebook.data.library.LibraryTools.execute(
                                root = com.mistakebook.data.library.LibraryStore
                                    .ensureDir(container.files.rootDir),
                                name = call.name,
                                arguments = call.arguments
                            )

                        com.mistakebook.data.chat.MemoryTools.SAVE -> {
                            // 只做合并追加，不重跑 LLM：一次工具调用不该再等一次模型。
                            val facts = com.mistakebook.data.chat.MemoryTools
                                .parseFacts(call.arguments)
                            memoryWrittenThisTurn = memoryWrittenThisTurn || facts.isNotEmpty()
                            val written = runCatching {
                                container.memoryRepository.appendFacts(facts)
                            }.getOrDefault(0)
                            if (written > 0) {
                                "已写入记忆 $written 条：${facts.joinToString("；")}。" +
                                    "不要在回答里复述这份记忆。"
                            } else {
                                "这些信息记忆里已经有了（或内容为空），没有重复写入。"
                            }
                        }

                        com.mistakebook.data.chat.PlotTools.PLOT_FUNCTION -> {
                            val request = com.mistakebook.data.chat.PlotTools.parse(call.arguments)
                            if (request == null) {
                                "绘图失败：参数里缺 expressions（要画的函数表达式数组），" +
                                    "请把表达式放进 expressions 再调一次。"
                            } else {
                                when (val plotted = com.mistakebook.math.FunctionPlotter.plot(request)) {
                                    is com.mistakebook.math.FunctionPlotter.Result.Ok -> {
                                        // 图**确定性**插进回答正文（见 ToolRoundState.injectAnswer）：
                                        // 让模型转述这份 SVG 既烧 token 又必然被截断。
                                        rounds.injectAnswer(
                                            "\n\n" +
                                                com.mistakebook.data.chat.PlotTools
                                                    .fence(plotted.svg) +
                                                "\n\n"
                                        )
                                        "已绘制函数图像并插进回答正文：" +
                                            com.mistakebook.data.chat.PlotTools.summary(request.curves, plotted) +
                                            "。图像是按表达式精确采样算出来的，请直接依据它讲解，" +
                                            "**不要再手写 SVG 重画**，也不要用生图工具。"
                                    }

                                    is com.mistakebook.math.FunctionPlotter.Result.Failed ->
                                        "绘图失败：${plotted.message}（修正表达式或范围后再调一次）"
                                }
                            }
                        }

                        com.mistakebook.data.chat.SaveQuestionTools.SAVE_QUESTION -> {
                            val draft = com.mistakebook.data.chat.SaveQuestionTools.parse(call.arguments)
                            if (draft == null) {
                                "存错题失败：缺少题干（stem），请把题目描述整理好再调一次。"
                            } else {
                                val saved = runCatching {
                                    container.questionRepository.save(draft, System.currentTimeMillis())
                                }.getOrNull()
                                if (saved != null) {
                                    "已存进错题本（${draft.subjectName.ifBlank { "未分类" }}）：" +
                                        "「${draft.stem.take(30)}」。回复里简短确认一句即可，" +
                                        "不必重复整道题。"
                                } else {
                                    "存错题失败：写入本机数据库时出错，请告诉用户稍后重试。"
                                }
                            }
                        }

                        com.mistakebook.data.chat.AskUserTools.ASK_USER -> {
                            com.mistakebook.data.chat.AskUserTools.execute(
                                arguments = call.arguments,
                                askId = call.id,
                                sessionId = sessionId
                            )
                        }

                        // K2 的 when(call.name) 不收布尔条件分支——用 in + contains
                        in com.mistakebook.data.chat.ScienceTools -> {
                            com.mistakebook.data.chat.ScienceTools.execute(call.name, call.arguments)
                        }

                        else -> "未识别的工具「${call.name}」，请改用你确定存在的工具。"
                    }
                    // 工具跑完了：内容照旧带上，撤掉 stage。空 content 的快照一律不再发。
                    //
                    // **必须重新取**（不能复用工具执行前那份 `currentText`）：界面是
                    // 整体替换语义，工具里往回答注入过内容的话（函数图像 SVG），
                    // 拿旧内容发一次会把刚画好的图从屏幕上抹掉——图在库里、
                    // 用户在屏幕上却看不见。
                    ChatGenerationBus.publish(
                        ChatGenerationBus.Snapshot(
                            assistantId = assistantId,
                            content = joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis),
                            sessionId = sessionId
                        )
                    )
                    llmMessages += com.mistakebook.net.llm.ChatMessage(
                        role = "tool",
                        content = JsonPrimitive(result),
                        toolCallId = call.id,
                        name = call.name
                    )
                }
                toolRound++
            }

            // 生图工具产出的图：**存成会话附件**，不写进消息正文。
            //
            // 早先是往 content 里追加 `![](绝对路径)`，三个问题：
            // ① 绝对路径进了正文，每次打开会话都要走一遍 Markdown 解析；
            // ② 路径指向 filesDir/images/gen 的缓存文件，缓存清理后整条
            //    会话的图变死链；③ 有用户反馈「生图后这个对话点进去就闪退」。
            // 走附件：图复制到会话目录（删会话一并清理），渲染走已验证的
            // 气泡图片路径，正文保持干净。
            if (generatedImages.isNotEmpty()) {
                // 兜底：正常情况下生图那一轮已经落库并从这里移除；
                // 万一遗漏（旧路径/异常），这里补一次，仍保证只落一份。
                generatedImages.toList().forEach { path ->
                    runCatching {
                        persistGeneratedImage(container, sessionId, assistantId, path)
                    }
                }
                generatedImages.clear()
                publishPreview()
            }

            // 对话收尾后的记忆自动提取（v0.0.128，issue #42）。
            //
            // 两个前提：本轮用户那句话命中「长期信息」措辞闸门，且模型自己
            // 没有调用过 save_memory。扔到 appScope 里跑——提取是一次额外的
            // 模型调用，不该让停止按钮多转两秒、也不该拖慢服务收尾；
            // 失败当没发生（记忆是增益，不产生错误提示）。
            val extractUserText = lastUserQuestion
            if (extractUserText != null) {
                val alreadyWritten = memoryWrittenThisTurn
                container.appScope.launch {
                    runCatching {
                        container.memoryExtractor.maybeExtract(
                            userText = extractUserText,
                            answer = joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis),
                            profile = profile,
                            memoryWrittenThisTurn = alreadyWritten
                        )
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            // 用户按了停止 / 服务被销毁：不是失败，保留已收到的内容。
            status = MessageStatus.CANCELED
            throw cancelled
        } catch (loop: LoopDetectedException) {
            // 循环输出被确认：中断本轮，但**保留已生成的内容**（前面正常
            // 的部分是有用的），尾部补一句说明让用户知道为什么停。按 DONE
            // 收尾——这不是失败，是一次主动止损；补的说明文字进正文，
            // 不需要额外的界面管道。
            status = MessageStatus.DONE
            rounds.onDelta("\n\n" + getString(R.string.chat_loop_stopped_suffix))
        } catch (t: Throwable) {
            // 工具循环里任何没被事件化的意外（DB 写失败、组装消息炸掉等）
            // 都要落成 FAILED。按 DONE 静默收尾的话，用户看到的是
            // 「生成结束了、答案却只有半截」且没有任何错误提示。
            status = MessageStatus.FAILED
            errorText = t.message?.takeIf { it.isNotBlank() } ?: "生成过程出现异常"
        } finally {
            // 收尾必须放 finally：取消时 CancellationException 已经抛出去了。
            withContext(NonCancellable) {
                flush()
                // 截断标记落库（v0.0.154）：finish_reason=length 的消息持久化
                // 记号，「继续生成」入口据此常驻——此前徽标只在本次会话内存里，
                // 重启后用户看到的残缺回答与完整回答一模一样。
                if (status == MessageStatus.DONE && wasTruncated) {
                    rounds.injectAnswer(ChatFinish.LENGTH_MARKER)
                    repository.updateAssistantContent(
                        assistantId,
                        joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis)
                    )
                }
                repository.finishAssistantMessage(
                    id = assistantId,
                    status = status,
                    errorMessage = errorText,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens
                )
                ChatGenerationBus.publish(
                    ChatGenerationBus.Snapshot(
                        assistantId = assistantId,
                        content = joinThinkingAndAnswer(rounds.answer, rounds.thinking, rounds.thinkingMillis),
                        finished = true,
                        promptTokens = promptTokens,
                        truncated = wasTruncated,
                        failed = status == MessageStatus.FAILED,
                        canceled = status == MessageStatus.CANCELED,
                        errorText = errorText,
                        sessionId = sessionId
                    )
                )
            }
            // 撤通知 + 停服务放在 finally 里：取消路径会 rethrow，
            // 写在 try 之后的那段代码根本不会执行——服务会变成
            // 「没有前台通知的空服务」，被系统按后台服务限制杀掉。
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            // 清掉进程级的在途标记，否则下一次生成前「停止」会误判成
            // 「还有生成在跑」，而实际上早就跑完了。
            if (runningSessionId == sessionId) {
                currentJob = null
                runningSessionId = 0L
            }
        }
    }

    /** 失败收尾：直接落终态并停服务。 */
    private suspend fun finishWith(
        assistantId: Long,
        content: String,
        status: MessageStatus,
        errorText: String?,
        sessionId: Long
    ) {
        val app = application as? MistakeBookApp ?: return
        withContext(NonCancellable) {
            app.container.chatRepository.finishAssistantMessage(
                id = assistantId,
                status = status,
                errorMessage = errorText,
                promptTokens = 0,
                completionTokens = 0
            )
            ChatGenerationBus.publish(
                ChatGenerationBus.Snapshot(
                    assistantId = assistantId,
                    content = content,
                    finished = true,
                    failed = status == MessageStatus.FAILED,
                    canceled = status == MessageStatus.CANCELED,
                    errorText = errorText,
                    sessionId = sessionId
                )
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        clearRunningSlot(sessionId)
    }

    // ------------------------------------------------------------ 通知

    private fun buildNotification(): Notification {
        ensureChannel()
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            // 通知小图标用纯剪影的山：桌面那张带雪线云星，缩到 24dp 只会糊成一团
            .setSmallIcon(R.drawable.ic_stat_generating)
            .setContentTitle(getString(R.string.chat_service_generating))
            .setContentText(getString(R.string.chat_service_background_hint))
            // 常驻、静默：它是用户主动发起的持续任务，不是一条「通知」
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .addAction(
                0,
                getString(R.string.chat_stop),
                PendingIntent.getService(
                    this,
                    REQUEST_STOP,
                    Intent(this, ChatGenerationService::class.java).apply { action = ACTION_STOP },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.chat_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.chat_channel_desc)
                setShowBadge(false)
            }
        )
    }

    // ------------------------------------------------------------ 联网搜索（v0.0.43 工具执行侧）

    /**
     * 执行一次 web_search 工具，返回给模型的文本结果。
     *
     * **永远不返回 null**：搜索结果要以 role=tool 消息回传，空内容会让
     * 模型困惑。无 Key / 无结果 / 网络失败各自给一句人话，让模型基于
     * 自身知识回答并说明未能联网——搜索是增强，不是依赖。
     *
     * 出口优先级同旧版：用户选了 DeepSeek 就先试官方搜索（复用其渠道
     * Key），渠道不在或失败则退 Tavily；直接选 Tavily 就只用 Tavily。
     */
    /**
     * 把生图结果落到会话附件表：复制进会话目录 + 插一条 IMAGE 附件。
     *
     * 走附件而不是写正文的理由见调用处注释。附件路径是成熟的渲染路径
     * （[com.mistakebook.ui.chat.ChatViewModel.loadBubbleImages] 直接出图），
     * 且删会话时随目录一起清理。
     */
    private suspend fun persistGeneratedImage(
        container: com.mistakebook.di.AppContainer,
        sessionId: Long,
        assistantId: Long,
        sourcePath: String
    ) {
        val src = File(sourcePath)
        if (!src.isFile || src.length() == 0L) return
        val dir = container.files.chatDir(sessionId).apply { mkdirs() }
        val target = File(dir, "gen_${System.currentTimeMillis()}_${src.name}")
        src.copyTo(target, overwrite = true)
        container.chatRepository.insertAttachment(
            com.mistakebook.data.local.entities.ChatAttachment(
                messageId = assistantId,
                sessionId = sessionId,
                kind = com.mistakebook.domain.AttachmentKind.IMAGE,
                localPath = target.absolutePath,
                fileName = "示意图.png",
                mimeType = "image/png",
                status = com.mistakebook.domain.AttachmentStatus.READY,
                sizeBytes = target.length(),
                createdAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * 按模型给的 [index] 挑一张图；没给（或越界）就用最近的那张。
     *
     * 顺序与**附件清单**一致（按 id 升序 = 发出的先后），
     * 模型说「第 2 张图」时指的就是同一个「第 2 张」。
     */
    private suspend fun pickImageFile(
        container: com.mistakebook.di.AppContainer,
        sessionId: Long,
        index: Int?,
        fallback: File?
    ): File? {
        if (index == null) return fallback
        val images = container.chatRepository.imageAttachmentsOf(sessionId)
            .filter {
                it.status == com.mistakebook.domain.AttachmentStatus.READY &&
                    it.kind == com.mistakebook.domain.AttachmentKind.IMAGE
            }
            .sortedBy { it.id }
        val picked = images.getOrNull(index - 1) ?: return fallback
        val file = File(picked.localPath)
        return if (file.isFile && file.length() > 0L) file else fallback
    }

    /**
     * 本次会话最近一张用户发的图（识图 / OCR 工具的输入）。
     *
     * ## 为什么不能从请求上下文里取
     *
     * 早先的实现从 `context.messages` 的 `images` 里找 base64 data URL——
     * 但那些 data URL **只在模型支持识图时才会被填**（见
     * `ChatRepository.toOutgoing`：不识图的模型不收图片本体）。
     * 于是「模型不识图 → 图片被丢掉 → 识图工具也拿不到图」，
     * 工具永远返回「本次对话没有可读取的图片」。
     * 这正是「不可识图的模型根本接收不到文件」的另一半原因：
     * 不是模型不肯看，是**客户端压根没把图递给工具**。
     *
     * 现在直接查会话的图片附件表：附件文件一直在私有目录里，
     * 与模型能不能看图无关。
     */
    private suspend fun latestImageFile(
        container: com.mistakebook.di.AppContainer,
        sessionId: Long
    ): File? {
        val attachments = container.chatRepository.imageAttachmentsOf(sessionId)
        val ready = attachments.filter {
            it.status == com.mistakebook.domain.AttachmentStatus.READY
        }
        // 附件按 id **倒序**返回（最新的在前），所以第一张就是最新发的。
        val target = ready.firstOrNull() ?: return null
        val file = File(target.localPath)
        if (!file.isFile || file.length() == 0L) return null
        return file
    }

    /**
     * 执行 `describe_image`：让当前多模态大模型读图，把读到的内容回给主模型。
     *
     * 结果只进上下文（role=tool），不直接糊在界面上——这正是用户要的
     * 「作为一种工具存在，而不是在下面显示识别细节」。
     */
    private suspend fun executeDescribeImage(
        container: com.mistakebook.di.AppContainer,
        sessionId: Long,
        settings: com.mistakebook.data.prefs.SettingsSnapshot,
        question: String?,
        imageFile: File?,
        stage: (String) -> Unit
    ): String {
        val vision = settings.activeProfile
            ?: return "看图工具不可用：请先在设置中配置支持多模态的大模型。"
        if (!vision.isConfigured()) {
            return "看图工具不可用：当前多模态大模型配置不完整（地址 / Key / 模型名）。"
        }
        if (imageFile == null) {
            return "本次对话没有可读取的图片：用户没有发图，或图片附件已失效。"
        }
        stage("当前模型正在看图…")
        val reply = container.llmClient.plainTextWithImage(
            profile = vision,
            systemPrompt = "你是一个识图助手。按用户的要求准确读取图片内容：" +
                "文字、公式、表格、图形结构如实转录；" +
                "看不清的地方直说看不清，不要编造。直接给结果，不要解释你怎么看的。",
            userPrompt = question ?: "请完整描述这张图的内容。",
            imageFile = imageFile,
            longEdgePx = settings.imageLongEdgePx
        )
        return when (reply) {
            is com.mistakebook.net.ApiResult.Success ->
                reply.data.trim().ifBlank { "图片识别没有返回内容。" }.also { text ->
                    // 回写附件：这一轮读到的内容下一轮直接可用，
                    // 不用让模型再调一次识图工具。
                    if (text.isNotBlank()) {
                        persistImageText(container, sessionId, imageFile, text)
                    }
                }

            is com.mistakebook.net.ApiResult.Failure ->
                "看图失败：${reply.error.displayMessage.ifBlank { "请检查大模型是否支持图片输入" }}"
        }
    }

    /**
     * 执行 `generate_image`：按模型给的英文 prompt 出一张示意图。
     *
     * 图落盘后记进 [generated]，循环结束会以 Markdown 接到回答末尾，
     * 用户在气泡里直接看到。
     */
    /**
     * 执行 `ocr_image`：用 **MinerU** 把图里的文字读出来（就是以前那个
     * 预处理，只是现在由模型决定要不要读）。
     *
     * 结果同样只进上下文（role=tool）。
     */
    private suspend fun executeOcrImage(
        container: com.mistakebook.di.AppContainer,
        sessionId: Long,
        settings: com.mistakebook.data.prefs.SettingsSnapshot,
        question: String?,
        imageFile: File?,
        stage: (String) -> Unit
    ): String {
        if (!settings.ocrConfigured) {
            return "OCR 工具不可用：尚未在设置里配置 MinerU Key。"
        }
        if (imageFile == null) {
            return "本次对话没有可读取的图片：用户没有发图，或图片附件已失效。"
        }
        stage("正在用 OCR 读取图片文字…")
        val result = container.chatImageOcr.recognize(
            sessionId = sessionId,
            imageFile = imageFile,
            settings = settings,
            onStage = { s -> stage("正在用 OCR 读取图片文字：$s") }
        )
        return when (result) {
            is com.mistakebook.net.ApiResult.Success ->
                if (result.data.isBlank()) {
                    "OCR 完成，但这张图里没有读出文字（可能是纯图形或拍摄模糊）。"
                } else {
                    // **回写到附件**：这一轮模型读到了文字，下一轮（以及
                    // 历史轮次的上下文组装）也要能看到——不然用户隔一句
                    // 再问「刚才那张图里的第三题」，模型又要重新识别一次。
                    persistImageText(container, sessionId, imageFile, result.data)
                    // 问题一并带上：让模型知道这段文字是拿来回答什么的
                    val prefix = question?.let { "用户想知道：$it\n\n" } ?: ""
                    "$prefix【图片中的文字（OCR）】\n${result.data}"
                }

            is com.mistakebook.net.ApiResult.Failure ->
                "OCR 失败：${result.error.displayMessage.ifBlank { "请检查 OCR 供应商或网络配置" }}"
        }
    }

    /**
     * 把工具读到的图片文字回写到附件的 `textExcerpt`。
     *
     * 有了它，下一轮请求组装上下文时（见
     * `ChatRepository.toOutgoing`）这段文字会自动带上——
     * 模型不用再调一次工具，附件清单里也会显示「图片文字已提取，见上文」。
     */
    private suspend fun persistImageText(
        container: com.mistakebook.di.AppContainer,
        sessionId: Long,
        imageFile: File?,
        text: String
    ) {
        if (imageFile == null || text.isBlank()) return
        val target = container.chatRepository.imageAttachmentsOf(sessionId)
            .firstOrNull { it.localPath == imageFile.absolutePath }
            ?: return
        runCatching { container.chatRepository.updateAttachmentOcr(target.id, text) }
    }

    private suspend fun executeGenerateImage(
        container: com.mistakebook.di.AppContainer,
        settings: com.mistakebook.data.prefs.SettingsSnapshot,
        prompt: String?,
        generated: MutableList<String>,
        stage: (String) -> Unit
    ): String {
        if (prompt == null) return "生图未执行：参数缺少 prompt 字段，请给出英文描述后重试。"
        if (!settings.imageConfigured) {
            return "生图工具不可用：尚未在设置 → 生图设置里配置渠道。"
        }
        stage("正在生成示意图…")
        val result = container.sceneImageGenerator.generate(
            cacheKeySeed = "chat:$prompt",
            systemPrompt = "",
            userPrompt = prompt,
            // 模型已经给了现成 prompt，不再让它自己改写一遍
            imagePrompt = prompt
        )
        return when (result) {
            is com.mistakebook.pipeline.SceneImageResult.Generated -> {
                generated += result.file.absolutePath
                "示意图已生成并显示给用户。请继续你的讲解，不要重复描述图片内容。"
            }

            is com.mistakebook.pipeline.SceneImageResult.Cached -> {
                generated += result.file.absolutePath
                "示意图已生成并显示给用户（命中缓存）。请继续你的讲解。"
            }

            is com.mistakebook.pipeline.SceneImageResult.NotConfigured ->
                "生图工具不可用：尚未在设置 → 生图设置里配置渠道。"

            is com.mistakebook.pipeline.SceneImageResult.Failed ->
                "生图失败：${result.message}"
        }
    }

    private suspend fun executeWebSearch(
        container: com.mistakebook.di.AppContainer,
        settings: com.mistakebook.data.prefs.SettingsSnapshot,
        profile: com.mistakebook.data.prefs.LlmProfile,
        query: String,
        /** 用户原始问题：传给 DeepSeek Search API 的 ori_question，改进 query 理解。 */
        oriQuestion: String? = null
    ): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                // DeepSeek 搜索 Key 三级来源：设置里单独配的 > 对话模型的
                // DeepSeek Key（复用）。两者都空时该出口不可用。
                val deepSeekKey = com.mistakebook.data.chat.pickSearchKey(
                    explicitKey = settings.deepseekSearchApiKey,
                    fallbackKey = profile.apiKey.takeIf {
                        it.isNotBlank() && profile.baseUrl.contains("deepseek", ignoreCase = true)
                    }
                )
                val tavilyKey = settings.tavilyApiKey.takeIf { it.isNotBlank() }
                val attempts: List<Pair<Int, String>> = when (settings.chatSearchProvider) {
                    com.mistakebook.data.chat.ChatSearchProvider.DEEPSEEK ->
                        buildList {
                            if (deepSeekKey != null) add(0 to deepSeekKey)
                            if (tavilyKey != null) add(1 to tavilyKey)
                        }

                    com.mistakebook.data.chat.ChatSearchProvider.TAVILY ->
                        tavilyKey?.let { listOf(1 to it) } ?: emptyList()
                }
                if (attempts.isEmpty()) {
                    return@withTimeoutOrNull "搜索未执行：未配置可用的搜索渠道" +
                        "（DeepSeek API Key 或 Tavily API Key，见设置页「联网搜索」）。"
                }
                for ((which, key) in attempts) {
                    val results = runCatching {
                        if (which == 0) {
                            com.mistakebook.data.chat.DeepSeekSearch.search(
                                container.searchHttpClient, key, query, oriQuestion
                            )
                        } else {
                            com.mistakebook.data.chat.TavilySearch.search(container.searchHttpClient, key, query)
                        }
                    }.getOrDefault(emptyList())
                    if (results.isNotEmpty()) {
                        return@withTimeoutOrNull com.mistakebook.data.chat.WebSearchFormatter.format(query, results)
                    }
                }
                "未找到相关网页结果。请基于自身知识回答，并说明未能联网核实。"
            }
        }.getOrNull() ?: "联网搜索失败（网络异常或超时）。请基于自身知识回答。"
    }

    private fun OutgoingMessage.toLlm() = com.mistakebook.net.llm.ChatMessage(
        role = when (role) {
            ChatRole.USER -> "user"
            ChatRole.ASSISTANT -> "assistant"
            ChatRole.SYSTEM -> "system"
        },
        content = if (images.isEmpty()) {
            JsonPrimitive(text)
        } else {
            val parts = buildList {
                add(ChatContentPart(type = ChatContentPart.TYPE_TEXT, text = text.ifBlank { "（见下图）" }))
                images.forEach {
                    add(ChatContentPart(type = ChatContentPart.TYPE_IMAGE, imageUrl = ImageUrl(it)))
                }
            }
            json.parseToJsonElement(json.encodeToString(partSerializer, parts))
        }
    )

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val partSerializer = kotlinx.serialization.builtins.ListSerializer(ChatContentPart.serializer())

    companion object {
        const val ACTION_STOP = "com.mistakebook.chat.STOP"

        const val EXTRA_SESSION_ID = "sessionId"
        const val EXTRA_QUESTION_ID = "questionId"

        /**
         * 本次请求要用的模型（覆盖配置里的默认模型）。
         *
         * 一个 provider（尤其是中转站）常常挂着多个模型，用户想在对话中
         * 直接切换。模型名由界面通过 Intent 传进来，**不下发给服务**。
         */
        const val EXTRA_MODEL = "model"

        /**
         * @资料库 选中的文件路径列表（v0.0.57）。
         *
         * 传路径而不是正文：正文最大可达多份 × 50KB，塞进 Intent 会撞
         * binder 事务大小上限（约 1MB）并抛 `TransactionTooLargeException`。
         * 服务在 IO 线程里自己读盘。
         */
        const val EXTRA_LIBRARY_PATHS = "libraryPaths"

        /**
         * 进程级的「在途生成」标记。
         *
         * 「停止」是静态入口（通知栏动作 / 界面按钮），拿不到服务实例，
         * 所以这里放一份静态引用。判断「有没有生成在跑」不能只看
         * 总线快照——快照为 null（还没发第一帧、或已被新一轮覆盖）时
         * 会误判成「没在跑」，点停止毫无反应。
         */
        @Volatile
        private var currentJob: Job? = null

        /** [currentJob] 正在为哪个会话生成。0 表示无。 */
        @Volatile
        private var runningSessionId: Long = 0L

        /**
         * 停止代际（v0.0.66）：每次 ACTION_STOP 递增。启动路径在
         * 「launch 之后、currentJob 赋值之前」若代际已变，说明停止
         * 恰好落在竞态窗口里——刚启的 job 立即取消，否则停止静默失效。
         */
        private val stopGeneration = java.util.concurrent.atomic.AtomicLong(0L)

        /** 清掉在途标记（只在确实是这个会话收尾时清）。 */
        private fun clearRunningSlot(sessionId: Long) {
            if (runningSessionId == sessionId) {
                currentJob = null
                runningSessionId = 0L
            }
        }

        /** 当前是否有生成在跑。 */
        fun isRunning(): Boolean = currentJob != null && currentJob!!.isActive

        /** 当前正在生成的会话 id；0 表示无。 */
        fun runningSession(): Long = runningSessionId

        private const val CHANNEL_ID = "chat_generation"
        private const val NOTIFICATION_ID = 4202
        private const val REQUEST_STOP = 4203

        /** 落库节流：与原实现一致，肉眼无差别但少几千次写。 */
        

private const val WRITE_THROTTLE_MS = 500L

        /** 预览节流：与原实现一致，避免每个 token 都让界面重组。 */

        private const val FINISH_REASON_LENGTH = "length"

        /** OpenAI 兼容口径的安全策略终止原因。 */
        private const val FINISH_REASON_CONTENT_FILTER = "content_filter"

        /**
         * 启动一次后台生成。
         *
         * 用 `startForegroundService`：生成要活过界面生命周期，
         * 而普通 `startService` 在后台会被系统立刻掐掉。
         */
        fun start(
            context: Context,
            sessionId: Long,
            questionId: Long?,
            model: String? = null,
            /** @资料库 选中的文件路径；服务据此读原文注入本轮上下文。 */
            libraryPaths: List<String> = emptyList()
        ) {
            val intent = Intent(context, ChatGenerationService::class.java).apply {
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_QUESTION_ID, questionId ?: -1L)
                if (!model.isNullOrBlank()) putExtra(EXTRA_MODEL, model)
                if (libraryPaths.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_LIBRARY_PATHS, ArrayList(libraryPaths))
                }
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        /** 停止当前这次生成（界面的「停止」按钮与通知的「停止」动作都走这里）。 */
        fun stop(context: Context) {
            // 没有活跃生成时不发：否则会**凭空启动一个服务实例**，
            // 而它没有前台通知，几秒后被系统的后台服务限制杀掉——
            // 白白制造一个「服务莫名消失」的怪现象。
            //
            // 判据用「在途 job 是否活跃」，而不是总线快照：
            // 快照为 null（还没发第一帧）时会把正在跑的任务误判成没在跑。
            val job = currentJob ?: return
            if (!job.isActive) {
                currentJob = null
                runningSessionId = 0L
                return
            }
            val intent = Intent(context, ChatGenerationService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }
    }
}

/**
 * 流式发布的自适应节流（v0.0.96，曲线取自 NovelForge 的同款问题）。
 *
 * 取值的两个来源：
 * - **下限 50ms**：短回答必须跟手，否则「模型秒回」看着像卡了一下；
 * - **上限 150ms（≈6.7Hz）**：再慢，reverseLayout 列表每发布一次整体平移一次，
 *   眼睛读到的就是离散跳变。长回答反正一次发布的开销由尾部那一块决定，
 *   不随全文长度增长，所以长度只该轻微影响刷新率，不该主导它。
 *
 * 诚实地说：6.7Hz 仍是 6.7 次跳变，不是 60fps 的连续滚动——
 * 这条曲线解决的是「一抽一抽」，不是「丝滑」。
 */
internal fun streamPublishIntervalMs(chars: Int): Long = when {
    chars <= 400 -> 50L
    else -> (50L + chars / 60L).coerceAtMost(150L)
}
