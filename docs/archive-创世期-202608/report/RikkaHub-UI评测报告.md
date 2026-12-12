# RikkaHub（改造版）UI/交互评测报告 vs GrandCouncil

> 评测日期：2026-08-14
> 评测对象：
> - 参考实现 A：`rikkahub-universal.apk`（改造版，包名 `excp.rikkahub`，对接 Reasonix serve）+ 模拟器实机操作
> - 参考实现 B：`rikkahub-src`（原版 RikkaHub 源码，Material You / Compose，UI 层约 6 万行 Kotlin）
> - 被测实现 C：GrandCouncil（`app/src/main/kotlin/com/grandcouncil/remote/`，UI 层 4362 行）
> 环境：Android 模拟器 emulator-5554（1080×2400），serve 运行于宿主机 `reasonix-cli.exe serve --addr 0.0.0.0:8788`

---

## 0. 架构前提（先读这段）

两者不是同一架构，评测差距时必须带着这个前提：

| | RikkaHub 改造版 | GrandCouncil |
|---|---|---|
| Agent 运行位置 | **本地**（手机端 agent + LLM API，key 配在 App 内） | **远端**（只是 serve 的客户端，key 在服务器） |
| 聊天通路 | 手机直接调 LLM API（OpenAI/Anthropic/DeepSeek 兼容） | 手机 → serve REST/SSE → 服务器引擎 |
| 会话数据 | 本地 Room 数据库 | serve 端会话文件（`%APPDATA%\reasonix\projects\...\sessions\*.jsonl`） |
| 审批/工具调用 | 本地 agent 直接执行（改造版已去掉大部分） | serve 端执行，App 只展示审批卡片 |

**含义**：改造版"美"在客户端富交互（多供应商、assistant 体系、本地历史），GrandCouncil 的目标是"把 serve 会话体验做薄客户端化"，**功能不必照抄，但视觉语言、反馈密度、动效质感应当对标**。

---

## 1. 改造版 UI/交互亮点盘点（模拟器实测 + 源码佐证）

### 1.1 会话列表页（serve 模式核心页）

实测元素（截图 02）：
- 顶栏：`●` 状态点 + 标题「全部设备（2）」+ 刷新按钮 + 「＋ 新建」
- 搜索框（占位「搜索会话…」）
- 筛选标签行：**全部 / 运行中 / 待审批**（状态漏斗）
- 连接分组头：`http://10.0.2.2:8788  ●在线（10）`、`NAS-Reasonix  ●在线（4）`（每组显示在线数）
- 会话项：标题 + 元信息「今天 03:36 · 1 轮 · 当前」（相对时间 · 轮数 · 当前标记）
- 底部操作条：收藏会话 / 删除会话
- 底部导航三栏：**Chat with AI / ⚙ 配置 / 🤖 向导**（emoji 图标）

源码佐证（原版 ConversationList.kt）：
- 列表用 `LazyColumn + Paging`（分页加载）；`DateHeaderItem`（日期分组头，`labelLarge + Bold + primary 色`）、`PinnedHeader`（置顶分组）、`Modifier.animateItem()`（增删移动动画）、**当前会话自动滚动定位**（`LaunchedEffect` 找当前项 `scrollToItem`）、空状态用 `surfaceContainerLow` 圆角卡片。

### 1.2 聊天页（serve 会话）

实测元素（截图 09）：
- 只读保护弹窗：「该会话正被桌面版等其他进程使用（只读保护）。请先在占用它的设备/窗口关闭该会话，再回来重试。」+ 重试按钮（对应 serve `heldBy` 状态）
- **上下文用量条**：`上下文 4%（44.199k / 1000.0k tokens）`（实时展示 serve context）
- 输入栏左侧 **⚡ YOLO** 审批模式徽标（三档切换入口）、🎤 语音、「回复或输入指令…」占位、↑ 发送

