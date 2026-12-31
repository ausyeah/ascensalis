package com.mistakebook.ui.chat

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** Scroll ownership for a reverse-layout chat list. */
class AutoScrollCoordinator {
    /**
     * 是否处于「触底跟随」状态。
     *
     * 语义：**只有贴底时才跟随**。用户上滑离开底部 → 立即变成 false；
     * 回到底部 → 恢复 true。
     */
    var following by mutableStateOf(true)
        private set

    /** 是否显示「回到底部」悬浮按钮。 */
    var showJumpButton by mutableStateOf(false)
        internal set

    /**
     * 发送 / 点「回到底部」之后的**跟随锁**。
     *
     * 背景（v0.0.160 真机日志）：新消息插入的过渡帧里，index 0 还挂在视口下方
     * （gap = -148），旧的最新一条（index 1）仍贴底（offset = 0）。位置驱动
     * 会把这个过渡帧误判成「用户滚走了」并 pause；下一帧 gap 回到 0，但
     * snapshotFlow 只在值变化时发帧，恢复判据要求的「连续两帧」永远等不到，
     * 于是发送之后一直是不跟随：流式预览被冻结、回到底部按钮常驻。
     *
     * 锁的语义：**发送和点回到底部是用户明确要看最新**，此后只有用户
     * 真正触摸列表（[onPointerDown]）才允许位置驱动重新判定离开底部。
     * 布局过渡、键盘 inset、流式内容增长都不能把跟随关掉。
     */
    var followLocked by mutableStateOf(false)
        private set

    /**
     * 本 App 自己发起的滚动（回底动画）进行中。
     *
     * 这段时间里位置驱动那一路**不得**把状态改成「不跟随」——
     * 否则回底动画刚起步就被自己的中间帧打断，表现为「点按钮也回不去」。
     */
    var programmaticScroll by mutableStateOf(false)
        internal set

    /**
     * 思考块正在折叠/展开：这段窗口里增长锚定（path ④）**让路**。
     *
     * 为什么要让路：折叠块自己会按实测残差把按钮滚回原位，锚定再补一次就是
     * 2Δ——真机实测中部那条消息展开后按钮被补到输入栏后面（视口外）。
     * 让路窗口由折叠块在点击那一刻打开、补偿收尾后关闭；窗口内锚定只重取
     * 基线、不补偿，保证**只有一个补偿者**。
     */
    var thinkingToggleWindow by mutableStateOf(false)
        internal set

    /** 打开/关闭折叠窗口（由折叠块调用，成对使用）。 */
    fun beginThinkingToggle() {
        thinkingToggleWindow = true
    }

    fun endThinkingToggle() {
        thinkingToggleWindow = false
    }

    /** 用户手指接触屏幕（或已滚离底部）：交出滚动权。 */
    fun pause() {
        followLocked = false
        following = false
        showJumpButton = true
    }

    /** 回到触底：恢复跟随。 */
    fun resume() {
        following = true
        showJumpButton = false
    }

    /** 发送 / 回到底部后锁定跟随，直到用户主动触摸列表。 */
    fun lockFollow() {
        followLocked = true
        resume()
    }

    /**
     * 点「回到底部」：滑到底部并恢复跟随。
     *
     * 动画期间置 [programmaticScroll]，避免位置驱动把回底动画误判成
     * 「用户又滚走了」。
     */
    /**
     * 是否有手指按在列表上（**不等触摸 slop**）。
     *
     * v0.0.126（issue #39）：`isScrollInProgress` / `collectIsDraggedAsState`
     * 都要等手指越过 slop 才翻真，之前的十几 dp 里列表仍在自动跟随、
     * 流式气泡仍在长高——用户体感就是「一抽一抽、不跟手」。
     * 由列表的 pointerInput 在 Initial pass 里直接写这个标记：
     * 按下瞬间暂停跟随、按住期间不判位置（松手后才重新按位置恢复）。
     */
    var pointerDown: Boolean = false

    /** 按下：立刻交出滚动权。 */
    fun onPointerDown() {
        followLocked = false
        pointerDown = true
        pause()
    }

    /** 抬起/取消：交还给位置驱动判定。 */
    fun onPointerUp() {
        pointerDown = false
    }

    suspend fun jumpToBottom(state: LazyListState) {
        if (state.layoutInfo.totalItemsCount > 0) {
            programmaticScroll = true
            try {
                state.animateScrollToItem(0)
            } finally {
                programmaticScroll = false
            }
        }
        lockFollow()
    }
}

/**
 * 触底跟随判定状态机（纯逻辑，可单测）。
 *
 * ## 间隙的正确语义（v0.0.52 修正，Paparazzi 实测）
 *
 * 旧版把 `(viewportEndOffset - afterContentPadding) - (itemOffset + itemSize)`
 * 当作「最新一条底边与内容区底边的间隙」——那是**正序布局**的算法。反向布局下
 * `item.offset` 本身就是「内容区底边 - item 底边」（实测：贴底时 item 0 的
 * offset = 0，被往下滚出 d px 时 offset = -d），旧公式在贴底时算出的是
 * 「视口高 - item 高」这种量级（≈2000px），于是：
 *
 * - 贴底时 gap ≈ 2000 > 离开容差 → 第一帧就判「不在底部」→ **触底不跟随**；
 * - 用户滚到列表接近最顶时，旧公式偶然落进恢复容差 → 恢复跟随并把人拽回底部
 *   ——**不触底有的时候又在跟随**。
 *
 * 现在 [newestGapOf] 直接返回 item 0 的 offset：贴底 = 0，滚离 = 负，
 * index 0 不在可见集 = null。判据因此变成以 0 为中心的小带：
 * - **离开**（跟随 → 暂停）：gap 跌出 `[-resumeTol, +leaveTol]` 单帧生效；
 * - **恢复**（暂停 → 跟随）：gap 落回 `[-resumeTol, +resumeTol]` 且连续
 *   [RESUME_FRAMES] 帧成立（公式位图到位等布局抖动造成的一两帧回摆，
 *   不得把人拽回底部）。
 *
 * @param gap 最新一条消息底边与内容区底边的间隙（px），见 [newestGapOf]；
 *   `null` 表示最新一条根本不在可见集里（用户在看历史），必然不在底部。
 */
