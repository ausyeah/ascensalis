# 界面、设置与函数画图优化报告

日期：2026-12-29。目标发布：`v0.0.159`（main）。

## 范围与约束

- 保持 Android Kotlin + Jetpack Compose、Room、Retrofit/OkHttp 与既有业务语义，不迁移框架。
- 保留 `deepseek-flash` 默认模型与 `https://api.deepseek.com` 默认地址；OCR 模型仍为 MinerU 的 `vlm`。
- 没有读取、打印或提交真实 API Key；构建使用 `-PprefillKeys=false` 与测试假值。
- 构建仅在子进程内设置临时 JDK/SDK，不修改系统环境变量或 `local.properties`。

## 设置与自动识别

- 首次启动先等待设置加载，只有缺少可用大模型时显示引导；已有配置不会重复打扰。MinerU 为可选分区。
- 统一自动识别：MinerU 与大模型都可用时先 MinerU 再交给当前大模型整理；仅有大模型时原图直送，`attachImage = true`；只有 MinerU 时提示配置大模型，两项都没有时提示完成配置。
- 识图模型、识别方式、其他 OCR 服务商、自定义 OCR、代理 UI、上下文长度和防循环设置均已移除运行时引用；旧识别方式、代理偏好、独立识图模型配置不会被读取。
- OCR 仅 MinerU：旧 `OPENAI_VISION` 与未知 provider 被过滤，旧 MinerU Key/profile 继续兼容，旧 OCR 数据不会被主动连接。
- 固定上下文为 `200_000`、防循环开启、网络策略为 `AUTO`；旧隐藏字段不参与快照，不做破坏性迁移。
- 记忆库移入“数据”设置分组；联网搜索提供 DeepSeek/Tavily 官方入口与申请步骤。
- 英语单词数据分组使用“重置今日记录 / 全部重置”。资料库统一本地连续关键词检索，不再请求 embedding；`library_chunks` 表和数据库版本 13 保留以兼容旧数据。

关键代码：`SettingsSnapshot.kt`、`SettingsStore.kt`、`SetupConfiguration.kt`、`RecognitionPlan.kt`、`RecognitionEngine.kt`、`OcrProfile.kt`、`LibrarySearch.kt`。

## 统一视觉方案

- 参考 Apple HIG 的清晰层级与反馈、Material 3 的自适应布局/动态色、Fluent 2 的 4px 间距、IBM Carbon 的组件一致性、Atlassian 的间距管理和 Ant Design 的栅格思路，仅提炼规则，不引入对应框架或依赖。
- `DesignTokens.kt` 集中维护 `4/8/12/16/24/32dp` 间距、48dp 触控区域、字段/卡片/面板形状、`0/1/3/6dp` 高度、主/次/弱文本与表面层级、成功/禁用语义色和 `120/220/320ms` 动效。
- `FormControls.kt` 统一标签、帮助、密码显隐、聚焦、错误、禁用、加载与成功反馈；页面复用同一字段与卡片组件。
- 首次引导将 MinerU、DeepSeek、API 地址、默认模型分成明确分区，保留官方入口、可编辑默认值和中文错误提示。
- 首页、错题列表、详情/编辑、资料库、对话、复习、设置与函数页同步调整留白、信息分组、控件状态与细节，不是只改引导页。
- 保留纸张/水墨品牌色与深色模式；布局处理安全区域、窄屏、横屏、字体缩放，最大内容宽度 840dp。

关键代码：`DesignTokens.kt`、`FormControls.kt`、`Theme.kt`、`Color.kt`、`SetupGuideScreen.kt`、各主要页面 Compose 文件。

## 对话按钮状态修复

- 发送后立即进入 `STARTING`，收到当前会话快照后进入 `STREAMING`，只有这两种活动状态显示停止按钮。
- 完成、失败、取消、启动异常、显式停止都会清除活动状态；停止后关闭快照接收，迟到快照不会重新显示停止。
- 服务停止超过 8 秒宽限期时恢复僵尸生成状态；其他会话的服务不会阻止当前会话恢复。
- 发送可用性仍由输入框内容、附件与当前模型配置共同决定，空输入或无模型不会进入永久 loading。

关键代码：`ChatGenerationState.kt`、`ChatGenerationService.kt`、`ChatViewModel.kt`、`ChatInputBar.kt`。

## 函数输入与蓝线修复

