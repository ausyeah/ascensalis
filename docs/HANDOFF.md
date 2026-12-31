# Ascensalis 交接上下文（v0.0.159 发布基线 + v0.0.160 开发中）

> 读完这一份即可继续工作，不需要回看历史会话。
> 更新时间：2026-12-31。v0.0.159 已发布版本的桌面图标与番茄钟通知图标已定稿；main 正在做 v0.0.160 的 AI 生图移除、函数绘图工具化、快捷动作精简、发送回底、输入栏尺寸、临时对话图标与右滑看图手势修复。
>
> **⚠ 模拟器一律用 MuMu Player**（用户 2026-12-23 明确要求）：自带搜狗输入法、用户能直接打中文。
> 原 AVD `ascend35` 已删除，**不要重建**。完整手册见本文 §3。
> 产品全景见 [`PRODUCT.md`](PRODUCT.md)，逐版本记录见 [`CHANGELOG.md`](CHANGELOG.md)，设计取舍见 [`DECISIONS.md`](DECISIONS.md)。

---

## 1. 项目概况

- **App**：Ascensalis（错题本 Android 应用），Kotlin + Jetpack Compose (Material3) + Room + DataStore + Retrofit/OkHttp(SSE) + kotlinx.serialization + CameraX + WebView(KaTeX)
- **GitHub**：`ausyeah/ascensalis`（main 直推是既有节奏，不开 PR；发布以实际 Release 元数据与附件为准）
- **当前工作副本**：仓库根目录（main）
- **当前版本**：versionCode 159 / "0.0.159"（`app/build.gradle.kts` 97-98 行；版本提交只准改这两行）
- **本机 private 目录**：`local/`（gitignore）——模拟器工具 APK、测试素材 PDF、API Key 清单（`local/keys/api-keys.md`）、DataStore 备份。`错题本/` 上层还有 autopilot-wt、emu-shots 等历史杂物，与日常工作无关可忽略
- 测试素材：`local/assets/ep_math1_mock.pdf`（6 页考研数学模拟卷，已推进模拟器 `/sdcard/Download/` 与资料库）

## 2. 硬性规则（每版都适用，违者返工）

1. **不引入任何新依赖**（PRD 之外的库一个都不加；docx/pdf 解析、protobuf 注入都是零依赖手写）
2. 界面文案全中文，**所有文案进 `app/src/main/res/values/strings.xml`**（该文件 CRLF）
3. **每个行为修复必须配 JVM 单元测试**（契约测试大量使用 `readSource` 断言源码字面量——改被钉住的字面量要同步改测试）
4. 注释写「为什么」不写「是什么」；不新增 TODO/FIXME
5. 中文提交信息，前缀 `fix:`/`feat:`/`docs:`/`chore:`；**版本号改动单独一个 commit 只动两行**
6. `@Serializable` 持久化类（PosterContent/WorkData 等）加字段必须带默认值
7. 以用户当前指令为准：明确要求不提交时不 commit、不 push；只有用户要求发版时才 commit、push 并打 tag

## 3. 本机环境（临时 JDK/SDK）

### 构建与测试（本机现在能跑）
```
$env:JAVA_HOME='C:\Users\26315\AppData\Local\Temp\ascensalis-temurin17\jdk\jdk-17.0.21.1+2'
$env:ANDROID_HOME='C:\Users\26315\AppData\Local\Temp\ascensalis-android-sdk\sdk'
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon -PprefillKeys=false
.\gradlew.bat verifyPaparazziDebug --no-daemon -PprefillKeys=false
```

环境变量仅对当前构建进程生效，不修改系统环境或 `local.properties`。最终数量与 APK 校验见 `UI_OPTIMIZATION_REPORT.md`。

### 模拟器：**MuMu Player**（唯一指定的模拟器，2026-12 起）

> **用户 2026-12-23 明确要求**：一律用 MuMu，不要再起 Android Studio 的 AVD。
> 原 AVD `ascend35` 已删除（释放约 5.5GB）。
> 理由：MuMu 自带**搜狗输入法（锤子版）**——用户可以直接打中文，
> 不用像 AVD 那样靠 ADBKeyboard 注入。
>
> **本机实测偏差（2026-12-31）**：`C:\Program Files\Netease\MuMu\nx_main` 不存在，
> 开始菜单、注册表与 16384/7555 端口都没有 MuMu 痕迹。本次 v0.0.160 冒烟临时使用
> 机器上已有的 `ascensalis_api35`（headless，800×1600）完成；正式验收仍需回到具备
> MuMu 的环境复验，不能把 AVD 当作长期替代。