源码佐证（原版 ChatPage.kt / ChatInput.kt）：
- `ModalNavigationDrawer`（竖屏）/ `PermanentNavigationDrawer`（横屏 ≥1100dp 永久抽屉，自适应大屏）
- 输入栏：**haze 毛玻璃**（`HazeBlurStyle.Material3` blurRadius 12dp，可开关 `enableBlurEffect`）；容器 shape `largeIncreased`，**键盘弹出时底部两角变直角贴合 IME**（`WindowInsets.isImeVisible` 动态 shape）；1dp `outlineVariant` 半透明描边
- 工具栏：模型选择器、搜索模式（Web Search）、推理等级按钮（仅 REASONING 模型显示）、附件（Add01 图标）、**ASR 语音**（haptic 触觉 + 起止音效，`asr_start/asr_stop` 预加载）
- 发送交互：短按发送；**长按发送不回答**（`onLongSendClick` → `answer=false`）；加载中按钮变「取消」（`onCancelClick`）；无模型时 toast「请先选择模型」
- 消息：头像分列（assistant 左 / user 右，`ChatMessageAssistantAvatar` + `ChatMessageUserAvatar`）；操作按钮 `AnimatedVisibility(slideInVertically+fadeIn)`；动作 Sheet（编辑/删除/分享/fork/收藏/翻译/Web 预览）；**消息字号可缩放**（`fontSizeRatio`）；翻译折叠展示

### 1.3 配置页（远端连接）

实测元素（截图 03）：
- 连接卡片：名称 + 副行「Reasonix · 局域网直连 · http://10.0.2.2:8788」+ 行内三个操作 **测试连接 / 编辑 / 删除**
- 底部悬浮 **+ 添加连接**；右上角设置入口

### 1.4 向导（4 步，截图 04-08）

- 顶栏：「连接向导 · 第 1 步 / 共 4 步」+ **步进指示器（●●●○）**
- 1/4 连接方式：6 张单选卡片（局域网直连/节点小宝/花生壳/Tailscale/frp 自建/自定义），每张带示例地址占位（`http://192.168.1.100:8787`、`https://xxx.iepose.cn`…），选中态 `●` 圆点
- 2/4 地址认证：Base URL 输入框（带示例 placeholder）+ 认证方式单选（无认证/Token/密码）
- 3/4 启动 serve：**命令代码块**（`reasonix serve --addr 0.0.0.0:8787`）+「复制命令」按钮 + 推荐路径提示文案
- 4/4 测试保存：**分步诊断结果**（✓ 设备网络 / ✓ 网络可达 / ✓ 协议握手 / ✓ 已保存），每步独立文案

### 1.5 主题系统（源码佐证，改造版/原版共用的"美"的来源）

- `RikkahubTheme`：三档颜色模式（SYSTEM/LIGHT/DARK）+ **Material You 动态取色**（Android 12+，`dynamicColor`）+ **AMOLED 纯黑模式**（背景强制 0xFF000000）+ 状态栏/导航栏图标明暗适配
- `CustomTheme`：HCT 色彩空间 + TonalPalette + TONAL_SPOT 变体，primary/secondary/tertiary 三色自定义
- **8 套预设主题**（presets/：Autumn/Black/Claude/Minimal/Ocean/Sakura/Spring…）
- **`MaterialExpressiveTheme` + `MotionScheme.expressive()`**（Material 3 Expressive 动效体系）
- `LocalOverscrollFactory = null`（禁用系统默认 overscroll，交互更干净）

### 1.6 Assistant 体系（原版，截图 10-13）

- 抽屉：用户头像/昵称/问候语、Search Chats、Chat History、底部 Assistant Settings / Menu / Favorites / Statistics
- Assistant 详情：Basic Settings（头像/名称/Tags/**Workspace 绑定**/Use Assistant Avatar/Chat Model）、Prompts、Extensions、Memory、Custom Request（自定义请求头/体）、MCP
- 模型选择 BottomSheet：搜索框 + 空态提示「No available AI providers, please add in settings」

---

## 2. 差距对比（C vs A/B）

### 2.1 视觉层

| 维度 | RikkaHub（A/B） | GrandCouncil（C） | 差距 |
|---|---|---|---|
| 主题体系 | Material You 动态取色 + 8 预设 + AMOLED + Expressive 动效 | 4 套预设（映射 TUI 色板）× 明暗，手写 ColorScheme | **中**：色板语义正确但无动态取色/纯黑/动效体系 |
| 输入栏 | 毛玻璃（12dp blur）+ 1dp 描边 + IME 贴角 + 工具栏 | 纯色 surface + 标准 OutlinedTextField | **大**：无层次、无质感、无 IME 适配 |
| 消息气泡 | 头像分列 + 富文本排版 + 操作按钮动画 | 简单 Surface 气泡（user=primary / ai=surfaceVariant），无头像 | **大**：视觉单调，长文阅读体验一般 |
| 列表项 | 日期分组头（Bold primary）+ 置顶分组 + 间距 8dp | 按天分组（groupByDay）+ Card | **小**：已有分组概念，样式细节待提升 |
| 反馈密度 | toast + 触觉 + 音效 + 分步诊断 | 文字提示为主 | **中** |
| 图标 | HugeIcons 全家桶 | material-icons 基础集 | **小** |

