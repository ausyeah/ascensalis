# 架构与功能设计决策 (Architecture & Feature Decisions)

## 番茄钟统计页的「今天」改为经状态注入 (2027-01-01)

### 背景与痛点
统计页的近 7 天柱状图带**星期标签**，标签按「今天」倒推 6 天得出；单日卡还有
「后一天」翻页边界和选中柱的「M月d日」读数。以前这三处各自调 `LocalDate.now()`：

1. **同一次渲染里三处各取一次日期**——跨零点会算出三个不同的「今天」，
    柱子的星期与读数日期对不上。
2. **视觉回归长期是红的**：Paparazzi 基准图烤的是**运行当天**的星期，
    于是 `verifyPaparazziDebug` **每过一天就必然失败一次**。
    这条红项和功能改动毫无关系，却会掩盖真正的视觉回归，也逼着人反复重录基准图。

### 决策内容
1. **「今天」由快照带出来**：`PomodoroStats.Snapshot` 新增 `today` 字段，
    在 `snapshot()` 里写入当天的 `yyyy-MM-dd`。
2. **状态透传到 UI**：`PomodoroUiState` 新增 `today`，ViewModel 用
    `today = snapshot.today` 注入；`PomodoroStatsTab` 的三处日期判断
    （星期标签、单日翻页边界、选中读数）全部改读 `state.today`，
    整个文件不再出现 `LocalDate.now()`。
3. **基准图用固定日期**：`UiScreenshotTest` 用常量 `POMODORO_STATS_FIXED_TODAY`
    （`2026-12-31`）而不是当天，番茄钟与词书两处打卡数据都用它生成，
    基准图从此永久稳定、且与已入库的 golden 逐像素一致，**不需要重录**。

### 影响面
`PomodoroStats`（Snapshot + today 字段）、`PomodoroViewModel`（UiState + 注入）、
`PomodoroStatsTab`（Last7Bars 增 today 参数、三处日期改读状态）、
`UiScreenshotTest`（固定日期常量）。契约测试 `PomodoroStatsTodaySourceTest`（4 例）
钉死「统计页 UI 不得直接取系统日期」与「基准图必须用固定日期」。

## 历史对话抽屉宽度取屏幕的 2/3 (2027-01-01)

### 背景与痛点
历史对话用 `ModalNavigationDrawer` 挂在对话页上，一直沿用 Material3 `ModalDrawerSheet`
的默认 360dp 宽。在 400dp 宽的手机上，360dp 只剩 40dp 的底层内容可见，抽屉看上去
「吃满整屏」，既不像抽屉也看不出它盖在对话之上。

### 决策内容
1. **宽度按实际屏宽算 2/3**：`chatDrawerWidthDp(screenWidthDp) = screenWidthDp * 2 / 3`，
   用 `LocalConfiguration.current.screenWidthDp` 取值，横竖屏/分屏切换自动跟随，
   不再依赖任何固定 dp 值。
2. **右侧必须留出约 1/3**：抽屉是「覆盖在对话之上」而不是「整页切换」，
   留出的那条对话区与遮罩是抽屉语义的视觉证据。
3. **取整方向固定向下**：用整数截断而非四舍五入，保证任何屏宽下右侧都至少留出 1/3，
   不会出现窄屏上抽屉反而更满的情况。

### 影响面
`ChatScreen` 新增 `chatDrawerWidthDp()` 纯函数并给 `ModalDrawerSheet` 显式 modifier；
契约测试 `ChatDrawerWidthTest`（3 例）守住 2/3 口径与「不再吃 Material 默认宽度」。

## 临时对话的退出落点定为「进入前的那条普通会话」 (2027-01-01)

### 背景与痛点
旧版顶栏的临时对话按钮只会「再开一条临时会话」，进了临时对话就没有出口：
用户反馈「进入临时对话就不能恢复正常功能」。更糟的是退出会话时统一 `popToHome()`，
直接把人甩回首页，想回刚才那条普通会话只能自己重新找。

### 决策内容
1. **同一入口按状态切换**：`temporaryChatToggleAction(isTemporary)` 纯函数决定
   `ENTER` / `EXIT`；普通会话点它进入临时对话，临时对话里再点它（或点横幅上的
   「退出临时对话」文字按钮）就退出。图标沿用虚线对话气泡，只换无障碍说明。
2. **退出落点是「进入临时对话之前的那条普通会话」**：`returnToNormalChatFromTemporary()`
   读返回栈的上一条入口，判定它是普通会话（`sessionById(id)?.temporary == false`）就
   `popBackStack()` 回去——那条会话的消息与界面状态原样保留，普通对话能力完全恢复。
3. **栈里没有普通会话时开一条普通自由会话**，而不是把用户困在临时模式或甩回首页；
   临时会话本身按原口径归档（空会话直接丢弃）。

### 影响面
`ChatScreen` 新增 `TemporaryChatToggleAction` / `temporaryChatToggleAction()`，
`TemporaryChatBanner` 增加常驻的「退出临时对话」文字按钮；
`MistakeBookNavHost` 新增 `returnToNormalChatFromTemporary()` 与 `onExitTemporaryConversation`
回调；`strings.xml` 新增 `chat_temporary_exit`。契约测试 `ChatTemporaryToggleTest`（4 例）守住这些约束。

## 词书切换入口归属「学习统计」页 (2026-12-31)

### 背景与痛点
词书切换、选词范围、导入词书三个入口原先散在两处：背单词页顶部的「词书：X / 范围：Y」信息条，
以及设置页「学习」分组里的「当前词书」一行。两处各有实现（设置页还有一份自己的 `switchWordbook`），
用户要在两个语义完全不同的页面里找同一个操作，设置页那一行还分不清「背哪本书」算学习参数还是应用设置。

### 决策内容
1. **入口统一收进「学习统计」页**：页面顶部新增一张入口卡片，上半是「当前词书 / 切换词书 ›」，
   下半是「选词范围 / 设置范围 ›」并显示当前范围词数。
2. **背单词页与设置页都不再提供入口**：背单词页是高频沉浸场景，顶部信息条会挤占题目空间、
   干扰「这一题要背什么」的专注感；设置页是「填表式」页面，词书切换与「每日新词上限」
   混在一起反而更难理解。放到学习统计页后，「当前词书 + 选词范围 + 词库总览 + 打卡 + 每日目标」
   形成同一组学习侧信息，一眼可见。
3. **换词书的实现只剩一份**：删除只服务设置页的 `WordbookBookPickerDialog` 与设置页 ViewModel 里的
   `switchWordbook()`，统一走 `WordbookViewModel.switchBook`，避免两处口径打架。

### 影响面
`WordbookStatsView` 新增入口卡片；`WordbookScreen` 删除 `WordbookBookBar`，
弹层（`WordbookBookSheet` / `WordbookScopeSheet`）改由统计页回调触发；
`SettingsIntegrationSections` / `SettingsViewModel` 删除旧入口与 `switchWordbook`；
`ui/wordbook/WordbookBookSheet` 删除 `WordbookBookPickerDialog`；
`strings.xml` 随之增删 5 个 key。契约测试 `WordbookImmersiveContractTest`（6 例）守住这些约束。

## 沉浸背单词模式的字号倍率定为 1.12 (2026-12-31)

### 背景与痛点
用户要求「沉浸背单词时字体等稍微大一点点」——不是显著放大，但又要能一眼看出区别。
倍率太小等于没做，太大则长释义会被固定高度的槽裁掉第二行。

### 决策内容
1. **倍率定为 1.12**：`IMMERSIVE_FONT_SCALE = 1.12f`，题干、选项释义、词性/标签
   （`labelSmall` / `bodySmall` / `bodyMedium`）同步放大。
2. **释义槽同步放宽**：四选一释义槽 40→48dp、义项辨析释义槽 36→42dp，
   避免放大后裁行。
3. **题干最大字号同步放大**：36sp → 40.32sp，仍由实测宽度兜底等比缩放，
   保证单词绝不折行、绝不越界。

### 影响面
`WordbookStudyView` 新增 `immersiveFontScale` / `wordHeadlineMaxSp` / `scaledForImmersive`，
并放宽两处释义槽高。倍率、放大后长词仍能塞下、槽高同步三项各有单测
（`WordHeadlineSizeTest`）。

## 沉浸背单词模式时隐藏门户顶栏 (2026-12-31)

### 背景与痛点
「沉浸」意味着整屏只剩单词。但门户顶栏（错题本/背单词/番茄钟/设置）和词书页签
属于导航层，留着就不是沉浸；可一旦隐藏，用户就找不到回别的模块的路。

### 决策内容
1. **状态上报**：沉浸态由 `WordbookScreen` 通过 `onImmersiveChange` 上报给 `MainPortalScreen`，
   门户顶栏随之隐藏。
2. **横滑一起锁死**：门户与词书内两处横滑翻页在沉浸态都禁用——
   顶栏一隐藏还能滑到别的子页，用户会找不到回来的路。
3. **返回键交给内层**：`BackHandler(enabled = immersive) { immersive = false }`，
   沉浸态按返回只退沉浸、不离开页面、不退出应用；门户级的返回键在沉浸态一并禁用，
   避免两个 `BackHandler` 抢同一个按键。
4. **状态用 `rememberSaveable` + `DisposableEffect` 复位**：页面销毁时把门户顶栏恢复，
   避免离开背单词页后顶栏永久消失。

### 影响面
`MainPortalScreen` 新增 `wordbookImmersive` 状态与顶栏/翻页条件；
`WordbookScreen` 新增 `immersive` 状态、`BackHandler` 与页签/统计块的隐藏条件。

## 照片 OCR 增强功能调整为拍照页可选四档强度 (2024-10)

### 背景与痛点
原来「照片增强」是一个在设置页的 Boolean 设置 (`enhancePhotos`)，用于控制 `ImageNormalizer` 内部的灰度化和对比度增强处理。
存在的问题：
1. **隐藏过深**：属于影响拍照质量即时效果的核心控制参数，但埋在设置里，用户在拍摄当刻找不到也想不起来去调整。
2. **粒度过粗**：一刀切的开关无法适应不同光线、纸张及笔迹的情况。之前的参数映射在极暗条件下会把照片处理成“全黑”。

### 决策内容
1. **迁移开关入口至拍照页**：
   将是否开启对比度增强以及选择强度的控制放到了 `CaptureScreen` 拍照界面顶部，使用单选分段按钮 (`SingleChoiceSegmentedButtonRow`) 进行展现，使得所见即所得。选择的结果依然会即刻写入到本地配置中供其他导入流程共享。