internal class BottomFollowStateMachine(
    private val leaveTolerancePx: Int,
    private val resumeTolerancePx: Int
) {
    /** 当前是否判「在底部」。与跟随状态同向，由 [onGap] 驱动。 */
    var atBottom: Boolean = true
        private set

    /** 恢复判据已连续成立的帧数。 */
    private var resumeStreak = 0

    /**
     * 喂入一帧的间隙，返回本帧之后是否判「在底部」。
     * 返回值同时是状态机的最新状态。
     */
    fun onGap(gap: Int?): Boolean {
        val candidate = when {
            gap == null -> false
            atBottom -> gap in -resumeTolerancePx..leaveTolerancePx
            else -> gap in -resumeTolerancePx..resumeTolerancePx
        }
        if (candidate == atBottom) {
            resumeStreak = 0
            return atBottom
        }
        if (!atBottom && candidate) {
            // 迟滞：恢复判据要连续多帧成立，单帧回摆不恢复
            resumeStreak++
            if (resumeStreak < RESUME_FRAMES) return atBottom
        }
        atBottom = candidate
        resumeStreak = 0
        return atBottom
    }

    companion object {
        /** 恢复跟随要求的连续帧数（迟滞防抖）。 */
        const val RESUME_FRAMES = 2
    }
}

/**
 * 反向列表（index 0 = 最新一条，贴底）的滚动跟随。
 *
 * ## 用户要求的行为契约（v0.0.53）
 *
 * 1. **触底就跟随**：贴在底部时，新消息/新内容自动保持在底边；
 * 2. **手接触就停止跟随**：手指一按上去，立刻交出滚动权；
 * 3. **点向下按钮就滑到触底然后跟随**：按钮 → 动画回底 → 恢复跟随；
 * 4. **一旦不触底就不跟随**：离开底部后，任何新内容都不再把列表拽回去。
 *
 * ## 为什么 v0.0.52 还会「一跳一跳」
 *
 * 老实现有两条互相打架的滚动路径：
 * - 「暂停期间的内容增长补偿」：每帧比较锚点 item 顶边的 Y 值，
 *   不等就 `scrollToItem` 把它拨回去；
 * - 「跟随时的回底动画」：`animateScrollToItem(0)`。
 *
 * 前者的判据是**精确浮点不等**（`currentTop != anchorTopY`），而它拨回去
 * 的量又是用 `scrollToItem` 的绝对偏移算的——两者的坐标基准并不严格一致，
 * 于是每一帧都在「拨过去 → 差一点点 → 再拨」，用户看到的就是列表在
 * **不触底时也一跳一跳**（v0.0.52 用户反馈原话）。
 *
 * 现在把这件事彻底简化：
 * - **跟随与否只看几何**（贴底判定），不再有「补偿滚动」这条路径；
 * - 跟随的回底只在**新消息到达**这一个时刻发生一次（key 变化驱动），
 *   流式增长期间不重复重启动画；
 * - 「是否跟随」与「要不要回底」解耦：回底与否用**紧贴底的窄带**判定，
 *   用户哪怕上滑 3px 也不算贴底，不会被莫名拽回底部。
 *
 * @param state 反向布局的列表状态；
 * @param latestItemKey 最新一条消息的 key，变化 = 有新消息到达。
 */