### 2.2 交互层

| 交互 | RikkaHub | GrandCouncil | 差距 |
|---|---|---|---|
| 会话筛选 | 全部/运行中/待审批 标签 | FilterRow 已有（全部/运行中/待审批） | **小**（功能对齐） |
| 连接管理 | 卡片内 测试/编辑/删除 | ConnectionScreen 已有 | 小 |
| 向导 | 4 步 + 步进器 + 命令复制 + 分步诊断 | 4 步 + 分步诊断（✓/✗ 文本） | **小**（缺步进器/复制按钮） |
| 长按/滑动 | animateItem + Swipe 动作 | SwipeRevealItem 已有（长按激活 400ms） | 小 |
| 审批模式 | ⚡ YOLO 徽标入口 | ApprovalModeMenu 已有（顶栏 ⚡） | 小 |
| 只读保护 | 弹窗 + 重试 | 输入栏只读提示（「只读会话（发送将接管）」） | **中**：无显式弹窗说明 |
| 上下文用量 | 输入栏上方用量条 | 用量面板已有（P2） | 小 |
| 语音 | ASR 触觉+音效 | VoiceInputButton（基础） | 中 |

### 2.3 细节差距汇总（按"肉眼可见的美丑"排序）

1. **输入栏质感**：毛玻璃 + 圆角容器 + 描边 + IME 贴角，是手机聊天 App "高级感"的第一来源；当前 C 是标准 TextField，差距最直观
2. **消息头像与气泡层次**：A 有头像/模型徽标/操作栏，C 无头像；同一屏内 C 显得"平"
3. **动效**：A 用 Expressive motion + animateItem + 进出场动画；C 基本无动效（仅抽屉滑入）
4. **空态/引导**：A 空态是圆角卡片文案；C 空态已有三入口（不错），但视觉平淡
5. **状态反馈**：A 的 toast/触觉/音效三件套；C 以文案为主
6. **主题**：C 的 4 套主题映射 TUI 是优点（延续桌面语义），但缺少动态取色与 AMOLED 选项

---

## 3. 问题定位（用户提问）

### 3.1 为什么会话列表会重复显示会话（已定位根因）

**结论：serve 的 `GET /sessions` 把 `-recovery-` 恢复副本当成独立会话返回，App 未过滤。**