2. **将布尔开关改造为 0-3 四档整数档位**：
   - 0 档 (关闭)：原样返回，不做增强。
   - 1 档 (轻度)：斜率 1.6，暗部底线 48。适合本身光线好、只是想稍作灰度化的照片。
   - 2 档 (标准)：斜率 4.0，暗部底线 12。为之前的原有效果（经过优化不再全黑），能够压掉大部分纸张杂色，保留主要笔迹细节。默认档位。
   - 3 档 (强力)：斜率 8.0，暗部底线 0。极端去底色，暗部直接归零（会丢失部分灰度层次），用于极暗图片或追求高反差。
3. **兼容与迁移策略 (Boolean -> Int)**：
   - 使用新键 `KEY_OCR_STRENGTH` 代替旧键。
   - 对于从老版本升级过来的用户，保留旧键 `KEY_ENHANCE_PHOTOS` 仅仅用于只读的配置合并迁移，当用户旧配置为 `false` 则映射成 0 (关闭)，当为 `true` 或为空白则映射为默认 2 (标准档)。
   - 不直接删除旧键和强设默认值，是为了防止老用户更新后设置被静默重置而引入回归。

## 裁剪涂鸦页重构与组件拆分 (2024-10)

### 背景与痛点
原来 `CropScreen.kt` 超过 1000 行，将状态持有、数学矩阵变换、手势检测、Canvas 绘制、顶栏底栏以及预览弹窗全部混杂在一起，维护难度高且容易引入回归错误。此外，旧底部工具栏层级混乱、按钮权重相同，预览弹窗无法缩放，手柄不够直观。

### 决策内容
1. **模块与职能清晰拆分**：
   - `CropScreen.kt`：顶层调度、会话与异步保存状态管理；
   - `CropOverlay.kt`：专职 Canvas 绘制与手势拖拽（手柄命中测试、双层遮罩渲染）；
   - `CropToolbar.kt`：专职顶栏与底部工具栏交互；
   - `CropRect` 与 `MaskStroke`：作为模块内部核心数据模型，可见性统一调整为 `internal`，保持不可变契约（`val` + `copy()`）。
2. **两层操作底栏与手势防丢**：
   - 上层分段按钮切换「框选/涂鸦」模式；模式切换时强制自动提交尚未完成的 `activeStroke`，防止涂鸦笔迹因切模式丢失。
   - 下层操作区强化“确认”大按钮的视觉权重，辅助操作（重置/撤销/旋转/清空）对称分布两侧。
3. **预览体验升级**：
   - 预览从尺寸受限的 AlertDialog 改为近全屏 `Dialog`（`usePlatformDefaultWidth = false`），并借助 `rememberTransformableState` 和 `graphicsLayer` 支持平滑的双指缩放与平移查看。
4. **数学红线保留**：
   - `rotateNormalized` 及其推导注释、整图像素坐标减裁剪原点的换算逻辑绝对冻结，不顺手改动。

## 涂鸦实时渲染、对话拍照与流式思考卡顿优化 (2024-10)

### 1. 涂鸦笔迹实时渲染与模式可见性
- **问题**：旧手势协程捕获闭包外部陈旧状态，导致手势拖动时点未连续累加；且 Canvas 仅绘制 `size >= 2` 的笔迹，单点轻触被完全丢弃；非涂鸦模式下隐藏笔迹导致用户误以为涂鸦未生效。
- **决策**：
  - 手势协程使用局部 `currentPoints` 收集点序列并实时回调更新 `activeStroke`，Canvas 实时渲染当前正在绘制的笔划；
  - 补充 `points.size == 1` 时绘制圆点（`drawCircle`），支持轻触涂抹；
  - 无论处于框选还是涂鸦模式，已确认的遮罩笔迹均在底层完整呈现，所见即所得。

### 2. 对话界面拍照附件复用
- **决策**：在对话输入栏附件选择弹窗（`AttachmentSourceSheet`）中增加「拍照」入口，使用系统 `ActivityResultContracts.TakePicture()` 与 `FileProvider`（`cacheDir/camera` 临时文件），拍摄完成后直接接入现有 `ChatViewModel.onAttachmentPicked(uri)` 附件流水线，零冗余复用图像压缩和多模态请求。

### 3. 流式思考 (Thinking) 降级与卡顿平滑优化
- **问题**：
  1. `complete` 流仅对正文 `deltas` 计数，思考输出阶段若有轻微网络等待易误判触发流式降级，导致重复发非流式请求卡顿数秒；
  2. 节流落库原采用增量追加导致多次嵌套 `<think>` 标签，数据污染；
  3. UI 在正文首个 token 到达时强行关闭思考块折叠动画，视觉产生突兀截断感。
- **决策**：
  - 将思考分片一并计入 `totalEmitted`，只要产生过思考或正文即永久禁止降级重发；
  - 节流落地改用全量更新（`updateAssistantContent`），统一合成 `<think>...</think>` 与正文；
  - `ThinkingBlock` 在流式生成期间保持展开状态，在整条流式输出完全结束（`!isStreaming`）时才自动收起，保障视觉平滑。

## 原生 A4 PDF 导出引擎与纯空白重做区、公式排版支持 (2024-10)

### 背景与痛点
1. **HTML 导出对新手门槛高**：之前仅保留单文件 HTML 导出，需要用户在手机浏览器中二次「分享 → 打印 → 另存为 PDF」，操作链路长、不易直观发现；
2. **答题/重做区格式诉求**：用户明确提出答题区不要任何横线或网格，只要干净的空白，便于自由书写作答，且留白高度需能动态调节；
3. **公式排版严禁乱码/破损**：LaTeX 公式排版在打印端至关重要，必须与正文字号等比对齐且支持异常降级，不能破坏源码。

### 决策内容
1. **纯原生 A4 PDF 导出引擎 ([PdfExporter.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/print/PdfExporter.kt))**：
   - 严格遵循 PRD 第 8 节和技术栈红线，使用 Android 原生 `android.graphics.pdf.PdfDocument` + `Canvas` 直接生成标准 A4（595 × 842 pt）矢量文件，不引入任何第三方依赖；
   - 保持左右边距 42 pt，可用宽度 511 pt；自动绘制带文档标题、日期的页眉及「第 N / M 页」页脚。
2. **纯空白重做区与动态留白调节**：
   - 彻底移除浅灰横线与网格线，重做区内部保持纯洁空白；
   - 留白区域高度严格绑定用户界面的 `blankHeightPt` 参数，支持动态调节排版间隙。
3. **高精度公式图文混排与源码回退机制**：
   - 批量调用 `MathRenderer.renderAll` 获取 KaTeX 渲染位图，经 `MathLayout.fit` 缩放，保证公式字母与正文文字 1:1 等大；
   - 使用 `MathLayout.lineHeightFor` 动态扩展包含高分式/上标行的行高，彻底消除图文与上下行文字重叠；
   - 独立公式（`display = true`）单独居中排版；若公式渲染遇到极端异常，自动回退为原始 LaTeX 源码文本排版，确保题目内容永远完整可读。
4. **两阶段排版切分与双格式支持**：
   - 排版器第一阶段按行安全切分、计算确切总页数 `M`，避免页底文字截断或孤题号遗留；
   - `PrintUiState` 与选项面板提供「PDF（推荐）」与「HTML」快捷切换，默认直出 PDF 并通过系统阅读器即刻预览和分享。

## 双核主页门户与纸质化背单词模块整合 (2024-10)

### 背景与诉求
用户拥有此前独立开发的《单词书》（考研 4356 词库、同根形近干扰项算法、背词/错词/检索/统计闭环），希望将其整套功能与纸质化设计风格完整搬入当前错题本 App 中。
核心诉求包括：
1. **主页双选项交互**：进入主页有「错题本」与「背单词」两个顶层选项，自由切换；
2. **纸质化设计美学**：全面引入温润暖纸（Warm Paper：暖米灰底 #F6F4EE、暖白纸卡片 #FFFEFB、靛蓝品牌色 #3B5BDB、四级掌握度色条）及护眼「深色墨砚夜读模式」（Dark Ink Paper）；
3. **纯本地化、零后端同步**：无远程云端、无账号体系，秒开且绝对私密；
4. **功能算法完整保留**：四层同词根干扰项抽取（排除同义二义性）、四选一模式、卡片翻转自测、答错 6~8 题短期重现、错词连对 3 次毕业出库、曾错本归档、熟词标记（☆）、4356 考研词全文检索与掌握度筛选、打卡与学习统计看板。

### 决策内容
1. **双核门户架构 ([MainPortalScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/portal/MainPortalScreen.kt))**：
   - 顶层设计暖纸风格双选项胶囊分段组件（`PortalSegmentedControl`），配合平滑 `Crossfade` 过渡；
   - 导航层 `Routes.HOME` 统一挂载 `MainPortalScreen`，错题本原有所有导航参数（拍照加题、裁剪、打印、AI对话、错题本筛选）100% 透传，互不破坏；
   - 错题本页设置零 WindowInsets 规避嵌套 AppBar 的间隙跳动，背单词页在顶栏提供设置入口。
2. **纸质化设计系统与深色模式 ([Color.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/theme/Color.kt), [Theme.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/theme/Theme.kt))**：
   - 注入 `PaperBgLight`、`PaperCardLight`、`PaperPrimary`、`PaperLv0~Lv3` 等经典纸质规范；
   - 扩展构建深色墨砚配色（`PaperBgDark` #19181D, `PaperCardDark` #24232C, `PaperTextPrimaryDark` #ECE9E2），通过 `isSystemInDarkTheme()` 自适应，兼顾夜晚沉浸阅读与 OLED 护眼省电。
3. **独立单机数据库设计 ([WordbookDatabase.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/data/WordbookDatabase.kt))**：
   - 不修改已有 `MistakeBookDatabase`（版本 3）旧表，避免触发复杂的 Schema 迁移指纹变更；
   - 创建独立的单机轻量 Room 库 `wordbook_local.db`（版本 1，`WordProgress` 与 `WordStudyLog` 表），彻底隔离错题本与单词书的数据生命周期与备份逻辑，安全可靠。
4. **算法高保真还原与测试解耦 ([VocabRepository.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/data/VocabRepository.kt))**：
   - 将 `vocab.json`（4356 词）与 `vocab-index.json` 作为本地内置 Assets 加载；
   - 完整还原 L1（同根同词性）-> L2（同根跨词性）-> L3（同词性）-> L4（全库兜底）四层智能干扰项生成算法，并通过 `synGroups` 严格剔除同义词，杜绝双答案逻辑缺陷；
   - 提供单元测试重载构造函数，使算法能够脱离 Android Context 在纯 JVM 单元测试中执行校验。