@Composable
fun rememberAutoScrollEffect(
    state: LazyListState,
    latestItemKey: Long?,
    /**
     * 用户主动发送计数器（v0.0.160）：每 +1 表示「用户发了新消息」。
     *
     * 与 [latestItemKey] 分开：发送那一刻最新一条还是上一轮的回答，
     * 消息 id 没变；只有这个计数器能区分「用户发送」与「普通重组」。
     */
    sendEpoch: Long = 0L
): AutoScrollCoordinator {
    // 手指按下/抬起的钩子在 [AutoScrollCoordinator.onPointerDown/Up]，
    // 由列表的 pointerInput 直接调用（见 ChatMessageList）。
    val coordinator = remember { AutoScrollCoordinator() }
    val isDragged by state.interactionSource.collectIsDraggedAsState()
    // collect{} 里读的是**组合期捕获**的值，会一直是旧的。
    // 手指状态必须用 rememberUpdatedState 才能拿到实时值。
    val draggedNow by rememberUpdatedState(isDragged)
    val leaveTolerancePx = with(LocalDensity.current) { LEAVE_TOLERANCE_DP.roundToPx() }
    val resumeTolerancePx = with(LocalDensity.current) { RESUME_TOLERANCE_DP.roundToPx() }
    val policy = remember(leaveTolerancePx, resumeTolerancePx) {
        BottomFollowStateMachine(leaveTolerancePx, resumeTolerancePx)
    }

    // ① 手指接触屏幕：立刻交出滚动权（比等位置变化更快，用户「手一碰就知道
    //    列表不会自己跑了」）。
    //
    //    v0.0.126（issue #39「手势的优先级不够」）：`collectIsDraggedAsState`
    //    要等手指**越过触摸 slop** 才翻真（8~16dp），这一窗口里列表还在按
    //    「贴底」自动跟、流式气泡还在长高，用户看到的就是「一抽一抽、不跟手」。
    //    现在由 [AutoScrollCoordinator.onPointerDown] 在**按下那一刻**暂停
    //    （列表 pointerInput 的 Initial pass 直接调它）——按下即交出滚动权，
    //    比等 slop 早十几 dp，手感是「一碰就停」。
    //    这里保留 dragged 的兜底：某些输入法/无障碍手势不发 pointer 事件。
    LaunchedEffect(isDragged) {
        if (isDragged) coordinator.pause()
    }


    // ② 位置驱动：贴底 → 跟随；离开底部 → 停止跟随并显示回底按钮。
    //
    //    手指还按着的时候**不判**位置：用户正在拖拽，位置每帧都在变，
    //    此刻判出来的「在不在底部」没有意义。
    LaunchedEffect(state, policy) {
        // 最近一个「确实看见过」的最新一条（index 0）的 key。
        //
        // 为什么需要它：`gap == null`（index 0 不在可见集）有两种完全不同的
        // 成因，而它们在几何上**不可区分**——
        // - **插入瞬态**：新消息刚插到 index 0、还在视口下方，原最新一条
        //   （现在是 index 1）仍贴底，它的 offset = 0；
        // - **用户翻到 item 边界**：用户在历史区恰好停在某条 item 的边界上，
        //   最底部可见 item 的 offset **同样是 0**。
        //
        // 旧实现只凭 `isFlushAtBottom` 就认定是瞬态并提前返回，于是第二种
        // 情况下 `following` 一直保持 true——下一条新消息一到，path ③ 就把人
        // 从历史区硬拽回底部。这就是用户反馈的「没有触底仍然会跟随」。
        // （v0.0.54 只在 path ③ 用 `wasFollowing` 加固过，但 `following`
        //   本身已经被这里写坏了，`wasFollowing` 读到的还是错的值。）
        //
        // 判别式：**最底部可见 item 的 key 是否就是上一个最新一条**。
        // 插入瞬态下贴底的那条正是原最新一条；用户翻过去之后，贴底的是更上面
        // 的某条，key 必然不同。这一条把两种情形彻底分开。
        var lastNewestKey: Any? = null
        // 只把 gap 与最新一条的 key 作为流的产物：发射时机与改造前完全一致
        // （这两个值变化才重算）。layoutInfo 在 collect 里现取——
        // 若把它也放进产物，任何布局变化都会触发一次发射，同样的 gap 会被
        // 反复喂进状态机，恢复跟随的两帧迟滞会被无意义地提前凑满。
        snapshotFlow {
            val info = state.layoutInfo
            Pair(newestGapOf(info), newestKeyOf(info))
        }.collect { (gap, newestKey) ->
            // 按住/拖拽期间一律不判位置：位置每帧都在变，判出来的
            // 「在不在底部」没有意义；而且中途 resume 会造成
            // 「冻结→解冻→一次性补帧→又被顶离底部→再冻结」的抖动
            // （issue #39 的「一抽一抽」）。恢复跟随只在手指松开后由位置驱动。
            if (draggedNow || coordinator.pointerDown || coordinator.programmaticScroll) {
                return@collect
            }
            // 发送 / 点回到底部后的锁定区间：别让插入过渡帧或键盘 inset 把刚
            // 恢复的跟随打回去。退出锁只能靠用户真正触摸列表（onPointerDown）。
            if (coordinator.followLocked) {
                coordinator.resume()
                return@collect
            }
            val previousNewestKey = lastNewestKey
            // index 0 在场才更新记忆；瞬态期间 index 0 是不可见的，记忆保持原值
            if (newestKey != null) lastNewestKey = newestKey
            val info = state.layoutInfo
            // 新消息刚插入、index 0 还挂在视口下方（offset 为负），而旧的最新一条
            // （现在的 index 1）仍贴底 offset = 0——这是插入瞬态，不是用户滚走。
            // 真机日志：这一帧 gap=-148，若按普通 gap 处理会立刻 pause；随后
            // gap 回到 0 只剩一次发射，状态机的「连续两帧」永远等不到，跟随
            // 就永久卡死在 false（流式预览冻结、回底按钮常驻）。
            if (gap != null && isVisibleNewestInsertionTransient(info, newestKey, previousNewestKey)) {
                coordinator.resume()
                return@collect
            }
            if (gap == null) {
                val bottomMostKey = info.visibleItemsInfo.firstOrNull()?.key
                val transient = isInsertionTransient(
                    bottomMostKey = bottomMostKey,
                    bottomMostFlush = isFlushAtBottom(info),
                    lastNewestKey = lastNewestKey
                )
                if (transient) {
                    // 主动 resume 而不是静默返回：贴底是几何事实，跟跟随态无关。
                    // 若此前因某一帧的误判被置成 false，这里把它纠回来——
                    // 否则接下来 path ④ 会认为「用户在看历史」而启动滚动锚定
                    // 补偿，把视口往上推，用户看到的就是「不跟随，反而小范围
                    // 往上跳一下」（v0.0.56 反馈）。
                    coordinator.resume()
                    return@collect
                }
                policy.onGap(null)
                coordinator.pause()
                return@collect
            }
            if (policy.onGap(gap)) coordinator.resume() else coordinator.pause()
        }
    }

    // ③ 新消息到达 → 只有「本来就在底部」才回底。
    //
    //    判据用**跟随态本身**，而且必须在拿到 key 变化的那一刻读：
    //    `wasFollowing` 在 effect 重启（= 新消息插入）时定格。
    //    不能等到布局后再判 `isFlushAtBottom`：
    //    - 用户在历史区恰好停在 item 边界时，最底部可见 item 的 offset
    //      也是 0 → 旧判据会把它误判成「插入瞬态」，从历史区硬拽回底
    //      （v0.0.54 用户反馈「未触底也会自动往下滚」的来源之一）；
    //    - 反过来，真在底部时新 item 插入的瞬间 gap 会变成负的
    //      （新气泡落在视口下沿之外），位置驱动那一路会先一步 pause——
    //      布局后再读 following 就会错过这次回底。
    //    所以：插入前的跟随态才是「用户本来在不在底部」的权威判据。
    LaunchedEffect(latestItemKey) {
        if (latestItemKey == null) return@LaunchedEffect
        val wasFollowing = coordinator.following
        snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > 0 }
        // 等一帧：确保新消息已经进布局（index 0 已是最新那条），
        // 否则 animateScrollToItem(0) 会滚到「上一条」上。
        withFrameNanos { }
        // v0.0.134（用户：「生成的时候手势还是定不住会往下滑动」）：
        // 手指按在屏幕上时新消息到达，不能 animateScrollToItem 强拉回底——
        // 那会拖着用户的手指跑。按住 = 暂停，松手后由位置驱动恢复。
        if (draggedNow || coordinator.pointerDown || coordinator.programmaticScroll || !wasFollowing) {
            return@LaunchedEffect
        }
        coordinator.programmaticScroll = true
        try {
            state.animateScrollToItem(0)
        } finally {
            coordinator.programmaticScroll = false
        }
    }

    // ③b 用户主动发送 → **无条件**回到底部并恢复跟随。
    //
    //    旧实现只在「本来就在底部」时才跟随新消息；用户翻到历史里再发消息，
    //    回复在底部生长，他却停在半空——本次需求明确要求：下一次发送必须
    //    回到最新。这里不看手势、不看位置，也不等布局：点击当帧先滚一次，
    //    新消息插入后 path ③ 会接着把最终位置钉住。
    LaunchedEffect(sendEpoch) {
        if (sendEpoch <= 0L) return@LaunchedEffect
        // 发送是用户明确「我要看最新」：除了滚到底，还要把跟随锁打开——
        // 插入过渡帧/键盘 inset 的任何抖动都不许把刚恢复的跟随打回去。
        // 只有用户再次触摸列表时锁才会释放（见 onPointerDown）。
        coordinator.lockFollow()
        coordinator.programmaticScroll = true
        try {
            withFrameNanos { }
            if (state.layoutInfo.totalItemsCount > 0) state.scrollToItem(0)
        } finally {
            coordinator.programmaticScroll = false
        }
    }

    // ③c 键盘弹出/收起、旋转、分屏：视口尺寸一变，贴底状态就可能失准。
    //    只要仍在跟随，就重新钉到最新一条；用户已经翻到历史里时不打扰。
    LaunchedEffect(state) {
        var lastViewport = state.layoutInfo.viewportSize
        snapshotFlow { state.layoutInfo.viewportSize }.collect { size ->
            if (size != lastViewport) {
                lastViewport = size
                if (coordinator.following) {
                    withFrameNanos { }
                    if (state.layoutInfo.totalItemsCount > 0) state.scrollToItem(0)
                }
            }
        }
    }

    // ④ 非跟随期间的**滚动锚定**：流式内容变长时视口保持视觉静止。
    //
    //    ## 为什么需要它
    //
    //    反向布局的滚动位置 =「第一个可见 item + 它在布局里的偏移」，
    //    而布局坐标是从**最新一条**开始往下数的。最新一条每长高 Δ，
    //    它上面所有历史 item 的布局坐标都 +Δ，屏幕位置整体上移 Δ——
    //    用户正在读的段落被强行往上拽。用户反馈「没触底也在自动
    //    往下滚」的正是这个（v0.0.54）。
    //
    //    ## 为什么用「最顶部可见 item」当锚点（并把滚动量一起量进来）
    //
    //    按仓库实测语义（见 [newestGapOf] 注释）：
    //        offset = 该 item 的布局起点 - 滚动量
    //    两个分量都会动，只看 offset 就会把「内容长高」和「有人滚了一下」
    //    混成一个数：
    //    - 内容长高 Δ（最新一条长高 / 插入新消息）→ 布局起点 +Δ → offset +Δ；
    //    - 任何滚动（用户手势、或折叠块那条链的程序化补偿）→ 滚动量变、offset
    //      反向变等量。
    //    于是「offset 变正」并不可靠：思考块收起时折叠块自己往上补的那一下，
    //    在 offset 上看起来**和长高一模一样**——锚定要么把它当成增长再补一次
    //    （2Δ，按钮反而从手指底下掉出去），要么把折叠块的补偿原样抵消。
    //    所以判据改成**布局坐标**的增量：
    //        (offset 增量) + (滚动量增量)
    //    这才是「内容真长出来多少」——纯滚动的两个分量严格等量抵消，恒为 0，
    //    锚定就不插手（谁滚的就归谁，见 ChatMessageList 里那道归属闸）。
    //    再叠一层 `isScrollInProgress == false`（列表静止）兜底：
    //    用户手势 / 惯性滑动期间一律不插手，绝不跟手指打架。
    //
    //    选最顶部可见 item 而不是最新一条：用户翻进历史区后最新一条
    //    早已不可见，拿它当锚点根本观察不到增长（v0.0.54 第一版补偿
    //    就是这个漏洞——只覆盖「最新一条还可见」的情况）。
    //    最顶部可见 item 是用户正在读的那条，它在不在视口里都能反映
    //    上方内容的变化，两种情况一套逻辑全覆盖。
    //
    //    补偿量 = 布局坐标增量，方向是 `scrollBy(+Δ)`：把长出来的部分
    //    吃进滚动量里，锚点屏幕位置纹丝不动。
    //
    //    ## 为什么「刚静止的首帧只重取基线」
    //
    //    用户向下 fling（朝最新消息去）但停在半路时，offset 同样会变大
    //    ——滚动量减少了。若不区分，补偿会把这个 offset 增量当成内容增长，
    //    反向 scrollBy 把用户刚滑到的位置又推回去，等于跟惯性滑动打架。
    //    所以凡是「上一帧还在动」的静止首帧，一律只重取基线不补偿：
    //    手势的结果优先，内容增长的补偿从下一个静止帧开始。
    //
    //    ## 判定逻辑不放在这里
    //
    //    上面这几条规则是「渲染/解析链路的策略」，按仓库文化必须能被单测
    //    断言。所以逐帧判定整段抽成了 [scrollAnchorDecision]：effect 只负责
    //    把一帧的观察结果喂进去、再按返回值决定要不要 scrollBy。所有分支
    //    顺序、基线何时更新、补偿量怎么算，都在那个纯函数里，
    //    由 ScrollAnchorLogicTest 钉住。改这里之前先看那个测试。
    LaunchedEffect(state, coordinator) {
        // anchorKey / anchorOffset / anchorScroll / wasScrolling 的当前值。
        // effect 重启时重置（原实现就是几个局部 var，同一个 LaunchedEffect 的生命周期）。
        var baseline = ScrollAnchorBaseline()
        snapshotFlow {
            // 视口为空时 topMost 为 null：key 传 null 让纯函数走「无从锚定」
            // 那一支（offset 用 0 占位，那一支根本不读它）。
            val info = state.layoutInfo
            val topMost = info.visibleItemsInfo.lastOrNull()
            AnchorFrame(
                key = topMost?.key,
                offset = topMost?.offset ?: 0,
                // 滚动量必须与 offset 同帧取：两者相加才是布局坐标，
                // 分开取会把「某一帧的滚动」记到别帧的增长上。
                scroll = state.firstVisibleItemScrollOffset,
                scrolling = state.isScrollInProgress,
                awayFromBottom = !isFlushAtBottom(info)
            )
        }.collect { frame ->
            val outcome = scrollAnchorDecision(
                frameKey = frame.key,
                frameOffset = frame.offset,
                frameScroll = frame.scroll,
                scrolling = frame.scrolling,
                dragged = draggedNow,
                // v0.0.134：按住不动（非拖动）也要传进去——流式内容变长时
                // 锚定补偿得顶上，否则用户正在读的段落被顶走（「定不住」）。
                thinkingToggleWindow = coordinator.thinkingToggleWindow,
                pointerDown = coordinator.pointerDown,
                programmaticScroll = coordinator.programmaticScroll,
                following = coordinator.following,
                awayFromBottom = frame.awayFromBottom,
                baseline = baseline
            )
            baseline = outcome.baseline
            // 只有「内容真长出东西来」才补偿；其余位移（用户翻页 /
            // 折叠块那条链的程序化补偿）都归各自的主人（判据在纯函数里）。
            if (outcome.compensatePx > 0) {
                state.scrollBy(outcome.compensatePx.toFloat())
            }
        }
    }

    return coordinator
}