- **管理工具**：`C:/Program Files/Netease/MuMu/nx_main/MuMuManager.exe`
  - `control --vmindex 0 launch` / `shutdown` / `restart`
  - `info --vmindex 0` 看状态（`is_android_started`）
- **adb**：`C:/Program Files/Netease/MuMu/nx_main/adb.exe`（**用 MuMu 自带的这份**，
  不要用 SDK 里的——两边的 server 会打架）
  - 连接：`adb connect 127.0.0.1:16384`（端口来自
    `vms/MuMuPlayer-15.0-0/configs/vm_config.json` 的 `nat.port_forward.adb.host_port`）
  - 之后所有命令都带 `-s 127.0.0.1:16384`
- **实例**：index `0`，Android 15，机型伪装 **vivo S18 Pro**（`V2344A`），
  内存 6GB / CPU 6 核 / GPU Adreno 740
- **launcher**：`app.lawnchair`（AOSP 官方 Lawnchair，不是国产 launcher）——
  所以图标蒙版行为与 AOSP 一致
- **分辨率**：默认横屏 2560×1440。**要竖屏**先切：
  ```
  adb -s 127.0.0.1:16384 shell settings put system accelerometer_rotation 0
  adb -s 127.0.0.1:16384 shell settings put system user_rotation 0
  ```
- **中文输入法**：`com.sohu.inputmethod.sogou.chuizi`（默认已配好，用户直接打中文；
  **不需要** ADBKeyboard 注入那套）
- app 包名 `com.mistakebook`

**常用命令**：
```powershell
$adb = "C:\Program Files\Netease\MuMu\nx_main\adb.exe"
$dev = "127.0.0.1:16384"

& $adb connect 127.0.0.1:16384
& $adb -s $dev install -r app/build/outputs/apk/debug/app-debug.apk
& $adb -s $dev shell am start -n com.mistakebook/.MainActivity
& $adb -s $dev shell screencap -p /sdcard/s.png
& $adb -s $dev pull /sdcard/s.png .\shot.png
& $adb -s $dev shell input tap <x> <y>
& $adb -s $dev shell input swipe <x1> <y1> <x2> <y2> <ms>
& $adb -s $dev shell "logcat -d -t 200"
```

**MuMu 的坑**：
- `keyevent 3`（HOME）**不回桌面**——应用会把它吃掉。用
  `am start -a android.intent.action.MAIN -c android.intent.category.HOME` 回桌面。
- 截图是 1440×2560（竖屏后），坐标按这个算，别拿缩略图坐标盲点。
- 「添加到桌面」首次启动会弹「要发送到桌面吗？」，点「允许」。
- MuMu 是**全新实例**，没有旧数据（测试要用旧数据得自己造）。

### 网络（用户长期挂 VPN 的场景）
- 宿主机系统代理 `127.0.0.1:7900`（curl 加 `--proxy http://127.0.0.1:7900 --ssl-no-revoke`）；环境变量里的 `HTTPS_PROXY=127.0.0.1:7897` **是坏的**——git push / API 调用显式 `-c http.proxy=http://127.0.0.1:7900`
- **原则（用户原话）：MinerU/商汤等国内服务必须直连，只有 git 这类国外服务才走代理。** app 内 `NetworkRouter.DIRECT_HOSTS` 已含 mineru 全系 + `sensenova.cn` + 国内大厂；新增国内供应商记得加进名单
- GitHub API：`GH_TOKEN` 环境变量（取法 `powershell -NoProfile -Command "[Environment]::GetEnvironmentVariable('GH_TOKEN','User')"`）
- **git push 卡住不动的真正原因（2026-12-23 踩过）**：不是网络慢，是 **git-credential-manager 弹了图形化认证框**——后台跑的命令没人点按钮，就一直挂着（挂 20 分钟才超时，报 `fatal: User cancelled dialog.`）。
  绕过办法：用 `gh` 的 token 直接打认证头，不用凭据管理器：
  ```powershell
  $tok = gh auth token
  git -c credential.helper= -c "http.extraheader=Authorization: Basic $([Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("x-access-token:$tok")))" push origin main
  ```
  另：设 `GIT_TERMINAL_PROMPT=0` / `GCM_INTERACTIVE=never` 能让挂起变成立刻报错（但那样就没凭据了）——**先用 `gh auth status` 确认 token 存在，再走上面的 extraheader 路径**。