- 表达式支持多项式、分数、隐式乘法、幂、科学计数、Unicode 运算符、三角/反三角/双曲函数、绝对值、根式、对数、指数、`floor/ceil/sign`、`π/e/θ`。
- 安全解析限制为 512 字符、64 层嵌套；没有 `eval`、脚本或任意代码执行。未知函数、参数错误、非法语法、控制字符与过深嵌套提供中文提示。
- 蓝线根因是画布外采样点被夹到边缘后相互连接。`FunctionSampler.segments` 改用 Liang–Barsky 矩形裁剪，完全在视口外的线段返回空。
- 同时保留非有限值与极点断线，增加画布内容 inset、等比视口与 `clipToBounds`；正常曲线、坐标轴与网格不变。

关键代码：`ExpressionEvaluator.kt`、`FunctionSampler.kt`、`PlotViewport.kt`、`GraphingCalculatorScreen.kt`。

## OCR 卡死修复

- 根因是设置精简后的自动链把路由结果压成 Boolean 时，MinerU 分支只调用 `refineWithLlm()` 并返回 `true`，得到的 `DraftBundle` 被丢弃，没有执行 `finishWith()`；缓存 Markdown 重试也只切到 LLM 阶段而没有落 `DONE`。因此 `state=done · 返回1项` 的 stageText 会保留，任务状态停在解析中并持续显示 loading；单项响应本身是合法结果，不是卡死原因。
- `RecognitionEngine` 将 MinerU 新结果与缓存 Markdown 重试统一交给 `refineAndFinish()`，依次写入 LLM 阶段、整理结果并调用 `finish()`；现有 `CaptureTaskRepository.finish()` 会清空 stageText 与错误字段，现在该收尾路径被可靠执行，任务进入 `DONE`。
- `MineruClient` 在 done 后显式进入“下载并解析识别结果”，损坏 ZIP、缺少 `full.md`、空白 Markdown、下载非 2xx 均返回可理解错误；取消异常继续上抛，不会被误转成普通失败或触发额外回落。
- 自动策略保持原业务语义：MinerU 成功但后续大模型失败时，才尝试当前多模态大模型原图回落；没有可用大模型或两条路径都失败时给出明确原因。取消不会触发回落。
- 扫题入口为 `CaptureScreen → CaptureTaskRepository → RecognitionEngine`；对话附件入口为 `ChatGenerationService → ChatImageOcr → OcrEngine → MineruOcrEngine → MineruClient`。对话 OCR 成功会缓存文本，失败保持可重试，取消传播且不把附件标记为已尝试。

关键代码：`RecognitionEngine.kt`、`CaptureTaskRepository.kt`、`MineruClient.kt`、`OcrEngine.kt`、`ChatGenerationService.kt`、`ChatImageOcr.kt`。

## 函数入口布局修复

- “再加一条”已移入函数列表 `Column` 的末项，始终位于最后一条输入框之后，不再固定在其他输入框之前或列表外。
- 空列表仍显示一行输入框，添加入口跟随该行；新增、删除后继续跟随末项；达到四条上限时改为上限提示；短面板与长列表均通过同一滚动容器排列。
- 六个几何/Paparazzi 场景覆盖单行、空列表、四条上限、滚动、窄屏大字体与横屏深色，均断言添加入口在最后输入框下方或在上限时按预期隐藏。

关键代码：`GraphingCalculatorScreen.kt`、`FunctionEditorLayoutTest.kt`。

## 回归验证

- Paparazzi 已生成并复验引导页明色、暗色、320dp/大字体，以及函数页竖屏、横屏深色、窄屏大字体、多曲线基线；已直接查看新 PNG 确认默认地址与模型、正常曲线和底部无异常蓝带。
- 对话状态测试覆盖 idle、streaming、完成、失败、取消、显式停止、迟到快照与僵尸恢复；识别决策覆盖 MinerU+LLM、仅 LLM、仅 MinerU、均未配置。
- 表达式测试覆盖多项式、分数、三角、绝对值、对数、根式、指数、隐式乘法、科学计数与错误输入；采样测试覆盖窗口外裁剪、持续在窗口外、高屏视口、极点与定义域断线。
- OCR 专项回归共 24 项：`RecognitionEngineMineruFlowTest` 14 项、`MineruHttpFlowTest` 4 项、`ChatImageOcrFlowTest` 6 项，覆盖 done 后单项继续、空结果、下载失败、损坏 ZIP、轮询错误、取消、缓存重试与大模型失败回落；函数布局专项 6 项全部通过。
- 发布前验证命令：`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon -PprefillKeys=false`。
- `.\gradlew.bat recordPaparazziDebug --no-daemon -PprefillKeys=false` 与 `.\gradlew.bat verifyPaparazziDebug --no-daemon -PprefillKeys=false` 均成功，最终复验为 28 个任务。
- `git diff --check` 退出码为 0，无空白错误；仅有两处 Git 提示既有工作副本 CRLF 将在后续操作时规范化为 LF。
- APK 必须从发布提交重新构建，构建产物为 `app/build/outputs/apk/debug/app-debug.apk`；测试总数、大小、SHA256 与签名结果以本次发布记录为准。
- 构建和测试使用 `-PprefillKeys=false`；真实 Key 不进入本次构建。