/**
 * path ④ 每帧的观察结果（原来是个 `Triple`，v0.0.56 加了 [awayFromBottom]，
 * 量「布局坐标」后又加了 [scroll]）。
 *
 * 之所以从 Triple 换成数据类：多加一个字段就得写成 `Triple(Triple(a, b), c)`
 * 或者把布尔塞进偏移里，两者都比命名字段难读。而 snapshotFlow 的去重依赖
 * `equals`，数据类自动生成，行为与 Triple 一致。
 */
private data class AnchorFrame(
    val key: Any?,
    val offset: Int,
    /**
     * 同一帧的滚动量（`firstVisibleItemScrollOffset`）。
     *
     * 必须和 [offset] 同帧取：`offset + scroll` 才是锚点的**布局坐标**，
     * 而布局坐标的增量才是「内容长出来多少」。分开取会把别帧的滚动
     * 算进这一帧的增长里。
     */
    val scroll: Int,
    val scrolling: Boolean,
    /** 最底部可见 item 是否**不**贴底（见 [scrollAnchorDecision] 的对应参数）。 */
    val awayFromBottom: Boolean
)

/**
 * 滚动锚定判定的**基线**：上一帧留下的锚点状态。
 *
 * 与 effect 里原来的几个局部变量一一对应：
 * - [anchorKey] ← `anchorKey`（锚点 item 的 key；`null` = 还没取过基线）；
 * - [anchorOffset] ← `anchorOffset`（取基线那一帧该 item 的 offset）；
 * - [anchorScroll] ← `anchorScroll`（同一帧的滚动量）；
 * - [wasScrolling] ← `wasScrolling`（上一帧是否还在滚动）。
 *
 * 之所以做成不可变数据类而不是让 effect 继续持有几个 `var`：
 * 判定函数要能在没有 Compose 的情况下被单测驱动——每帧「喂当前状态、
 * 拿回新状态」就能把整条时序跑完。
 */