### API Key（全部见 `local/keys/api-keys.md`）
- 已配置进模拟器 app：MinerU（拍题 OCR）、商汤（对话主渠道 + OCR 视觉槽）、Tavily（搜索）；资料库 embedding 已移除，旧偏好键保留但不再使用
- 已知坑：**商汤 flash 免费档 tpm/rpm 极小 → 429 是账号配额问题**；OpenRouter 免费上游偶发 502（换 nemotron-3 型号）

### 明文 DataStore 注入（配 key 的快捷法）
加密项（*_profiles_json、mineru_api_key 等）必须走 app UI；**明文项**可直接改文件：
1. `adb root` → pull `/data/data/com.mistakebook/files/datastore/mistakebook_settings.preferences_pb`
2. python 追加 protobuf 条目（map 语义后者覆盖；顶层 `0a <len>` map entry、key=field1、Value{field5:string}；varint 写法参考会话脚本）→ push 回
3. `chown u0_a152:u0_a152` + `chmod 600` + `chcon u:object_r:app_data_file:s0:c152,c256,c512,c768`（以文件原属主为准，先 stat）
4. `am force-stop` + 重启 app

## 4. 代码要领（近期改动集中地 + 高频坑）

- **左滑三处统一**（`ui/common/SwipeReveal.kt`）：`SwipeActionBlock`（共享块）+ `swipeActionTileShape()`（四角全圆 16dp）+ `SwipeActionGap=0.dp`（紧贴拼贴）+ `SwipeRevealCoordinator`（互斥：同列表同时只开一行，页面销毁自动收回）。**叠画已废弃**（用户给了设计图：「）（这样的两个都是完整图形的拼贴」）；块顺序必须主操作在左、危险操作在右。契约测试：`SwipeActionGeometryTest`、`ChatToolsTest.历史行左滑露出三个动作`
- **抽屉手势**：对话历史抽屉（ModalNavigationDrawer）内的行拖动必须 `enabled = drawerOpen`（否则抢抽屉开合手势 =「拉出卡住」）；右滑已收起行 → `closeDrawer()` 移交
- **聊天快捷动作（v0.0.160）**：只剩 `PHOTO / TRANSLATE / GRADE` 三项，作文批改并入 `GRADE`；`ChatTool` 不再有 `manual` 入口。模型工具里保留 `plot_function`（本地精确绘图、SVG 内联卡片），不得重新引入任何 AI 生图工具或渠道。
- **发送回底（v0.0.160）**：`ChatUiState.sendEpoch` 是「用户按了发送」的唯一信号——`latestMessageKey` 在发送当帧还是上一轮回答，不能拿来判断。`AutoScrollCoordinator` 的 `LaunchedEffect(sendEpoch)` 必须无条件 `scrollToItem(0)`，并监听 `viewportSize` 变化在跟随态下重新贴底；用户上翻历史时仍不抢滚动。
- **右滑看图手势（v0.0.160）**：原题预览层必须自己挂 `pointerInput(previewing, imageRevealPx)`：横向占优时 `consume()`，左滑松手只 `close()`；纵向占优不消费，让列表滚动。根因是 `SwipeActionBlock` 在禁用态仍用 `clickable(enabled = false)` 保留 pointerInput 命中节点，透明层叠在预览图上吞掉左滑后冒泡给门户 `HorizontalPager` 跳到背单词；现在禁用时不挂 `clickable`。三处 SwipeReveal 仍各自持有独立 `SwipeRevealCoordinator`。
- **大图资源（v0.0.160）**：`drawable-nodpi/badge_*.webp` 与 `brand_emblem_dark/light.webp` 是 lossless WebP（102 张，源 PNG 备份只在构建机临时目录，不进仓库）；新增徽章请先按原 PNG 命名放同目录再转码，不要改 `R.drawable.*` 引用。`coil-svg` 已删除（SVG 走 WebView）。改动资源后必须 `clean assembleDebug` 再量体积：增量打包会在 `resources.arsc` 后留下约 9.8 MB 零填充洞，clean 包比增量包小约 9.8 MB。
- **拍题识别 Key**：`RecognitionEngine.mineruMarkdown` 读 key 的顺序 = 激活渠道 profile.apiKey 优先、`settings.mineruKey` 兜底——**新加识别路径都要走这个顺序**，否则复现「配了 Key 却报没配」
- **资料库检索**（2026-12-28）：`LibrarySearch` 直接读取正文做本地连续关键词检索，不再发 embedding 请求；扫描 PDF 跳过，不自动 OCR。`PdfPageRenderer` 仍由拍题 PDF 导入使用，`library_chunks` 表和数据库版本 13 保留以兼容旧数据
- **会话数据安全**（v0.0.130）：chat_sessions **禁止整行 @Update**（并发丢更新）——一律定向 UPDATE（DAO 内注释有因）；归档清理双闸 `archivedAt < :before AND updatedAt < :before`；归档会话来信自动解归档
- ChatHistorySheet 抽屉：`ModalNavigationDrawer` + BackHandler 优先关抽屉
- Compose 高频坑（CI 翻过车）：awaitEachGesture 受限作用域不能直调挂起函数（snapTo 包 scope.launch）；stringResource 只能组合期调（onClick 协程里先 hoist）；AndroidView factory 只跑一次（用 remember+SideEffect 中转）；@Serializable 加字段带默认值
- GitHub API 返回的 shell 变量带 `\r`：比较前 `tr -d '\r'`
- **桌面图标（v0.0.159 定稿）**：**水墨山峰**（去掉外层 3D 银框）。前景是 `drawable-nodpi/ic_launcher_foreground.png`（米白底黑墨山）与 `drawable-night/`（炭黑底浅墨山，另一张手作徽章）两份位图，432×432 画布。**下文「生图」指离线素材生成脚本，不是 App 内功能；App 内 AI 生图已在 v0.0.160 移除。**
  - **launcher 怎么裁（实机测出来的，别凭直觉改）**：launcher 不是简单裁中央 72dp 视窗，而是**按前景层的内容做自适应缩放**。第一版把徽章缩到中央 288×288、四周留底色 → 实机缩成「大方块里的小徽章」（只占 48dp 里的 35dp）。**所以前景必须全幅不透明**（四周用底色补齐，与背景层同色），launcher 才不缩放；山景本体缩到画布 80% 居中，蒙版切到的正是那圈底色。
  - **为什么去掉银框**：留着必然变成「框中框」（launcher 一定会再裁一次）。
  - **为什么不做透视矫正**：银框圆角半径无从精确测出，实测的矫正结果反而把画面拉歪。改为只内缩 20px，残留弧边约 17px，图标尺寸上看不出来。
  - 底色必须与徽章自身底色一致（浅 `#F6F2EC` / 深 `#24272E`），否则 launcher 背景层与前景之间有色差接缝。
  - 重新生成：`python scripts\make_launcher_icon.py --apply`（详见 `scripts/make_launcher_icon.md`）
  - 契约测试：`LauncherIconContractTest`（钉「全幅不透明 / 有山景 / 山居中不贴边 / 边缘非银灰 / 底色一致 / 通知小图标不许用位图 / 通知剪影必须连通」）
  - **为什么不能塞整幅徽章进去**：launcher 会用自己的蒙版再裁一次 → 「框中框」；圆形蒙版下四角全丢。
  - **为什么不能从徽章裁内景**：徽章是圆角矩形，正方形裁切必然在四角带框弧；透视矫正能去掉，但山体细节在 288px 下会发虚。
  - **为什么不用几何绘制**：纯几何画 A 丢掉了水墨质感，用户明确不要那种机械感。生图能出笔触感。
  - **生图提示词必须写死的几条**（不写模型就跑偏）：「顶部是尖锐顶点，往下分成两条斜边，中间留空」+「云带从左斜边贯穿到右斜边」+「保留明显的钢笔皴法笔触（粗笔触、块面分明）」+「不要细到看不清的碎线」+「不要外框/边框/容器/投影」+「主体占 64%，四周留白 ≥13%」。详见 `scripts/make_launcher_icon.md`
  - 重新生成：`$env:SENSENOVA_KEY="..."; python scripts\make_launcher_icon.py --apply`
  - **生图跑偏的三种典型表现**（都实测撞过，靠提示词逐条堵）：
    1. 画成**完整三角形的山**（没有 A 的两撇空隙）→ 必须写「顶部尖锐顶点，往下分成两条斜边，中间留空」
    2. **云带只在一半**（A 的横杠断了）→ 必须写「从左边斜边贯穿到右边斜边」
    3. 画成**纯剪影**（丢了水墨味，用户嫌丑）→ 必须写「保留明显的钢笔皴法笔触（粗笔触、块面分明）」
  - **缩放必须按 alpha 包围盒**：生图模型不保证留白，主体常常顶到画面边缘；
    靠提示词赌留白靠不住，要按实际 alpha 包围盒缩到视窗内
  - 契约测试：`LauncherIconContractTest`（钉「居中 / 不越界 / 边缘非银框 / **A 字形空隙** / 底色固定纯白 / 明暗形状一致 / 通知小图标不许用位图 / 通知剪影必须连通」）