## 模拟器冒烟验证

- 复用协调者提供的 API 35 轻量模拟器（800×1600、320dpi），未重启设备、未执行 `pm clear`，最终 APK 通过 `adb install -r` 安装成功。
- 首次引导显示默认模型 `deepseek-flash` 与默认地址 `https://api.deepseek.com`；MinerU 可选、DeepSeek 必填，默认 200k 与防循环开启。设置页分组为“AI 与识别 / 学习 / 数据 / 通用”，记忆库位于“数据”。
- 聊天空输入时发送按钮禁用；使用假 Key 发起失败请求后，按钮恢复为“发送”，未停留在停止或 loading。函数页输入 `x^2` 后正常绘制，底部没有异常蓝带。
- 设备截图 `device-plot-two-rows.png` 直接显示两条函数输入框，“再加一条”位于第二条输入框下方；`device-plot-scrolled.png` 验证滚动后仍跟随末项。
- 其他有效证据：`final-onboarding-model.png`、`final-verified-current.png`、`verified-settings-final.png`、`device-plot-expression-filled.png`。
- 真实 MinerU 成功与失败回落没有在设备上验证：生产客户端固定使用官方端点，假 Key 无法复现真实成功响应，且按协调器要求没有为测试修改生产配置。两条入口的 done 后继续与失败回落由本地 HTTP/mock 回归验证，不能视为真实 MinerU 设备验收。

## 未验证项

- 已做上述 Android Emulator 冒烟验证，但未做 MuMu Player 或物理真机验收，包括安装升级、安全区域、`fontScale 1.3/2.0`、不同屏幕尺寸、横屏与实际动态色。
- 未在设备上验证真实 MinerU done 后继续或真实失败回落；相应行为仅有 JVM 本地 HTTP/mock 证据。
- 未验证官方 Key 页面跳转、真实 MinerU/DeepSeek/Tavily 联网调用及真实模型视觉能力。
- 本报告不把历史构建或模拟器冒烟结果当作真实服务验收；本次发布的测试汇总、APK 哈希、签名和 Release 元数据以最终发布记录为准。

## 修改文件分组

- 引导、设计系统与主要页面：`MainActivity.kt`、`MistakeBookNavHost.kt`、`ui/onboarding/`、`ui/theme/`、`ui/common/`、`ui/home/`、`ui/review/`、`ui/detail/`、`ui/edit/`、`ui/crop/`、`ui/library/`、`ui/chat/`、`ui/settings/`、`ui/plot/`、`ui/capture/`。
- 设置、识别与数据兼容：`data/prefs/`、`data/chat/AttachmentManifest.kt`、`data/library/`、`data/pdf/`、`data/repos/ChatRepository.kt`、`di/AppContainer.kt`、`net/llm/`、`net/ocr/`、`pipeline/`、`domain/BadgeEngine.kt`。
- 表达式与绘图：`math/ExpressionEvaluator.kt`、`math/FunctionSampler.kt`；删除 `math/VectorMath.kt`、embedding 客户端和向量化资料库索引/融合实现。
- 资源与配置：`strings.xml`、`app/build.gradle.kts`、`README.md`。
- 回归测试与基线：`app/src/test/java/` 下 onboarding、prefs、pipeline、chat、library、plot、settings、theme 相关测试，以及 `app/src/test/snapshots/images/` 中新增或更新的 PNG。
- 文档：`docs/DECISIONS.md`、`docs/HANDOFF.md`、`docs/OPTIMIZATION_NOTES.md`、`docs/PRODUCT.md`、`docs/UI_OPTIMIZATION_REPORT.md`。