5. **刷题跟手节奏与深色反馈对比度重塑 ([WordbookViewModel.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookViewModel.kt), [WordbookScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookScreen.kt))**：
   - 答对即时触发 380ms 极快且跟手的自动下一题调度，消除用户反复手动点击下一题的疲劳感；答错时保留「下一题」手动推进按钮，方便从容看清错因与正解；
   - 彻底修复深色模式下作答反馈卡片误用浅底导致白字完全看不清的问题：引入深浅色自适应容器与高对比度文字体系（深色模式下正确为沉浸墨绿 `#133221` 配亮薄荷白字 `#E6FCED`，错误为暗绯红 `#381518` 配浅粉白字 `#FFE8E8`，对比度均 > 10:1）。

## 全局深色模式可配置化与动态切换 (2024-10)

### 背景与诉求
用户要求深色模式必须能够在「设置」页面自由调节，支持三档选项：
1. **跟随系统**：默认选项，随 Android 系统主题自适应切换浅色暖纸或深色墨砚；
2. **浅色模式**：强制使用温润暖纸（Warm Paper）经典浅色风格，不受系统暗色模式影响；
3. **深色模式**：强制使用墨砚夜读（Dark Ink Paper）深色护眼风格，不受系统亮色模式影响。

### 决策内容
1. **枚举定义与持久化存储 ([SettingsSnapshot.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/data/prefs/SettingsSnapshot.kt), [SettingsStore.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/data/prefs/SettingsStore.kt))**：
   - 定义 `enum class ThemeMode { SYSTEM, LIGHT, DARK }`，默认值为 `SYSTEM`；
   - 通过 DataStore Preferences 键 `theme_mode` 持久化字符串（`"system"`, `"light"`, `"dark"`），保证重启后状态长久保持；
   - `SettingsStore` 暴露 `suspend fun setThemeMode(mode: ThemeMode)` 与响应式快照。
2. **Activity 级响应式主题绑定 ([MainActivity.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/MainActivity.kt))**：
   - 在 `MainActivity.setContent` 中以 Compose 状态收集 `settingsStore.settings`；
   - 动态计算 `isDark = when (settings.themeMode) { SYSTEM -> isSystemInDarkTheme(), LIGHT -> false, DARK -> true }`；
   - 注入 `MistakeBookTheme(darkTheme = isDark)`，在用户切换设置项时实现毫秒级即时全局重绘生效，无需重启应用；
   - 状态栏图标明暗通过 `WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme` 实时自适应同步。
3. **全局深暗态环境透传 ([Theme.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/theme/Theme.kt), [WordbookScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookScreen.kt))**：
   - 在 `MistakeBookTheme` 中提供 `LocalDarkTheme = compositionLocalOf { false }`；
   - 将《单词书》模块中直接调用 `isSystemInDarkTheme()` 的局部组件全量迁移至 `LocalDarkTheme.current`，保证无论系统处于何种模式，只要在应用设置中强制选择浅色或深色，《单词书》词库卡片与反馈色条均同频即时响应。
4. **设置界面现代卡片式交互 ([SettingsSections.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/settings/SettingsSections.kt), [SettingsScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/settings/SettingsScreen.kt))**：
   - 在设置页中提供「外观与主题」专属配置卡片；
   - 采用 3 个并排的现代化微交互选择卡片（`ThemeOptionCard`），配备 `BrightnessAuto`、`LightMode`、`DarkMode` 专属矢量图标与主色加粗选中高亮轮廓；
   - 底部动态附注当前主题档位的说明文案，指引明确。

## 单词刷题防连续重现与错词复习权重优化 (2024-10)

### 背景与痛点
用户反馈：“一个单词错了就会连着出现三次，权重太重了”。
经代码溯源定位：
1. **连续出现成因**：原先答错单词被直接写入 `isWrongBook = true`，而选题算法在无冷却机制下以 70% 极高概率从错题本随机抽取。当错词较少（如仅 1~2 词）时，该错词在接下来的每一道题有 70% 概率被立刻抽中，导致做错后下一题立刻再次出现；
2. **连现三次成因**：原规则硬编码了 `newReps >= 3`（必须连续做对 3 次才能毕业移出错词本），配合 70% 抽取率，造成该词几乎必然在做错后连续霸屏 3 题；
3. **延迟队列脱节**：答错时虽向 `deferQueue` 推送了 +6 题的延迟重现项，但通用的错题本随机抽取未过滤该队列，导致刚做错的词被立即提前抽出，随后在 +6 题时再次被抛出，造成严重过度练习疲劳。

### 决策内容
1. **最近出题防连续滑动窗口 (Cooldown Buffer, [WordbookViewModel.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookViewModel.kt))**：
   - 引入容量为 8 题的 `recentWords: ArrayDeque<String>` 冷却滑动窗口；
   - 无论是新词还是错词，一旦答题完毕立即入窗保护，8 题内物理禁止再次抽取（彻底杜绝下一题连续做同一道词）；
2. **大幅降低错词复习权重**：
   - 将错词本随机抽取概率由原先霸占主线的 70% 调降为 20%（温和穿插复习，80% 留给新词推进主线）；
   - 错词抽取候选池中必须严格排除正在 `recentWords` 冷却中以及已在 `deferQueue` 排队等待重现的词，两套队列完全解耦协同；
3. **错词复习过关门槛轻量化**：
   - 将移出错词本的条件由生硬的 `newReps >= 3` 优化为 `newReps >= 1`；
   - 答错进入错词本并在 8 题后安排 1 次间隔强化；当它以间隔复习形式出现并被用户正确作答时，说明已强化记忆，立刻从活跃错词本毕业（同时长期保留在「曾错词」归档及学习历史中），大幅减轻刷题挫败感。

## 主门户与背单词页面左右手势滑动切换支持 (2024-10)

### 背景与痛点
用户反馈：“左右滑动不能切换页面”。
经排查：
1. **主门户静态切换**：原 `MainPortalScreen` 仅使用 `Crossfade` 和顶部单选分段胶囊控制页面可见性，未挂载手势监听，在「错题本」与「背单词」之间左右划动无法触发任何翻页响应；
2. **单词书内部静态切换**：原 `WordbookScreen` 使用 `Box` + `when (state.currentTab)` 根据选中状态显示对应的 4 个功能模块（学习刷题、错题本、词库检索、学习统计），用户同样无法通过左右滑动手势在各 Tab 间穿梭。

### 决策内容
1. **全链路迁移至 Compose Foundation `HorizontalPager` ([MainPortalScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/portal/MainPortalScreen.kt), [WordbookScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookScreen.kt))**：
   - 顶层 `MainPortalScreen` 引入 `HorizontalPager(state = pagerState)`（2 页：错题本与背单词）；
   - 单词书内部 `WordbookScreen` 同样引入 `HorizontalPager(state = pagerState)`（4 页：学习刷题、错题本、词库检索、学习统计）；
2. **标签指示器与滑动手势双向严格同步**：
   - 点击标签胶囊/Tab 时：触发协程执行 `pagerState.animateScrollToPage(index)`，享受丝滑位移动画；
   - 用户屏幕手势划动时：通过 `LaunchedEffect(pagerState.currentPage)` 监听页码变更，实时通知 ViewModel 更新当前业务状态，保证顶部高亮胶囊与下划线游标毫秒级与手势同步；
3. **利用 Nested Scroll 实现自然的分层滑动冒泡**：
   - Compose 的 `HorizontalPager` 原生支持嵌套滚动（NestedScrollConnection）。当用户在《单词书》首页（学习刷题）向右滑至边缘时，滑动事件自动冒泡至外层 `MainPortalScreen`，自然顺滑地切回「错题本」页面；而在单词书各子页面之间滑动则在内层切换，符合现代移动端手势交互直觉。

## 单词书「义项辨析」模式实现与熟词僻义算法 (2024-10)

### 背景与痛点
用户指出：“我记得是有义项辨析的啊……”。
对比原单词书 Web 端实现，原有学习系统包含三大核心刷题模式：
1. **常规四选一（quiz）**：题干给英文单词，选项给多义项拼接释义；
2. **卡片自测（card）**：正面单字，翻面呈现全释义并由用户四档打分；
3. **义项辨析（sense）**：题干给**特写单一义项**（如 `vt. 寄往；致辞`），选项为 4 个英文单词。

常规四选一存在明显的学习假阳性（False Positive）漏洞：
- 选项释义是「n. 地址；vt. 寄往；致辞」这种完整拼接串，只要认出第一个最常见的义项（address = 地址）就能猜中判对；
- 导致考研英语最关键的“熟词僻义”根本未被真正掌握，却被算法误标记为已掌握。

### 决策内容
1. **出题方向与唯一正解硬约束 ([VocabRepository.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/data/VocabRepository.kt))**：
   - 方向反转：题干展现单一特定义项，选项为英文单词（反向出题无法从多个中文释义间取巧）；
   - **硬约束（绝无双正确答案）**：通过 `splitSenses(meaning)` 拆分多义项并经 `normSense` 剔除标点空格进行归一化；在为目标词挑选 3 个干扰项时，严格排除释义中也包含该题干义项的任何词汇，同时排除同义组词，确保答案物理唯一。
2. **多义词池与调度过滤协同 ([WordbookViewModel.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookViewModel.kt))**：
   - 题库池锁定：从内置 4356 词中精确筛选出包含 2 个及以上义项的 1951 个高频多义词（占比 44.8%）；
   - 在「义项辨析」模式下，选题逻辑（冷却窗口、错词复习、未掌握新词）自动追加多义词判定；
   - 答对继续触发紧凑的 380ms 自动切题；答错直接计入错词本与 8 题短期重现队列。
3. **沉浸式纸质卡片与反馈排版 ([WordbookScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookScreen.kt))**：
   - 顶部提供「四选一模式 / 卡片自测 / 义项辨析」三联单选分段胶囊；
   - 题干卡片附带专属 `🏷️ 义项辨析 · 熟词僻义自测` 书签标志与指导提示；
   - 选项卡片主文案为大号衬线英文单词，作答后即时展开该选项对应的中文释义，供学习者迅速对比混淆项；
   - 答错时提供高对比度自适应警示卡片，详尽列出 `正确答案：word（完整释义）` 与「下一题」推进按钮。

## 签名一致性与 UI 视觉层级高级审美升级 (2024-10)