- **通知小图标只取 alpha 通道**（颜色一律染成系统色）：**绝不能拿位图照片当小图标**——实心不透明的图会变成一块实心方块蒙版，通知栏里显示成空心方块。必须用纯剪影矢量：`ic_stat_generating` / `ic_stat_review` / `ic_stat_pomodoro`
  - 剪影还必须**连通**：24dp 下碎片造型会糊成一团（`ic_stat_pomodoro` 的萼片下两角要压进果身里）
  - 想改矢量先本地栅格化核对形状再装机，别靠装机后看通知栏——那一步反馈太慢。`LauncherIconContractTest` 里有一套纯 Kotlin 的 path 解析 + 栅格化，可以照抄

## 5. 发版流程（用户说「发版」时）

1. 全量 `:app:testDebugUnitTest`、`verifyPaparazziDebug`、`:app:assembleDebug` 与 `git diff --check` 全部通过
2. `app/build.gradle.kts` versionCode/versionName 递增（独立 commit）
3. 从发布提交重新构建、运行完整单元测试并验证 APK 元数据与签名
4. push main → 创建并推送 annotated `vX.Y.Z` tag → 核对 tag 指向发布提交
5. 用已登录的 `gh` 核对 Release 与附件；若自动发布产生临时 Release，只保留一个并以本地产物替换附件，再补中文 release notes
6. 关闭对应 issue（修复说明 + APK 链接）