internal data class ScrollAnchorBaseline(
    val anchorKey: Any? = null,
    val anchorOffset: Int = 0,
    /**
     * 取基线那一帧的滚动量。
     *
     * 判「内容长高」用的是布局坐标 `offset + scroll`：两帧相减时，
     * 纯滚动（用户翻页、或折叠块那一下程序化补偿）的两个分量等量抵消、
     * 结果为 0——锚定因此不会把它误读成增长。默认 0 让
     * 「只喂 offset」的老用例保持原义（滚动量全程不变时，
     * 布局坐标增量 ≡ offset 增量）。
     */
    val anchorScroll: Int = 0,
    val wasScrolling: Boolean = false
)

/**
 * [scrollAnchorDecision] 的单帧结论。
 *
 * @param baseline 要写回 effect 的新基线（已按本帧结论更新）；
 * @param compensatePx 本帧应补偿的像素数，`<= 0` 表示不补偿。
 *   这个值就是布局坐标增量 `(offset 增量) + (滚动量增量)` 里为正的那一支，
 *   Compose 侧直接 `scrollBy(compensatePx.toFloat())`。
 */
internal data class ScrollAnchorOutcome(
    val baseline: ScrollAnchorBaseline,
    val compensatePx: Int
)

/**
 * 流式增长期的**滚动锚定**判定（v0.0.54）。纯函数：不碰 Compose / Android，
 * 输入只有基本类型与 item key，可在 JVM 上直接单测。
 *
 * ## 它回答的问题
 *
 * 「这一帧，视口该不该被 scrollBy 拽一下？拽多少？」
 *
 * ## 与 effect 局部变量的对应关系
 *
 * | 参数 | 来源 |
 * |---|---|
 * | [frameKey] / [frameOffset] | 最顶部可见 item 的 `key` / `offset` |
 * | [frameScroll] | 同一帧的 `state.firstVisibleItemScrollOffset` |
 * | [scrolling] | `state.isScrollInProgress` |
 * | [dragged] | `collectIsDraggedAsState()`（经 rememberUpdatedState 取实时值） |
 * | [programmaticScroll] | `coordinator.programmaticScroll` |
 * | [following] | `coordinator.following` |
 * | [awayFromBottom] | 最底部可见 item 是否**不**贴底（`!isFlushAtBottom`） |
 * | [baseline] | 上一帧的 [ScrollAnchorBaseline] |
 *
 * ## 分支顺序即优先级，与原实现逐行同构
 *
 * 0. **视口为空**（[frameKey] 为 null）→ 无从锚定：不补偿，且**不动基线**
 *    （连 `wasScrolling` 都不动，与原来 `if (info == null) return@collect`
 *    在一切之前返回一致）；
 * 1. **正在滚动** → 只把 `wasScrolling` 置 true，不重取基线也不补偿。
 *    手势 / 惯性 / 自己的回底动画期间一律不插手；
 * 2. **刚静止的首帧**（`wasScrolling`）→ 清标志、重取基线、不补偿。
 *    向下 fling 停在半路时 offset 也会变大，那是滚动量减少造成的，
 *    不是内容增长——不区分就会跟惯性滑动打架；
 * 3. **手指按着 / 回底动画中** → 不插手，且**不重取基线**（基线维持按住前
 *    那一刻，松手后的静止帧会重新取）；
 * 4. **贴底**（[following] 或 `!awayFromBottom`）→ 内容上推就是「跟随」本身，
 *    不干扰；但仍重取基线，这样退出跟随态后的第一帧就有新鲜基线可比；
 * 5. **锚点 key 变了** → 重取基线，不当成增长（滑着换了一条 / 列表结构变了）；
 * 6. **同 key** → `growth = (offset 增量) + (滚动量增量)`（= 布局坐标增量）；
 *    `growth <= 0` 不补偿（收缩、或有人往下滚了），`growth > 0` 才补偿。
 *
 * ## 为什么判据是「布局坐标」而不是 offset（思考折叠让路）
 *
 * `offset = 布局起点 - 滚动量`，两个分量都会动。只看 offset 时，折叠块那条链
 * 收起思考时往上补的那一下（程序化 `scrollBy`）与**内容长高**在数值上完全一样：
 * 锚定会当成增长再补一次（2Δ，折叠键反而从手指底下掉出去），或者把折叠块的
 * 补偿原样抵消。把滚动量一起量进来之后：
 * - 内容真长高 → 只有布局起点动 → `growth = Δ` → 补，锚点屏幕位置不动；
 * - 纯滚动（用户翻页 / 折叠块的程序化补偿）→ 两分量等量抵消 → `growth = 0`
 *   → 锚定彻底不插手，谁滚的就归谁补（亮灯规则在 ChatMessageList 里）。
 * 这也顺带解决了原来「`programmaticScroll` 帧不重取基线 → 解冻帧一次性补出
 * 一整段」的模糊点：回底动画是纯滚动，布局坐标不动，解冻帧算出来就是 0。
 *
 * ## 分支 4 为什么把「贴底」和「跟随态」并列（v0.0.56）
 *
 * 补偿只为一种场景存在：**用户翻进历史区后，新内容长高不要把他正在读的
 * 段落往上拽**。贴在底部时反向布局把最新一条钉在内容区底边，它长高只是
 * 向上延伸，视口里的东西一动不动——补了反而把人从底部往上推。
 *
 * 原先只靠 [following] 挡。但插入瞬态那几帧 `following` 可能被误置为
 * false（见 `rememberAutoScrollEffect` path ② 的注释），补偿于是照常执行，
 * 用户看到的就是「新消息来了不跟随，内容反而小范围往上跳一下」。
 * 所以这里按**几何事实**再挡一道：最底部可见 item 仍贴底（含插入瞬态）
 * 就一律不补偿，与跟随态是否误判无关。
 *
 * ## 模糊点（按现有实现的行为建模，未擅自修正）
 *
 * - **`dragged` 与 `programmaticScroll` 分支不更新基线**：若用户按住不动
 *   （`isScrollInProgress == false` 但 `isDragged == true`）期间内容长高，
 *   这段增长不会立刻补，而是累积到松手后的第一个静止帧一次性补足。
 *   现有实现即是如此；因为那之前必然先经过分支 2 重取基线，实际上补的是
 *   「松手落点 → 当前」的增量，不是整段按住期，行为上是自洽的。
 * - **补偿本身会改 offset**：`scrollBy(+growth)` 的同时滚动量也 +growth，
 *   两个分量等量抵消，下一帧 `growth == 0` 自然不补（由 `LazyListState`
 *   兑现，函数不负责验证）。若某平台版本 scrollBy 有阻尼/取整，两者的
 *   差额会留下 1px 级的残差，下一帧继续补——自愈，不会漂移。
 */