### 背景与痛点
1. **覆盖安装报「签名不一致」**：GitHub Actions 运行在干净容器中，若未配置 release keystore，每次 build 自动生成随机 `debug.keystore`，导致打出的 APK 每次签名指纹 SHA-256 均不相同，Android 系统校验时判定为非法覆盖安装而拒绝更新；
2. **顶栏多层堆叠冗余**：错题本页面原先同时渲染了 `MainPortalScreen` 顶栏与 `HomeScreen` 内置 `TopAppBar`，导致上下两层顶栏强行堆叠，视觉逼仄拥挤；
3. **视觉高级感不足**：单词书统计和卡片线条较粗糙生硬，缺乏呼吸感与高级纸质书质感。

### 决策内容
1. **固化 Debug 签名密钥 ([app/build.gradle.kts](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/build.gradle.kts))**：
   - 将稳定的 `signing/debug.keystore` 纳入仓库，并在 Gradle `signingConfigs.getByName("debug")` 中显式绑定；无论 CI 容器如何重建，产出的 APK 签名证书完全恒定一致，用户手机可无缝直接覆盖升级。
2. **消除双顶栏并统一操作架构 ([MainPortalScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/portal/MainPortalScreen.kt), [HomeScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/home/HomeScreen.kt))**：
   - 顶层单顶栏整合：左侧呈现当前模块标题（错题本/单词书），中部放置分段滑动胶囊，右侧按上下文自适应提供快捷操作（错题本显示打印+AI聊天+设置，单词书显示设置）；
   - 移除 `HomeScreen` 冗余的整个 `TopAppBar`，将搜索框自然嵌入首屏内容顶部，配合圆角与微透底色，实现轻盈舒展的沉浸式体验。
3. **单词书纸质化高级美感重构 ([WordbookScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookScreen.kt))**：
   - 顶部统计条重构为 3 个色彩柔和、微圆角（12.dp）的雅致统计胶囊（今日已学 / 待复习错词 / 已掌握），视觉呼吸感显著提升；
   - 移除 Tab 栏生硬分割线，增加卡片微阴影与 20.dp 圆润导角，大幅提升视觉精致度。

## 返回键手势多级导航闭环与并发状态机加固 (2024-10)

### 背景与痛点
1. **返回键冒泡退出**：原先处于背单词页或单词书子 Tab（错词/词库/统计）时，按返回键直接关闭应用；
2. **义项辨析题目穿帮**：处于义项模式但若针对目标词构建 Sense 题失败，原逻辑回退到常规单选，导致题干显示义项而选项是常规释义，题意错位；
3. **词库大列表性能**：4356 词库全量检索与关联缺乏防抖，连续输入引起并发覆盖；
4. **答题并发竞争**：快速点击选项或打分未加防重入锁，容易触发跳题或重复记录。

### 决策内容
1. **多级 BackHandler 嵌套导航 ([MainPortalScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/ui/portal/MainPortalScreen.kt), [WordbookScreen.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookScreen.kt))**：
   - 形成 `子Tab (1/2/3) -> 单词书主Tab (0) -> 错题本首页 (0) -> 退出应用` 的平滑回退链路；