证据链：
1. 模拟器会话列表显示 4 条「清理 Git 历史中的敏感文件」（31 轮×3 + 40 轮×1）、4 条「分析 RikkaHub 模拟器运行问题」（均 1 轮）
2. 直接调 serve API：`GET http://127.0.0.1:8788/sessions` 返回 10 条，其中 **8 条是 `-recovery-` 变体**（`20260813-062811.983325200-session-73891ecdd8fa-...-recovery-<hash>.jsonl` 等）
3. 会话目录 `%APPDATA%\reasonix\projects\d--1.workspace-grandcouncil\sessions\` 下存在大量 recovery 副本（主文件 + `.events.jsonl` + `.conflicts.jsonl` 三件套；「清理 Git 历史」主文件已不存在，只剩 4 个 recovery 链副本）
4. recovery 副本的产生机制：Reasonix 会话冲突/恢复流程（serve 与桌面端并行操作同一会话时产生副本），属正常保护机制；**问题在列表接口没有过滤 `-recovery-` 文件名**

修复建议（按端）：
- **serve 端（根治）**：`GET /sessions` 跳过文件名含 `-recovery-`（及 `.trash/`）的文件
- **App 端（兜底）**：渲染前过滤 name/path 含 `-recovery-` 的条目；或按会话前缀聚合只留轮数最大者
- **数据清理**：把多余 recovery 副本移入 `sessions/.trash/`（保留最近一个即可，1.2MB~6.5MB/个）

### 3.2 模拟器里填的 key 下次需要重填吗（结论：不需要）

- Android 模拟器（AVD）的用户数据**默认持久化**：普通关闭/重启模拟器、App 被杀（force-stop）都不清数据；只有启动时加 `-wipe-data` 或删除 AVD 才会清空
- RikkaHub 配置存本地 DataStore（源码 README 确认），连接配置（10.0.2.2:8788、NAS-Reasonix）在 force-stop 后依然保留（本次实测验证）
- 本次操作中**尚未在 App 内填写 DeepSeek key**（向导里填的是 serve 连接地址；DeepSeek key 是给 RikkaHub 本地 agent 用的，与 serve 无关）——若后续填入，同样持久化

---

## 4. 改进建议清单（指导开发端更新）

### P0（一屏内最直观的"美丑"差距，优先）

1. **输入栏重构**（对标 ChatInput.kt）：
   - 圆角大容器（`largeIncreased`）+ 1dp 半透明描边 + 悬浮感（阴影或毛玻璃）
   - 键盘弹出时底部两角变直角贴合 IME（`WindowInsets.isImeVisible` 动态 shape）
   - 工具栏并入输入栏：审批模式徽标（已有 ⚡）+ 语音（已有）+ 更多
2. **消息气泡加头像**：assistant 头像（模型/assistant 徽标）+ user 头像，气泡内 padding 与圆角统一；长文 maxWidth 限制
3. **列表动效**：会话列表项加 `animateItem()`（增删移动动画），当前会话自动滚动定位
4. **上下文用量条视觉化**：改为输入栏上方细进度条（非纯文本），颜色随占比变化（<50% primary / >80% warn）

### P1（反馈与细节）

5. **只读保护弹窗**：参照改造版（heldBy 检测 → 弹窗说明 + 重试），替代目前输入栏单行提示
6. **向导增强**：加步进指示器（●●●○）+「复制命令」按钮（ClipboardManager）+ 命令代码块样式
7. **触觉反馈**：发送/取消/审批操作加 haptic（`LocalHapticFeedback`，阈值 400ms 已调优可复用）
8. **空态美化**：会话空态/错误态用 surfaceContainerLow 圆角卡片 + 图标 + 主操作按钮（对齐改造版空态卡片）

### P2（主题与长期）

9. **AMOLED 纯黑选项**（dark 模式背景强制纯黑，`0xFF000000`）——OLED 手机观感提升明显
10. **Expressive 动效**：接入 `MotionScheme.expressive()`（依赖 material3 新版，需评估版本）
11. **动态取色**（可选）：Android 12+ 提供"跟随壁纸"主题开关（`dynamicColor`）
12. **会话重复过滤**（见 3.1，属 bug 修复也应排期）

### 不建议做（架构差异，避免照抄）

- 本地 agent / 本地会话库（本月目标已明确：不开发本地聊天）
- 多供应商体系（serve 已统一模型管理）
- Assistant 自定义体系（prompts/extensions/memory/MCP 由 serve 端管理）

---

## 5. 附：评测素材

- 截图：`temp/report/screenshots/`（14 张，01-14 编号对应上文引用）
- 源码引用：
  - `rikkahub-src/app/src/main/java/me/rerere/rikkahub/ui/theme/Theme.kt`（主题入口）
  - `.../ui/theme/CustomTheme.kt`（HCT 动态取色）
  - `.../ui/pages/chat/ChatPage.kt`（聊天页骨架）
  - `.../ui/components/ai/ChatInput.kt`（输入栏：毛玻璃/IME 贴角/ASR/长按发送）
  - `.../ui/components/message/ChatMessage.kt`（消息：头像/操作动画/动作 Sheet）
  - `.../ui/pages/chat/ConversationList.kt`（会话列表：Paging/日期头/animateItem）
- 被测端：`GrandCouncil/app/src/main/kotlin/com/grandcouncil/remote/ui/`（Theme/MainScreen/SessionListScreen/SessionDetailScreen/WizardScreen 等）

## 6. 遗留问题（本次未覆盖）

- 改造版「新建会话」流程卡在 `Checking info…` → 后报 Google 服务错误（模拟器无 Google Play 所致，与 serve 无关，不影响评测结论）
- 真实聊天流式输出/工具调用/审批全链路未实测（serve 会话被桌面端占用为只读，新建流程受 Google 服务阻塞）——建议在真机或有 Google Play 的模拟器上补一轮