## 6. 当前状态与待办

**历史已完成**（截至 2026-11-07，均已推送；以下不是当前工作区状态）：
- v0.0.131 发布：资料库扫描 PDF OCR 兜底、三处左滑统一叠画、新对话图标、桌面图标铺满
- v0.0.131 后（未发版）：拍题识别 Key 读取修复、抽屉手势让行、左滑改完整图形拼贴 + 互斥协调器、重命名块色系统一、sensenova 直连、缝隙归零
- README 全面重写 + 20 张截图（16 张新版重拍）

**当前发布基线**（v0.0.159）：自动识别与 OCR 精简、固定上下文/防循环默认值、设置分组与视觉 token、对话按钮状态、函数表达式与画布裁剪修复；以 `UI_OPTIMIZATION_REPORT.md` 的最终验证为准。

**当前工作区（v0.0.160，未提交）**：AI 生图全链路删除（设置/聊天/背单词/题目辅助图/海报背景/Anki 导出）、函数绘图改为 `plot_function` 模型工具、左侧快捷动作三项且作文并入题目批改、发送回底与视口变化跟随、输入栏 36dp 视觉/48dp 触控、临时对话虚线气泡、右滑看图后左滑只收起。独立验收修复：`ChatMessageFlusher` 保证工具注入 SVG 在空正文收尾时仍落库，批改只保留 `ChatToolPrompts.GRADE` 一套最终规则，单轮工具调用去重/限次（总 8、`plot_function` 4），旧函数计算器编辑组件与 plotter 文案已清理。最终 clean 构建：release 34,970,632 bytes（v0.0.159 官方 41,287,826 bytes，−15.30%），debug 43,820,171 bytes；完整单测 241 类/1964 例、Paparazzi 17 例通过。证据见本轮交付报告与 `app/src/test/snapshots/images`。

**待办 / 已知问题**：
1. **商汤 flash 429**：账号配额问题——等窗口放行或用户提额后，重跑拍题全流程可入库一道题并补拍 README 的 edit-result / question-detail / print-options / home-questions / upload / final-pdf（这 6 张暂用旧版截图，界面差异极小）
2. 聚合识别失败的 errorKind 一律标 NO_KEY（429 应标 RATE_LIMIT）——小改进未做
3. 识别失败页的「重试」按钮对旧任务有效；批量重试入口没有 UI
4. 模拟器偶发崩溃（WHPX），重启不丢数据
5. `PdfImporter` 无 JVM 单测（要 Robolectric = 新依赖，需用户拍板）

## 7. 工作流（下一批反馈来了照这个走）

1. 逐条确认需求 → 改代码（每任务一个 commit）
2. `compileDebugKotlin` → `localTest` 基线核对 → `assembleDebug` → 装模拟器实机验证（用户看模拟器测试，**每次改完必须保证模拟器是最新构建**）
3. 用户验证通过 → 按需发版（§5）
