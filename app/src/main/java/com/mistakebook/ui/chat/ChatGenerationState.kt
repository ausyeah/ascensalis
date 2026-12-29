package com.mistakebook.ui.chat

internal enum class ChatGenerationPhase { IDLE, STARTING, STREAMING }

internal fun generationAfterSnapshot(snapshot: ChatGenerationBus.Snapshot): ChatGenerationState =
    if (snapshot.finished) ChatGenerationState() else ChatGenerationState().streaming(snapshot.assistantId)

internal fun generationServiceRunning(
    serviceRunning: Boolean,
    runningSessionId: Long,
    currentSessionId: Long
): Boolean = serviceRunning && (runningSessionId == 0L || runningSessionId == currentSessionId)

internal data class ChatGenerationState(
    val phase: ChatGenerationPhase = ChatGenerationPhase.IDLE,
    val trackedMessageId: Long? = null,
    val startedAt: Long = 0L
) {
    val active: Boolean get() = phase != ChatGenerationPhase.IDLE

    fun starting(now: Long): ChatGenerationState = ChatGenerationState(
        phase = ChatGenerationPhase.STARTING,
        startedAt = now
    )

    fun streaming(messageId: Long): ChatGenerationState = ChatGenerationState(
        phase = ChatGenerationPhase.STREAMING,
        trackedMessageId = messageId,
        startedAt = startedAt
    )

    fun settled(): ChatGenerationState = ChatGenerationState()

    fun recoverIfAbandoned(serviceRunning: Boolean, now: Long): ChatGenerationState =
        if (active && !serviceRunning && now - startedAt > STARTUP_GRACE_MS) settled()
        else this

    companion object {
        const val STARTUP_GRACE_MS = 8_000L
    }
}

internal fun recoverChatGeneration(
    generation: ChatGenerationState,
    isStreaming: Boolean,
    serviceRunning: Boolean,
    now: Long
): ChatGenerationState? {
    if (!generation.active) {
        if (!isStreaming || serviceRunning) return null
        return ChatGenerationState()
    }
    return generation.recoverIfAbandoned(serviceRunning, now).takeIf { !it.active }
}

internal fun chatSnapshotApplies(
    snapshot: ChatGenerationBus.Snapshot,
    currentMessageId: Long?,
    generation: ChatGenerationState,
    accepting: Boolean = true
): Boolean = when {
    !accepting -> false
    currentMessageId != null -> currentMessageId == snapshot.assistantId
    generation.active -> generation.trackedMessageId == null ||
        generation.trackedMessageId == snapshot.assistantId
    else -> !snapshot.finished
}