2. **义项辨析 10 次多义词轮转与全局保底 ([WordbookViewModel.kt](file:///e:/mistake-recorder-0.0.3/mistake-recorder/app/src/main/java/com/mistakebook/wordbook/ui/WordbookViewModel.kt))**：
   - 确保 SENSE 模式必定构建出合规的多义词题，绝不向下穿透至常规单选；无题时安全空状态兜底；
3. **词库检索 200ms 防抖与 Sequence 惰性懒截取**：
   - 空搜索时仅懒截取前 100 词，满足后短路终止，大幅降低内存分配；
4. **AtomicBoolean 原子状态锁与 Job 协同**：
   - `selectOption` 与 `rateCard` 使用 CAS 原子保护，防止极速连击导致并发写入与跳题。

## 签名体系统一收口：release 密钥为唯一签名源 (2026-10-22)

### 背景与痛点
1. **「每次升级都要卸载重装、丢数据」**：v0.0.11 及之前的所有发布包都由 CI 随机生成的 debug 密钥签名（干净容器无固定 keystore），每个包签名都不同，Android 判定非法覆盖安装；
2. **稳定 debug 密钥方案落空**：2024-10 的决策写的是「将 `signing/debug.keystore` 纳入仓库」，但 `.gitignore` 的 `*.keystore` 规则从未被绕过，该文件实际从未进过仓库，对应代码路径在 CI 中是死代码；
3. **发布密钥断代**：`signing/expected-cert-sha256.txt` 记录的旧钥匙（`00:6B:BF…`）随沙箱重置丢失，若照旧配置 Secrets，CI 指纹闸门会在 main 推送时硬失败；
4. **Release 说明被覆盖**：`Attach APK to Release` 步骤自带 `body` 参数，会把 API 撰写的版本说明整体替换成安装指引。

### 决策内容
1. **唯一签名源 = release 密钥**（`CN=mistakebook, O=ausyeah`，SHA256 `E3:BA:30…`，口令随《签名 Secrets 添加指南》交付，永进仓库的只有指纹）：
   - v0.0.12 安装包由维护者在本地用该密钥重签（v2+v3 双 scheme，minSdk 26 无需 v1）；
   - 配置 4 个 Secrets 后 CI 自动产出同签名包，用户此后永远直接覆盖升级；
   - 放弃「仓库内置稳定 debug 密钥」路线，杜绝两套合法签名并存的混淆；
2. **CI 三道签名闸门**：
   - tag 构建（对外发布）未配 Secrets 直接失败，绝不再产出随机 debug 签名的发布包；
   - 指纹一致性校验从「仅 main」扩大到「main + 所有 tag」，防换钥发布；
   - `Attach APK to Release` 去掉 `body`/`generate_release_notes`，版本说明只由发版流程通过 API 撰写；
3. **指纹记录同步换新**并注明旧钥匙从未到达任何用户（v0.0.11 前均为随机 debug 签名），更换不影响已安装用户。

## 桌面图标定为水墨山峰 (2026-12)

### 背景与痛点

自适应图标的失败模式极其安静——不报错，只是难看：

1. **框中框**：把「3D 银框徽章」整幅当作前景，launcher 还会用自己的蒙版再裁一次，
   用户看到的是「米色方块里嵌着一张带圆角银框的风景照」。
   换成圆形蒙版（很多国产启动器默认圆形）更糟：山景被切成一块圆，四角全丢。
2. **从徽章裁内景救不回来**：徽章是圆角矩形，任何正方形裁切都会在四角带上框的圆弧。
   透视矫正需要精确的角点坐标，而圆角半径无从精确测出——实测的矫正结果反而把画面拉歪。
3. **底色跟着主题变**：夜里桌面换成炭黑底，同一个图标两副面孔。

### 决策内容

1. **去掉外层 3D 银框，只留水墨山景**
   - 保留的是徽章的真正主体：主峰、翻卷云带、星芒与飞鸟。
   - 银框必须去掉——launcher 一定会再裁一次，留着就是「框中框」。
2. **前景层做成全幅不透明**
   - **这是实机测出来的关键事实**：launcher 不是简单「裁中央 72dp 视窗」，
     而是**按前景层的内容做自适应缩放**。
     第一版把徽章缩到中央 288×288、四周留底色 → 实机显示：
     徽章只占 48dp 图标里的约 35dp，四周一大圈底色（「大方块里的小徽章」）。
   - 所以前景必须**全幅不透明**：山景缩到画布 80% 居中，
     四周用底色补齐（底色与背景层同色）→ launcher 不再缩放，
     而蒙版切到的正是那圈底色，山景完整不裁。
3. **底色与徽章自身底色一致**
   - 浅色 `#F6F2EC`（徽章米白底），深色 `#24272E`（深色版徽章炭黑底）。
   - launcher 的背景层填满整个画布、前景叠在上面，两者不一致时边缘有色差接缝。
4. **不做透视矫正**
   - 银框圆角半径无从精确测出，矫正反而把画面拉歪。
   - 改为只内缩 20px，残留弧边约 17px，图标尺寸上根本看不出来。

### 顺带修掉的相邻缺陷

- **通知小图标不能拿位图当**：通知小图标只取 alpha 通道（颜色一律染成系统色），
  实心不透明的照片会变成一块实心方块蒙版，通知栏里显示成空心方块。
  番茄钟改用纯剪影矢量 `ic_stat_pomodoro`（圆果 + 五角萼）。
  **剪影必须连通**：24dp 下碎片造型会糊成一团，萼片的下方两角要压进果身里。
- **界面文案不写死在代码里**：「思考拉满（部分中转站支持）」这类文案挪进 `strings.xml`，
  括号补充说明按用户要求删掉。

### 契约测试

`LauncherIconContractTest` 把这几条钉死（这类改动不报错，只有测试拦得住）：

- 前景必须**全幅不透明**且含足够的山景（否则 launcher 会缩放）
- 山景居中、不贴边（蒙版切到的应该是底色，不是山）
- 画布边缘不许有银灰像素（带框的旧素材还在）
- 桌面底色必须与徽章自身底色一致
- 通知小图标不许用位图前景；剪影必须连通

## 首次启动引导与资料库检索精简 (2026-12-28)

### 背景与痛点

1. 缺少 OCR 或大模型 Key 时，用户进入主页后才逐个入口收到报错，首次使用路径割裂。
2. 设置快照是异步读取的，若用空快照作为初始值直接判断，会把已有配置的用户也弹进首次引导。
3. 资料库向量化需要额外模型配置、联网索引和扫描 PDF 兜底，配置项与运行成本已经超出当前需求。

### 决策内容

1. **先等待设置加载，再决定是否显示首次引导**
   - `SettingsSnapshot.hasRequiredApiConfiguration` 只保留一个类体计算属性，当前值为 `llmConfigured`；不放主构造参数，也不写入 `ThemeMode`。
   - 启动收集设置时使用 `initial = null`，加载期间只显示中文加载文案；快照就绪后，只有缺少可用大模型配置才进入 `SetupGuideScreen`，MinerU 为可选分区。
   - 引导只显示缺失分区；已配置分区既不展示，也不在保存时被覆盖。补齐后由实时设置快照自动进入主页。
2. **首次引导使用 MinerU 与 DeepSeek 官方入口**
   - 官方页面统一用 HTTPS，通过系统 `ACTION_VIEW` 打开；打开失败时显示中文错误提示。
   - DeepSeek 默认地址为 `https://api.deepseek.com`，默认模型为 `deepseek-flash`；地址和模型均为可编辑输入框。
   - 已有非空地址或模型时保留原值，不把用户正在使用的兼容网关强制改回 DeepSeek。
3. **保存路径兼容旧字段与多模型配置**
   - MinerU 依次写回旧 `mineruKey` 字段、OCR profile 和激活渠道 ID，保持旧识别链路与新 profile 体系一致。
   - 大模型先写 profile 再设激活 ID；补齐不完整 profile 时只改地址、Key 和主模型，保留备注、模型池、密钥池、路由与识图能力。
4. **移除向量化，资料库统一改为本地关键词检索**
   - 删除 embedding 客户端、DTO、接口、向量计算、混合检索、索引器、索引进度 UI 与资料库扫描 PDF 自动 OCR。
   - 资料库页和对话工具共用 `LibrarySearch`：直接读取正文、按块匹配完整连续查询词，忽略大小写，按命中密度排序并稳定处理并列结果。
   - 扫描 PDF、空正文与读取失败的文件跳过；空查询或非正数 `topK` 返回空结果。
   - 资料库首个徽章按真实文件数判定，保留既有 `first_doc` 标识，避免旧徽章因索引器移除而丢失。
5. **旧数据不清理、不迁移**
   - Room 数据库版本保持 13，`library_chunks` 表、实体和 DAO 保留，仅停止运行时读写。
   - DataStore 中旧 embedding 偏好键不清除，避免覆盖升级时丢失用户数据；当前代码不再读取这些键。
   - 不使用破坏性迁移，不改题目、会话、记忆等既有表结构。

## 设置精简、统一视觉与函数画图修复 (2026-12-29)

### 背景与痛点

识图模型、识别方式、OCR 服务商、代理、上下文长度与防循环等设置互相重叠；资料库的向量化配置也增加了首次使用成本。对话停止按钮在生成结束后仍可能残留，函数页则把画布外的采样点夹到边缘，形成一条贴底蓝线。

### 决策内容

1. **识别统一自动策略，OCR 只保留 MinerU**
   - 同时配置 MinerU 和大模型时，先 MinerU 解析，再由当前多模态大模型整理；未配置 MinerU 时直接把原图交给当前大模型。
   - 大模型识别请求始终携带原图，不再读取独立识图模型、识图模型开关或旧识别方式。
   - 旧 `OPENAI_VISION` OCR profile 和未知类型只保留序列化读取兼容，加载时被忽略；旧 MinerU Key、profile 与激活渠道继续有效，不会连接其他 OCR 服务。
2. **隐藏默认项固定生效，但不破坏旧数据**
   - 新用户和未显式配置的用户统一使用 200k 上下文与防循环开启；旧隐藏偏好不进入运行时快照，也不写入迁移或清空用户数据。
   - 网络策略固定 `AUTO`，保留 `NetworkRouter` 与 `HttpFactory` 的必要代理能力，但不提供代理设置 UI；旧代理偏好不再强制用户手动配置。
3. **设置按任务重新分组，文案减少实现细节**
   - 记忆库移入“数据”分组，保留原有功能与隐私说明。
   - 联网搜索仅提供当前实现已有的 DeepSeek 与 Tavily 出口，展示各自官方 Key 页面与简短申请步骤；不新增服务。
   - 英语单词“重置今日记录”与“全部重置”并列，名称在全应用一致。
4. **视觉规则集中管理，不迁移技术栈**
   - `DesignTokens` 集中维护 4px 间距阶梯、48dp 控件触控高度、字段/卡片/底部面板形状、0–6dp 层级、语义色与 120–320ms 动效。
   - `FormControls` 统一标签、帮助、错误、密码显隐、聚焦与禁用状态；首次引导、首页、列表、详情/编辑、资料库、对话、设置、复习和画图页复用同一套规则。
   - 继续保留纸张与水墨品牌色，支持既有深色模式、安全区域、窄屏、横屏与系统字体缩放，不引入无意义徽章或编号。
5. **对话按钮由生成状态机恢复发送**
   - `ChatGenerationPhase` 只保留 `IDLE`、`STARTING`、`STREAMING`；只有当前会话的实际生成期间显示停止。
   - 完成、失败、取消、启动异常、显式停止和停止后迟到快照都回到 `IDLE` 并清除消息归属；服务确实停止且超过启动宽限期时恢复僵尸状态，其他会话的服务不会阻止当前会话恢复。
   - 发送可用性继续受输入内容、附件状态与模型配置约束，不把加载状态永久留在按钮上。
6. **函数表达式保持安全本地解析，采样按视口裁剪**
   - 解析器扩展多项式、分数、隐式乘法、幂、科学计数、Unicode 运算符、三角/反三角/双曲函数、绝对值、根式、对数、指数与取整/符号函数；不使用 `eval` 或任意代码执行。
   - 输入限制为 512 字符、64 层嵌套；未知函数、参数错误、语法错误与控制字符给出可操作的中文提示。
   - 采样仍统一处理非有限值和极点断线；画布外线段改用 Liang–Barsky 裁剪，配合内容 inset、等比视口与 `clipToBounds`，不再把窗口外点夹到边缘制造水平色带。

## AI 生图移除、函数绘图工具化与聊天交互修复 (2026-12-30)

### 背景与痛点

AI 生图链路横跨设置、聊天工具、背单词场景图、题目辅助图、打卡海报背景与导出，维护面大且常与「精确画图/题目原图」混淆；同时左侧快捷动作过多、作文批改重复入口、发送后不自动回底、输入栏按钮笨重，以及右滑看题图后左滑误触门户翻页。

### 决策内容

1. **AI 生图彻底移除，但不动图片能力**
   - 删除 `ImageGenClient`、生图 DTO/工具/提示词、生图渠道设置与 profile、背单词场景图与磁盘缓存、题目辅助图、海报背景与 `PosterImageService`/Worker/监控、Anki CSV 导出及对应测试。
   - **保留**：聊天附件上传、拍照/相册、图片理解（多模态识图）、MinerU OCR、题目原图查看、普通 SVG/图片消息渲染、LegacyImageRefs 旧消息兼容。
   - 旧加密偏好键 `image_profiles_json` 与 `active_image_profile` **保留但不读取、不写入**，升级用户不会因旧数据崩溃；Room 表结构不变。
   - 打卡海报保留，改为纯本地 Canvas 渲染，不再接受生图背景。
2. **函数绘图改为聊天模型工具，不再有独立入口**
   - 删除 `Routes.PLOTTER` / `PLOTTER_PATTERN`、抽屉 `onOpenPlotPicker` 与手动 `ChatTool.PLOT` 分支；独立函数计算器页面不再可达。
   - `PlotTools.plot_function` 工具保留并接入 `ChatGenerationService` 工具循环：模型传 `expressions` / `x_min` / `x_max` / `y_min` / `y_max` / `title`，App 用 `ExpressionEvaluator`、`FunctionSampler`、`CurveSampler` 精确采样并生成 SVG，内联进回答气泡。
   - 显函数、隐函数、极坐标、多曲线、非法表达式中文错误、渐近线断线与画布边界裁剪继续由现有数学层保证；`PlotToolsTest`、`FunctionPlotterTest`、`PlotCurveTest` 覆盖参数解析、契约与错误。
3. **快捷动作收敛为三项，作文并入题目批改**
   - `ChatTool` 只保留 `PHOTO`、`TRANSLATE`、`GRADE`；删除 `ESSAY`、`DIAGRAM`、`PLOT`、`manual` 字段与相关文案/状态。
   - `ChatToolPrompts.GRADE` 同时覆盖普通题目与英语作文：作文按用户第一张照片里的题目要求评分，输出总分、内容/语言/结构三维小分、逐条扣分依据、至少三条改进建议与升级范文；`GradingContractTest` 钉住这些要求不丢失。
4. **发送后自动回底**
   - `ChatUiState.sendEpoch` 每次用户成功通过校验并发送时 +1；`ChatScreen` 把它接入 `rememberAutoScrollEffect`。
   - `LaunchedEffect(sendEpoch)` 无条件 `scrollToItem(0)` 并 `lockFollow()`（resume + 跟随锁），不受用户之前是否上翻影响；`viewportSize` 变化（键盘/旋转/分屏）在跟随态下重新贴底；用户主动上翻时仍由原位置状态机暂停跟随。
   - **真机根因（2026-12-31 追加）**：新消息插入过渡帧里 index 0 还挂在视口下方（实测 `offset = -148`），旧的最新一条（index 1）仍贴底（`offset = 0`），位置驱动会误判为「用户滚走」并 `pause()`；随后 `gap` 回到 0，但 `snapshotFlow` 只在值变化时发帧，恢复判据要求的「连续两帧」永远等不到，发送后的跟随永久卡死在 false（流式预览被冻结、回底按钮常驻）。
   - 修复：新增「可见新消息插入瞬态」判定（index 0 为新 key 且 offset < 0、index 1 仍是上一个最新且 offset = 0）；发送与点「回到底部」设置跟随锁，只有用户真正触摸列表（`onPointerDown`）才释放。布局过渡、键盘 inset、流式增长都不能把刚打开的跟随关掉。
   - `ChatSendScrollContractTest` 与 `AutoScrollCoordinatorTest` 钉住 ViewModel、Screen、Coordinator 三段链路；长对话发送与流式跟随由模拟器冒烟验证（本机无 MuMu，见第 10 条）。
5. **输入栏发送/停止按钮缩小并保留触控**
   - 视觉按钮 36dp、图标 20dp；真实触控由外层 48dp `clickable(role = Role.Button)` 承担（不是只做 48dp 布局盒），输入框与操作条之间增加 `spacing.sm` 间距，避免紧贴。
   - Paparazzi 覆盖空闲/可发送/生成中停止 × 窄屏 720px × 正常/1.3 倍字号共 6 张，目检无遮挡或溢出。
6. **临时对话图标改虚线气泡**
   - 新增 `ic_temp_chat_bubble.xml`：48 视口、strokeWidth 6、多段虚线路径带尾巴；顶栏与临时对话横幅共用，保留 `contentDescription` 与 24dp/统一 tint。
   - `ChatTopBarIconStyleTest` 钉住多段 path、线宽 6、同色同尺寸与旧图标不再出现。
7. **右滑预览层消费横向手势**
   - 真机根因（2026-12-31 定位）：`SwipeActionBlock` 使用 `clickable(enabled = false)`；禁用时仍保留 pointerInput 命中节点，作为透明层压在原题预览图上层，图片区起手的左滑被它吃掉后冒泡到门户 `HorizontalPager`，于是跳到背单词。
   - 修复：`SwipeReveal.kt` 在禁用时不挂 `clickable`（`if (enabled) Modifier.clickable(...) else Modifier`），从源头移除命中层；同时保留预览层自身的 `pointerInput(previewing, imageRevealPx)` 作为第二道保险：`awaitEachGesture` 累计位移，`shouldClaimCardSwipe` 判定横向占优后 `consume()`，松手 `accX < 0` 只 `close()`，纵向占优让列表滚动。
   - 三处 SwipeReveal 保持各自独立协调器；`HomeScreenSwipeClaimTest` 增加源码契约，模拟器补手势复现步骤。
8. **Anki 导出删除**
   - 删除 `AnkiCsvBuilder` 与测试、统计弹窗导出按钮/消息/状态；A4 PDF、HTML、备份 ZIP 导出不变。
9. **体积与资源（2026-12-31 二次复核：release 同类型对比）**
   - 同构建类型对比：v0.0.159 正式 release APK 41,287,826 bytes → 当前默认 release（未启用 R8，仅资源无损优化）**34,970,632 bytes**，−6,317,194 bytes（−15.30%），满足“当前 release 小于 41,287,826 bytes”；debug 证书签名后的同压缩 release 为 35,026,319 bytes（−15.17%）。
   - 压缩条目分解（official → final）：`res/` 22,923,446 → 16,829,866（−6,093,580）；`classes*.dex` 16,115,006 → 15,930,833（−184,173，含删除 `coil-svg` 及其传递依赖 `androidsvg`/`gson`）；`resources.arsc` 1,048,016 → 1,016,832（−31,184）；`assets/` 743,011 → 743,303（+292）；`lib/` 192,500 不变。
   - 资源做法：102 张品牌图（100 枚 `badge_*.png` + `brand_emblem_dark/light.png`）转 **lossless WebP**（effort 6，alpha>0 像素逐像素 RGBA 一致，仅全透明像素 RGB 不同），源文件 25,411,736 → 16,147,966 bytes（−9,263,770，−36.5%）；同名换扩展名，`R.drawable.*` 引用零改动。删除已无引用的 `ic_temp_chat.xml` 与 `ic_new_chat.xml`，新增 `ic_temp_chat_bubble.xml`。
   - 上机 debug APK：clean 构建 43,820,171 bytes（debug 含 19 个 dex 与调试开销，不作为与正式 release 的体积对比）。注意增量打包会在 `resources.arsc` 后留下零填充洞，交付前必须 `clean assembleDebug`。
   - R8 仍为 `-PenforceR8=true` 本地 probe（默认关闭），未切换默认；R8 的收益与风险未在本轮重新验证，全量回归未覆盖前不建议启用。
   - 当前 release 主要体积来源（压缩/未压缩）：`classes*.dex` 15,930,833 / 56,079,292、`res/` 16,829,866 / 16,923,600（102 张 WebP 徽章占绝大部分）、`resources.arsc` 1,016,832、`assets/` 743,303 / 2,207,041、`lib/` 192,500；`assets/` 为词典数据等必需内容，无新增依赖、不改版本号。
10. **验证环境说明（2026-12-31）**
    - 本机 `C:\Program Files\Netease\MuMu\nx_main` 不存在，注册表、开始菜单与 16384/7555 端口均无 MuMu 痕迹；本次冒烟使用机器上已有的 `ascensalis_api35`（headless，800×1600）完成。MuMu 仍是项目规定的正式验收模拟器，本偏差需在具备 MuMu 的环境复验。
11. **独立验收修复（2026-12-31）**
    - `ChatGenerationService` 的落库节流改用 `ChatMessageFlusher` 维护「已持久化正文/思考」快照：工具调用注入的 SVG 不经过流式 delta 也会被判脏，`NonCancellable` 最终 flush 必写；补 JVM 真实仓储状态测试与仪器化 Room 关闭重开测试。
    - 删除旧 `ChatPrompts.GRADING_INSTRUCTION` 与 `buildContext(gradingInstruction)` 参数；批改最终规则只由 `ChatToolPrompts.GRADE` 经 `ChatSystemContext` 拼入，`GradingContractTest` 改为断言最终 system 上下文只有一套规则并包含总分/小分/扣分依据/改进建议。
    - 单轮工具调用按 `name+arguments` 去重，总数上限 8、`plot_function` 上限 4；`ToolLoopPolicyTest` 覆盖重复、超限与绘图限次。
    - 删除 `GraphingCalculatorScreen` 及其独占的编辑器/画布 Paparazzi 测试、golden 与 `plotter_*` 文案；保留 `PlotViewport` 几何与 `plot_function` 所需 `FunctionPlotter`/`FunctionSampler`/`CurveSampler` 渲染层。

## 词书体系、选词范围与用户导入词书 (2026-12-31)

### 背景与痛点

用户明确提了三件事：**词书可替换**、**可自选范围背词**（像「不背单词」那样选词）、
**用户自己导入词书**。此前只有一本内置考研词书（4356 词），
词条、进度、统计全部写死在一张表里，换一本词书只能改代码。

### 决策内容

1. **词书（book）+ 词条（entry）双层模型，内置与导入共用一套进度口径**
   - 新增 `wordbook_book`（词书元信息：名字、来源、许可证、词数、内置标记）与
     `wordbook_entry`（词条：单词、释义、音标、词性、分类、词频、难度）两张表。
   - **内置词书的词条在 assets 里**（不进 Room），**用户导入词书的词条在 Room 里**；
     两者在内存里统一成 `BookContent`，下游（抽词 / 干扰项 / 检索 / 统计）**完全不区分**。
   - **进度隔离**：把 `word_progress` 的主键从 `word` 改成复合主键 `(bookId, word)`，
     `word_study_log` 增加 `bookId` 列。于是同一单词在两本词书里是两条互不相干的记录：
     在四六级词书里背熟的 `abandon`，切回考研词书仍然是「未学」。
   - **没有另建一套**「导入词书专用」的进度 / 遗忘曲线 / 错词本实现：
     SRS 排期、错词本、生词本、熟词本、打卡流水、热力图全部是同一套代码，
     只是多了一个 `bookId` 参数。
2. **Room 迁移 v2 → v3（不丢用户数据）**
   - 单词库是**独立 Room 库** `wordbook_local.db`，版本从 2 升到 3
     （主库 `MISTAKE_BOOK_DB_VERSION` 是 13，与词书库无关）。
   - 迁移写法：建新表 → `INSERT OR IGNORE ... SELECT` 拷旧数据 → `DROP TABLE` → 改名 → 重建索引。
     改主键必须重建表，`ALTER TABLE ADD COLUMN` 做不到。
   - 旧 `word_progress` / `word_study_log` 的**每一行**都归到 `bookId = 'builtin_kaoyan'`
     （原内置考研词书），用户的熟练度、错词本、打卡流水一个都不丢。
   - **绝不开 `fallbackToDestructiveMigration`**——那会把进度一次性清光且毫无提示。
   - 迁移的契约由 `WordbookMigrationContractTest` 钉住
     （版本号、注册、拷数据在删表之前、复合主键、索引齐全）；
     实际效果另有真机验证（升级安装后逐表核对行数）。
   - **迁移实测**（2026-12-31，设备上手工造 v2 库再启动 App）：
     `user_version` 2 → 3，旧 `word_progress` 3 行与 `word_study_log` 2 行
     **全部保留**，并统一归到 `bookId='builtin_kaoyan'`；
     界面上的「待复习错词 / 今日到期 / 已掌握」与迁移前的行逐项对得上。
   - **DAO 拆成两个平级接口，不改老接口的抽象方法集合**
     - `WordbookDao`（老接口）：**抽象方法集合与 v0.0.160 完全一致**，
       只保留语义天然跨词书的那一类查询（成就徽章的 `observeAllProgress` /
       `logsSince`，以及「题目里的生词 ↔ 单词书」联动的 `getProgress(word)`）。
     - `WordbookBookDao`（新接口）：词书 / 词条 CRUD + **全部按 `bookId` 过滤的**
       进度与流水查询。
     - **为什么不直接给 `WordbookDao` 加 `bookId` 参数**：Room 的 DAO 是接口，
       仓库里既有单测（`domain/VocabQuestionLinkerTest`）手写了一个
       `FakeWordbookDao : WordbookDao`。往老接口上加**任何**新抽象方法，
       那个 Fake 都得跟着改，而它不在本条改动线的归属范围内。
       拆平级接口既保住了老实现的兼容，又让「按词书隔离」这条新语义
       有独立的、可被契约测试逐条检查的落点。
     - 两个 DAO 挂在**同一个 `WordbookDatabase` 实例**上（同一个 Room 实例、
       同一套失效通知），所以两边的写入互相可见，不存在「A 写了 B 读不到」。
       `WordbookRepository` 每次现取 DAO，是因为备份 / 恢复流程会关库重开，
       缓存住旧实例会拿到已关闭的库。
   - **实体构造参数顺序**：`bookId` 追加在 `WordProgress` / `WordStudyLog` 的
     **最后**并带默认值，而不是插在 `word` 前面。v3 之前第一个位置参数是 `word`，
     既有代码（含那个 Fake）按位置传参 `WordProgress("abandon", level = 2)`；
     把 `bookId` 插到中间会让这类调用**静默错位**（第一个参数被当成 bookId）。
     不写 `bookId` 的老代码默认落到 `builtin_kaoyan`，与迁移的历史数据同一本词书。
3. **选词范围：真的缩小队列，不是界面上的假过滤**
   - 支持的维度：**预设**（全部 / 只背未掌握 / 只背错词 / 只背熟词 / 只背到期复习）、
     **首字母**（A–Z 多选）、**分类 / 标签**（按词书自带的标签）、**词频 / 难度**（易 / 中 / 难）、
     **手动勾选 / 手动排除**（搜索单词后逐个勾）。
   - 语义（写在 `WordScope` 的注释里，也是单测断言的对象）：
     - `includeWords` 非空 = **手动模式**，范围 = 勾选的词 − 排除的词，其余筛选条件一律不生效；
     - `includeWords` 为空 = 各维度**求交集**；
     - `excludeWords` 在两种模式下都生效。
   - 过滤逻辑抽成纯函数 `WordScopeFilter.select`（无 Android 依赖，JVM 单测直接跑），
     抽词热路径 `pickNextWord` 第一步就用它裁候选池。
     **范围为空时开天窗并提示用户**，绝不偷偷退回全范围——
     否则用户会以为范围生效了，其实没有。
   - 范围配置持久化在**词书自己的** SharedPreferences（`wordbook_prefs`）里，
     按 `bookId` 分开存：换一本词书，范围跟着换，两本书的范围互不干扰。
     一键「重置为全范围」。
4. **用户导入词书（SAF + CSV/TSV/JSON）**
   - 通过系统文件选择器 `ActivityResultContracts.OpenDocument` 选文件（`ACTION_OPEN_DOCUMENT`），
     不申请存储权限。
   - **格式**：CSV / TSV（表头列名中英文都认：`word`/`单词`、`phonetic`/`音标`、
     `meaning`/`translation`/`释义`、`freq`/`词频`、`category`/`tag`/`分类`；
     无表头时按「第 1 列单词、第 2 列释义」解析）；
     JSON（顶层数组，或对象里的 `words`/`entries`/`data`/`list`/`items` 数组）。
   - **上限**：文件 ≤ 5 MB、词条 ≤ 20000 条（超出截断并提示）。
   - **校验与反馈**：重复单词跳过并计数；缺单词 / 缺释义 / 非法词逐行报「第 N 行 + 原因」；
     空文件、乱码（大量 U+FFFD）、JSON 损坏给出致命错误；
     结束后给「成功 / 跳过 / 失败」三个数字与错误明细，并提供**撤销**（删掉那本词书及其进度）。
   - 导进来的书出现在词书列表里，可设为当前词书；内置词书不可删除。
5. **GitHub 开源词书 / 词典数据源调研（用本机已登录的 `gh` + 网络检索核实）**

   | 仓库 | 许可证 | 规模 / 维护 | 结论 |
   |---|---|---|---|
   | [skywind3000/ECDICT](https://github.com/skywind3000/ECDICT) | **MIT**（Copyright (c) 2025 Linwei） | ★8840，2026-11 仍在更新；77 万词条，`ecdict.csv` 66 MB | **内置精选子集** + **推荐用户导入** |
   | [3056810551/2027-kaoyan-english-redbook-json](https://github.com/3056810551/2027-kaoyan-english-redbook-json) | **MIT** | ★27，2026-08 更新；8.7 MB | **已内置**（现有 4356 考研词的来源） |
   | [KyleBing/english-vocabulary](https://github.com/KyleBing/english-vocabulary) | **BSD-3-Clause**（与 MIT 兼容） | ★2342，2026-11 更新；初中/高中/四级/六级/考研/托福/SAT 各一份 | 不内置（每本 3–6 MB），**推荐用户自行下载导入** |
   | [open-dict-data/ipa-dict](https://github.com/open-dict-data/ipa-dict) | MIT | ★835，2026-10 更新；48 MB | 不内置（体积）；仅作音标补充的参考来源 |
   | [mahavivo/english-wordlists](https://github.com/mahavivo/english-wordlists) | **无许可证** | ★2579，2024-05 后未更新；11 MB | **排除**：无许可证 = 保留所有权利，不能打包进 MIT 项目 |
   | [Cloud-Wong/kaoyan-words](https://github.com/Cloud-Wong/kaoyan-words) | **无许可证** | ★28；207 KB | **排除**（同上） |
   | [program-in-chinese/english-chinese-dictionary](https://github.com/program-in-chinese/english-chinese-dictionary) | **LGPL-3.0** | ★38，2018 后未更新；22 MB | **排除**：LGPL 数据与 MIT 分发不兼容 |
   | [openethereum/wordlist](https://github.com/openethereum/wordlist) | **GPL-3.0** | — | **排除**：GPL 数据不能随 MIT 项目打包分发 |
   | [berzerk0/Probable-Wordlists](https://github.com/berzerk0/Probable-Wordlists) | CC BY-SA 4.0 | — | **排除**（且是密码字典，不是词表） |
   | [jeanphorn/wordlist](https://github.com/jeanphorn/wordlist) / [trickest/wordlists](https://github.com/trickest/wordlists) | MIT | — | **排除**（是密码 / 用户名字典，不是英语词表） |
   | [skywind3000/ECDICT-ultimate](https://github.com/skywind3000/ECDICT-ultimate) | MIT | ★276，2018 后停更，仓库近乎空 | **排除** |

   - **许可证判断的底线**：MIT / BSD-3-Clause 允许打包（保留声明即可）；
     **GPL / LGPL 数据不能随便打包进 MIT 项目**；**无许可证的仓库默认保留所有权利**，
     公开使用需自行取得授权。
   - **内置的两本新词书**（都从 MIT 的 ECDICT 派生，改动说明见 `THIRD_PARTY_LICENSES.md`）：
     - 「四六级高频词」1200 词 —— 取 `tag` 含 `cet4`/`cet6` 且柯林斯星级 ≥ 3 的词，按词频取前 1200；
     - 「初中核心词」1200 词 —— 取 `tag` 含 `zk`（中考）且柯林斯星级 ≥ 3 的词，按词频取前 1200；
     - 另加 `wordbook-kaoyan-tags.json`：给现有 4356 个考研词补上考试级别标签
       （中考 / 高考 / 四级 / 六级 / 考研 / 托福 / 雅思 / GRE），让「按分类筛选」在主词书上也有内容。
   - **推荐用户自行下载导入**（附仓库与说明，写进 `docs/PRODUCT.md`）：
     - **ECDICT** `ecdict.csv`：字段 `word,phonetic,definition,translation,pos,collins,oxford,tag,bnc,frq,…`
       —— 本 App 的导入器**认得它的表头**，可直接导入；译文字面换行 `\n` 会被转成义项分隔符。
     - **KyleBing/english-vocabulary**：每本考试词表一份 TXT / JSON / TSV，BSD-3-Clause，活跃维护。
     - **open-dict-data/ipa-dict**：音标补充。
6. **体积账（用户刚抱怨过安装包体积）**
   - 新增 assets：`wordbook-cet46.json` 90,815 B + `wordbook-basic.json` 78,564 B +
     `wordbook-kaoyan-tags.json` 58,149 B = **227,528 B（约 222 KB）**。
   - 既有 assets（`vocab.json` 898,540 B + `vocab-index.json` 132,468 B）**一字节未改**。
   - 内部数据格式刻意用「数组的数组」而不是对象：对象写法每个词条多带 4 对引号与 4 个键名，
     2400 个词条就是近 30 KB。
   - 紧凑 JSON 在 APK 里会被压缩，实际占用远小于原始字节数（见验收报告里的实测占比）。
   - **实测（2026-12-31）**：三个新文件在 APK 里被压到 **85,182 B**，
     占 44,091,737 B 的 debug APK 的 **0.19%**；
     release 包（未启用 R8、未签名）**35,164,402 B**，
     相对 v0.0.160 的 34,982,920 B 为 **+181,482 B（+0.52%）**，
     其中词书数据 85,182 B，其余约 96 KB 是新代码与文案。
7. **界面**
   - 背单词页在标签栏正下方加一条信息条：「词书：考研核心词」+「范围：全范围」，
     两个入口都在这里（换词书 / 选词范围），不必藏进设置页。
   - 设置页「学习」分组里也加了「当前词书」入口（对话框式选择器，与词书页同一份数据）。
   - 词书列表每行显示词数、来源与许可证——用户要能看清这本词书是什么、从哪来的。
   - 全部走现有设计 token（`LocalAppSpacing` / `appColors`），文案进 `strings.xml`
     （新增文案集中在文件末尾并带 `<!-- wordbook -->` 标记）。

## 番茄钟时长轮盘的初值定位与居中判据 (2026-12-31)

### 背景与痛点
用户反馈：番茄钟点「调整目标」打开时长轮盘，**时长凭空多一格**——
当前 0 小时 50 分钟，轮盘打开后变成 1 小时 51 分钟（小时、分钟同时 +1）。

复现与定位过程：
1. 症状是**两列同时 +1**，说明不是某一列的数据算错，而是**几何定位**错了。
2. 查 Compose 源码（`androidx.compose.foundation` 1.8.1 的 `LazyListMeasure.kt`）：
   - `rememberLazyListState(initialFirstVisibleItemIndex = k)` 把第 k 项放在
     **视口顶部**（滚动偏移 0 = 该项顶边贴着视口顶边），不是中线；
   - `LazyList` 只在「整个内容比视口短」时才用 `Arrangement` 摆位
     （`calculateItemsOffsets` 里的 `hasSpareSpace` 分支），而轮盘有
     2600 / 12000 项，远长于视口——原来的 `verticalArrangement = Arrangement.Center`
     **完全是空转**，谁看代码都会以为它已经居中了。
3. 轮盘的「选中值」取的是**离中线最近的那一项**：48dp 一格、180dp 视口，
   中线落在第二格，于是「中线最近项」= 首项 + 1 = 初值 + 1。

### 决策内容
1. **初值 = 目标项正好落在中线**：初始滚动偏移设为 `-(视口高 - 格高) / 2`。
   LazyList 的 `scrollOffset` 为正表示内容上移，所以这里取负值。
   这与 fling 吸附后的静止位（Compose 默认 `SnapPosition.Center`）**同一个格位**，
   于是「打开即当前值、滑动一格才动一格」自然成立，两列也各自独立。
2. **去掉误导性的 `Arrangement.Center`**：它对长内容无效，留着只会让人误以为
   已经居中过。居中这件事由初始滚动偏移 + 吸附行为共同保证。
3. **选中判据统一成「离中线最近的那一项」**：视觉（中线压在哪一格）与取值
   （读出来是几）用同一套几何，不再出现「看着是 50、点确定变 51」。
4. **首帧兜底**：布局还没出来（`layoutInfo` 为空）时，回退到传入的初值，
   避免先闪一个错值再跳回来。
5. **抽出纯函数 `DurationWheelMath`**（初值 → 下标、下标 → 取值、居中判定、
   初始滚动偏移），放进单元测试：既钉死「初值正中」这条不变量，
   也把「旧行为 +1」作为反向断言留在测试里，防止有人把偏移改回去。
   另外补一张 Paparazzi golden 盯住轮盘打开态（`00` 与 `50` 必须落在选中带里）。
6. **不改 UX**：轮盘仍是竖向拨轮、无限循环、小时 0–12 / 分钟 0–59，
   主题与文案零改动。

### 影响面
- `pomodoro/PomodoroDurationWheel.kt`：轮盘对话框、面板、纯函数对象。
- 抽出的 `DurationWheelPanel` 供截图测试直接渲染（对话框是独立窗口，
  截图工具不一定拍得到）。
- 受影响的场景：0:50 / 1:51 / 默认 45 分钟 / 0:59→1:00 跨整点 / 横屏 / 窄屏 /
  大字号 / 打开不滑动直接确定 / 滑动一格再确定 / 反复打开关闭。

## 默认学科普适化与老库兼容 (2026-12-31)

### 背景与痛点
预置学科是「数学 / 通信原理」——这是按某位用户的专业定的，
换个人装上就莫名其妙；识别提示词也把学科锁死成
「数学 / 通信原理 / 其他」三选一，于是英语、政治、物理这些题
一律被标成「其他」，通用性直接归零。

### 决策内容
1. **预置改为四项普适学科**：`数学 / 英语 / 政治 / 专业课`，
   颜色取自项目自带的暖色板（与 `SubjectPalette` 同源），排序即列表顺序。
   「专业课」是不确定具体专业时的通用占位。
2. **老用户数据不动**：用户自建的学科是**用户数据**，既不删也不改名，
   播种只做「缺哪个补哪个」，且幂等（同名不重复插入）。
   新装用户看到的默认列表恰好是四项。
3. **识别/变式提示词放开取值范围**：优先用用户实际选择的学科；
   没有则输出最贴切的通用学科名，允许英文或任何其他学科名，
   不再枚举固定三项。**只放开取值范围**：「题干里的学科信息仍要被识别并写进
   subject 字段」这条既有行为原样保留（测试同时钉住「不出现固定枚举」
   与「subject 字段与规则仍在」两件事）。
4. **不新增依赖、不动数据库结构**：学科表与提示词都不涉及迁移，
   升级零风险。旧预置的处理见下一节「旧预置「通信原理」的就地改造」。

### 影响面
- `data/local/entities/Subject.kt`：`PRESETS` 常量与说明注释。
- `data/repos/SubjectRepository.kt`：播种语义（只增不删 + 旧预置就地改造）说明。
- `pipeline/PromptTemplates.kt`、`pipeline/VariantPrompts.kt`：学科取值范围。
- 新增 `SubjectPresetContractTest`（预置集合 + 老库兼容 + 幂等，
  用内存版 SubjectDao，不引 Room）与 `SubjectPromptContractTest`
  （提示词契约）。
- 用户可见文案未新增（沿用既有 strings 资源）。

## 旧预置「通信原理」的就地改造 (2026-12-31)

### 背景与痛点
上一节把预置改成「数学 / 英语 / 政治 / 专业课」四项时，为了不碰用户数据，
老库里的旧预置「通信原理」被保留了下来。结果是**老用户升级后仍然看得到
「通信原理」**，与新装用户不一致——所有者明确要求这条也不要留。

但这条记录**不能直接删**：`subjects.id` 被两处引用——
`questions.subjectId`（只建索引，没有外键约束）与
`pomodoro_tasks.subjectId`（外键 `ON DELETE SET NULL`）。
直接删的结果是：这些题目的学科悬空（列表里退化成「未分类」），
番茄钟任务被系统自动置空（归属丢失）——用户几个月的分类数据就这么没了。

### 决策内容
1. **就地改造，不删数据**：库里还没有「专业课」时，把「通信原理」**改名**成
   「专业课」，**保留同一个 id**。题目与任务的引用一根线都不用动，
   界面从此只有四项，且与新装用户完全一致（排序与颜色按预置表补齐）。
2. **库里已有「专业课」（用户自建的）**：先把「通信原理」的引用
   （`questions.subjectId` / `pomodoro_tasks.subjectId`）**改指**到那条
   「专业课」，再删掉「通信原理」行；没有任何引用时同样走「改指 + 删除」。
3. **幂等的启动期数据迁移**：挂在既有的 `SubjectRepository.seedPresets()`
   里（AppContainer 启动时调一次），第一步改造旧预置、第二步补齐四项预置。
   重复执行不报错、结果稳定。
4. **不碰表结构、不改数据库版本**：`subjects` 表没动，DB version 不变，
   因此**不需要 Room 迁移**，也不存在迁移失败导致用户打不开 App 的风险。
   改造用的两条 `UPDATE` 只是普通 SQL，走 `SubjectDao` 的 `@Query`。
5. **预置排序归一**：老库的 `sortOrder` 并不整齐——用户自建的学科当初是按
   「当时已有学科数」插进去的，很可能正好占着预置的槽位；改指过来的旧行也
   带着原来的 `sortOrder`。不整理的话，老用户看到的顺序可能是
   「数学 / 英语 / 专业课 / 政治」——同样四项，却和新装用户不一致。
   所以 `seedPresets()` 最后跑一步 `normalizePresetOrder()`：四项预置按
   `Subject.PRESETS` 的下标占 0..3，其余学科排在预置之后且**彼此相对顺序不变**。
   只动显示顺序（`sortOrder` 没有被任何外键引用），不动 id、名字与归属，重复执行结果一致。

### 影响面
- `data/local/entities/Subject.kt`：新增 `PROFESSIONAL` 与
  `LEGACY_COMMUNICATION` 常量，注释同步。
- `data/local/SubjectDao.kt`：新增 `findAllByName` 与两条引用改指查询
  （`repointQuestions` / `repointPomodoroTasks`）与一条 `listAll`
  ——**只加方法，不改表结构**。
- `data/repos/SubjectRepository.kt`：`seedPresets()` 里加一步旧预置改造
  与一步预置排序归一。
- `SubjectPresetContractTest` 覆盖：全新库四项、含「通信原理」的旧库升级后
  只剩四项且归属不丢、已有「专业课」的旧库归到四项、重复执行不报错、
  旧库显示顺序与新装用户一致、用户自建学科之间的相对顺序不变。

## 复习页 LaTeX 渲染性能优化：只动时机，不动渲染 (2026-12-31)

### 背景与痛点

用户反馈「复习的时候渲染 latex 超级慢、卡卡的」。实测（模拟器
`ascensalis_api35`，6 道含多公式的真实数学题）：

- 打开一道题时，题干里的公式**先是一段空白**，过一会儿才跳出来——
  冷 WebView + KaTeX 页面 + 20 个字体全部就绪要 **2.4 秒**；
- 点「显示答案」之后**边滑动边渲染**：12 次滑动（10 秒）只画出
  **15~16 帧**（约 1.5 fps），单帧 p50 **150ms**、p95 900~1450ms——
  滚动基本是冻住的；
- 一次 `renderAll` 的 p95 是 **2714ms**（其中绝大部分是那次冷启动）。

### 决策内容

**1. 预热 KaTeX 页面（保留）**

`MathRenderer` 初始化后延迟 1.2 秒建好 WebView 并加载
`katex/math.html`；复习页进入时再显式 `prewarm()` 一次。
只是**把等待挪到用户还在别的界面的时候**，不改变任何渲染结果。
低端机（`ActivityManager.isLowRamDevice`）不预热——预热要常驻一份 WebView。
效果：首条公式的等待从 802ms（首次软件光栅）降到 242ms，
`renderAll` 的 p95 从 2714ms 降到 450ms 左右。

**2. 滚动期间暂缓公式渲染（保留）**

`RichText` 增加 `renderDeferred` 开关，复习页用
`LazyListState.isScrollInProgress` 驱动它。滚动期间公式保持**占位**
（版式先稳住），滚动一停立刻补渲染成真公式。
暂缓分支**只重算待渲染队列**，绝不把公式降级成源码或静态图
（`ReviewMathRenderContractTest` 钉住这条）。
效果：同一段滑动从 15~16 帧变成 63~64 帧，单帧 p50 从 150ms 降到 9~10ms。

**3. 三条「看起来很美」的优化全部撤回**

这一节是本轮最重要的记录：**下面三条都能让指标更好看，但都会改掉渲染结果，
而「渲染结果不许变」是硬要求，所以全部撤回。**

- **跨调用方合并公式批次**（把一道题里题干/选项/答案/解析的公式塞进同一条
  长卷）：WebView 往返从 21 次降到 17 次（−19%）。但长卷是竖着排的，
  公式在卷里的 y 坐标由它前面的公式决定；同批的公式一换，y 就变 →
  KaTeX 排版的亚像素相位变 → 抗锯齿边缘差一像素 → 裁完的位图高度差 1px →
  版面上整段内容跟着挪 1px。实测 65 条公式里 **45 条**的位图指纹变了。
- **长卷位图宽度改成按内容右边缘**（2016px → 127~1394px，位图面积 −52%）：
  但抓图画布的裁剪边界也跟着变了，同一条公式的抗锯齿像素就不同了，
  实测 65 条里 **2 条**指纹变了。
- **WebView 视口宽度 3200 → 2176**（软件光栅面积 −32%）：
  公式外框是 shrink-to-fit 的结果，会被视口宽度卡住；视口一窄，
  math.html 的 transform 分支会把公式整体缩放。实测同一条公式
  （`f(x)`、`f(x)=\frac{x^2-4}{x-2}`）在同一批里被画小 **15%~50%**，
  而 JS 量到的外框一模一样——这是最危险的一种「变了」：肉眼看就是公式变小了。

**4. 渲染路径保持与 v0.0.160 逐字节一致**

撤回上述三条之后，`MathRenderer` 的渲染路径（relayout / relayoutForBatch /
renderAll 分批 / renderPending / slice / trimTransparent）、`math.html`、
以及长卷宽度常量 `VIEWPORT_WIDTH = 3200` 全部与 v0.0.160 一致。
本轮只改变**渲染的时机**（更早开始、滚动时让路），不改变**渲染的结果**。
`MathRenderViewportTest` 把这三条红线钉住：
视口宽度必须是 3200、长卷宽度必须按上限开、批的组成必须按调用方分批
（不得出现跨调用方的合并调度器）。

**5. 顺带发现：公式渲染本身存在先天的运行间不确定性（未修，另记）**

用「每条公式的位图指纹（截完的位图做 FNV-1a + 非透明包围盒）」
逐条比对两次运行，结果：**同一个包、同一台机器、同一批题**，
个别公式的位图会在两个版本之间来回跳（例如 `\begin{cases}` 一条
424×249 ↔ 397×195，`f\left(\frac{\pi}{2}\right)` 一条 171×106 ↔ 182×109）。
基线自己两次运行之间也会跳（基线 run1 vs run2：`cases` 一条就不同），
所以这是**基线自带**的性质，不是本轮引入的。
根因方向：长卷里 KaTeX 公式外框是 shrink-to-fit 的结果，
而「公式的自然宽度」与「外框宽度」互为因果（内容溢出自己的框），
Chromium 解这个循环依赖时会受同批其它公式的影响。
这属于「公式偶尔被画小/画大」的既有缺陷，修它必须改 `math.html` 的排版，
会改变渲染结果，超出本轮范围，建议单开一轮处理。

### 影响面

- `math/MathRenderer.kt`：新增 `prewarm()`、初始化里的延迟预热、
  `perfLog()` 打点（只写日志）；渲染路径本身未改。
- `ui/common/RichText.kt`：新增 `renderDeferred` 参数与暂缓分支。
- `ui/review/ReviewScreen.kt`：接入 `LazyListState.isScrollInProgress`
  与 `prewarm()`。
- `math/MathRenderViewportTest`（4 → 5 个用例）与
  `ui/review/ReviewMathRenderContractTest`（6 个用例）守住上述约束。
- 没有新增依赖，没有新增资源，`strings.xml` 未改（未新增任何文案）。