internal fun scrollAnchorDecision(
    frameKey: Any?,
    frameOffset: Int,
    scrolling: Boolean,
    dragged: Boolean,
    /**
     * 思考块折叠/展开窗口（v0.0.144）：窗口内锚定**一律让路**。
     *
     * 那段位移由折叠块自己按实测残差补——两个补偿者同时补会叠成 2Δ
     * （真机实测按钮被补到视口外）。放在最前面判断：这个窗口的语义就是
     * 「这次布局变化不归锚定管」。
     */
    thinkingToggleWindow: Boolean = false,
    /** 手指按在屏幕上（不含位移，v0.0.134）：与拖动同等对待。 */
    pointerDown: Boolean,
    programmaticScroll: Boolean,
    following: Boolean,
    awayFromBottom: Boolean,
    baseline: ScrollAnchorBaseline,
    /**
     * 同一帧的滚动量（`firstVisibleItemScrollOffset`）。
     *
     * 默认 0：不传就等于「滚动量全程不变」，此时布局坐标增量 ≡ offset 增量
     * ——只喂 offset 的老用例（ScrollAnchorLogicTest）语义不变。
     */
    frameScroll: Int = 0
): ScrollAnchorOutcome {
    // 视口里一条都没有（极端短列表 / 正在重建）：无从锚定。
    // 这里必须排在 `scrolling` 之前：原来 `info == null` 是在一切判断之前
    // 返回的，空视口那一帧连 wasScrolling 都不该被置起来。
    if (frameKey == null) {
        return ScrollAnchorOutcome(baseline, compensatePx = 0)
    }
    // 列表正在动（用户手势 / 惯性 / 自己的回底动画）：不插手，
    // 也不重取基线——动了之后的静止帧会重新取。
    if (scrolling) {
        return ScrollAnchorOutcome(baseline.copy(wasScrolling = true), compensatePx = 0)
    }
    // 刚停下来的第一帧：这是用户手势的落点，不是内容增长。
    if (baseline.wasScrolling) {
        return ScrollAnchorOutcome(
            baseline.copy(
                wasScrolling = false,
                anchorKey = frameKey,
                anchorOffset = frameOffset,
                anchorScroll = frameScroll
            ),
            compensatePx = 0
        )
    }
    // 手指拖动中 / 自己的回底动画进行中：不插手、也不重取基线——
    // 否则松手后的静止帧会把「按下时的位置」当基线，把手势期间攒下的
    // 增长当成该补的量，反而跟用户打架。
    if (dragged || programmaticScroll) {
        return ScrollAnchorOutcome(baseline, compensatePx = 0)
    }
    // v0.0.134（用户：「生成的时候手势还是定不住会往下滑动」）：手指**按住
    // 不动**（无位移，dragged=false）时流式内容每长一行，用户正在读的
    // 段落就被顶走一行——此前这个情形会掉进下面的 following 分支直接
    // 返回（无补偿）。按住 = 明确的「暂停」意图：绕过跟随/贴底分支，
    // 一律走锚定补偿把视口钉住；基线同步前移，漂移不积累；松手后由
    // 位置驱动恢复跟随。注意必须排在 following 分支之前。
    if (thinkingToggleWindow) {
        // 折叠块自己负责：锚定只把基线同步到当前帧，不补偿。
        return ScrollAnchorOutcome(
            baseline.copy(anchorKey = frameKey, anchorOffset = frameOffset, anchorScroll = frameScroll),
            compensatePx = 0
        )
    }
    if (pointerDown) {
        if (frameKey != baseline.anchorKey) {
            return ScrollAnchorOutcome(
                baseline.copy(anchorKey = frameKey, anchorOffset = frameOffset, anchorScroll = frameScroll),
                compensatePx = 0
            )
        }
        val growth = layoutGrowth(frameOffset, frameScroll, baseline)
        return ScrollAnchorOutcome(
            baseline.copy(anchorOffset = frameOffset, anchorScroll = frameScroll),
            compensatePx = growth
        )
    }
    // 跟随态下内容上推就是「跟随」本身，不能干扰。
    // 贴底时同理（哪怕跟随态被误置为 false）——理由见函数注释里
    // 「分支 4 为什么把贴底和跟随态并列」。
    if (following || !awayFromBottom) {
        return ScrollAnchorOutcome(
            baseline.copy(anchorKey = frameKey, anchorOffset = frameOffset, anchorScroll = frameScroll),
            compensatePx = 0
        )
    }
    if (frameKey != baseline.anchorKey) {
        // 锚点换了（滑着换了一条 / 列表结构变了）：重新取基线。
        return ScrollAnchorOutcome(
            baseline.copy(anchorKey = frameKey, anchorOffset = frameOffset, anchorScroll = frameScroll),
            compensatePx = 0
        )
    }
    val growth = layoutGrowth(frameOffset, frameScroll, baseline)
    // 只有「内容真长出东西来」才补偿；收缩、以及有人往下滚了都不补
    // （那正是用户/折叠块要的方向）。
    return ScrollAnchorOutcome(
        baseline.copy(anchorOffset = frameOffset, anchorScroll = frameScroll),
        compensatePx = growth
    )
}

/**
 * 锚点这一帧的**布局坐标增量**：`(offset 增量) + (滚动量增量)`（纯函数，可单测）。
 *
 * ## 为什么不是直接比 offset
 *
 * 本仓实测语义是 `offset = 布局起点 - 滚动量`（见 [newestGapOf]），所以
 * offset 的增量混进了两种完全不同的东西：
 * - 内容长高 Δ → 布局起点 +Δ → offset +Δ；
 * - 任何滚动 d（用户翻页、或折叠块收起时那次程序化补偿）→ 滚动量 +d、
 *   offset 反向 -d。
 * 两者在 offset 上长得一模一样。把滚动量加回来就只剩下布局起点：
 * 纯滚动两项严格抵消、恒为 0——**程序化补偿永远不会被当成内容长高**。
 */
internal fun layoutGrowth(frameOffset: Int, frameScroll: Int, baseline: ScrollAnchorBaseline): Int =
    (frameOffset - baseline.anchorOffset) + (frameScroll - baseline.anchorScroll)

/**
 * 最新一条消息（index 0）底边与「内容区底边」的间隙（px）。纯函数，可单测。
 *
 * ## 语义来自 Paparazzi 实测（Pixel5 / 8dp 竖向内边距 / 50dp item）
 *
 * - 反向布局下 `contentPadding` **不镜像**：`beforeContentPadding` 在顶部、
 *   `afterContentPadding` 在底部；`viewportEndOffset` = 屏高 - afterPadding，
 *   即内容区底边；
 * - `LazyListItemInfo.offset` = 内容区底边 - item 底边屏幕坐标。贴底时
 *   item 0 的 offset = 0；用户把它往下滚出 d px（看历史）时 offset = -d。
 *
 * 所以间隙就是 offset 本身，**不需要**再折 `afterContentPadding`——
 * 旧版按正序布局的公式折了一次，贴底时算出 ≈ 视口高，是 T1 回归的根因。
 *
 * 列表为空视为贴底（0）；index 0 不在可见集里返回 null（必然不在底部）。
 */
internal fun newestGapOf(info: LazyListLayoutInfo): Int? {
    if (info.totalItemsCount == 0) return 0
    val newest = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return null
    return newest.offset
}

/**
 * 最新一条消息（index 0）的 key；不在可见集返回 null。
 *
 * 供位置驱动区分「插入瞬态」与「用户翻到 item 边界」用——两者几何上不可区分，
 * 只能靠「贴底的那条是不是上一个最新一条」来分辨。见
 * [rememberAutoScrollEffect] 里 path ② 的注释。
 */
internal fun newestKeyOf(info: LazyListLayoutInfo): Any? =
    info.visibleItemsInfo.firstOrNull { it.index == 0 }?.key

/**
 * `gap == null`（最新一条不在可见集）时，这一帧是不是**插入瞬态**。
 *
 * ## 为什么不能只看 `bottomMostFlush`
 *
 * 插入瞬态与「用户在历史区恰好停在 item 边界」在几何上完全一样：
 * 都是最底部可见 item 的 offset = 0。只凭几何判定，就会把后一种当成前一种，
 * 让 `following` 一直保持 true——下一条新消息到达时把人从历史区拽回底部
 * （用户反馈「没有触底仍然会跟随」）。
 *
 * ## 判别式
 *
 * 插入瞬态下，贴底的那条正是**上一个最新一条**（它被新消息挤成了 index 1），
 * 所以 `bottomMostKey == lastNewestKey`；用户翻过去之后，贴底的是更上面的某条，
 * key 必然不同。
 *
 * @param bottomMostKey 最底部可见 item 的 key（视口为空时为 null）；
 * @param bottomMostFlush 最底部可见 item 是否贴底，见 [isFlushAtBottom]；
 * @param lastNewestKey 最近一个确实看见过的最新一条的 key（从没见过为 null）。
 */
internal fun isInsertionTransient(
    bottomMostKey: Any?,
    bottomMostFlush: Boolean,
    lastNewestKey: Any?
): Boolean = bottomMostFlush && bottomMostKey != null && bottomMostKey == lastNewestKey

/**
 * 「新消息已经作为 index 0 进入布局，但还在视口下方」的插入瞬态。
 *
 * 与 [isInsertionTransient] 的 `gap == null` 版本互补：新 item 偶尔会以
 * `offset < 0` 的形态出现在 `visibleItemsInfo` 里（真机日志实测 -148），
 * 此时 [newestGapOf] 返回负值而不是 null，不能落进 null 分支。
 * 判据必须同时满足：
 * - index 0 是**新**的一条（key 与上一个最新不同）；
 * - index 1 仍是**上一个**最新一条，且 offset = 0（贴底未动）；
 * - index 0 的 offset < 0（还在视口下方）。
 *
 * 用户主动上滑时，index 1 的 offset 会变大（被顶上去），不会保持 0，
 * 因此不会误判成插入瞬态。
 */
internal fun isVisibleNewestInsertionTransient(
    info: LazyListLayoutInfo,
    newestKey: Any?,
    previousNewestKey: Any?
): Boolean {
    if (newestKey == null || previousNewestKey == null || newestKey == previousNewestKey) return false
    val newest = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return false
    val second = info.visibleItemsInfo.firstOrNull { it.index == 1 } ?: return false
    return newest.offset < 0 && second.offset == 0 && second.key == previousNewestKey
}

/**
 * 最底部可见 item 是否仍**贴在视口底边**。
 *
 * ## 为什么要单独判这一条
 *
 * 反向列表插入一条新消息时，列表内容整体下移：
 * 新消息落在 index 0（视口下方），原来的最底部可见 item 仍然紧贴视口底边，
 * 但 `newestGapOf` 此时返回 null（index 0 还没进视口）。
 *
 * 用它区分两种「index 0 不在视口」：
 * - 最底部可见 item 仍贴底 → 这是**插入瞬态**，应当继续跟随；
 * - 最底部可见 item 被切掉一截 → 用户已经离开底部，不该再跟随。
 *
 * 带宽取 2px（不是 dp）：贴底时 offset 精确为 0；用户哪怕上滑 3px
 * 也会让 offset 明显变负 → 判为「不在底部」，不会被莫名拽回底部。
 */
internal fun isFlushAtBottom(
    info: LazyListLayoutInfo,
    tolerancePx: Int = FLUSH_TOLERANCE_PX
): Boolean {
    val bottomMost = info.visibleItemsInfo.firstOrNull() ?: return false
    return bottomMost.offset in -tolerancePx..0
}

/** 贴底判定的紧带宽（px）：极窄，用户轻微上滑即判「不在底部」。 */
private const val FLUSH_TOLERANCE_PX = 2

/** 上滑离开底部超过这个距离立即判「不在底部」（2–4dp 取中，响应优先）。 */
private val LEAVE_TOLERANCE_DP = 3.dp

/** 恢复跟随要求的贴底精度：|gap| <= 该值且连续两帧。 */
private val RESUME_TOLERANCE_DP = 2.dp
