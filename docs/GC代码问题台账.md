# GC 代码问题台账

> 用途：记录在 GC（GrandCouncil）代码里发现的问题，供 GC 专员排期修复。
> 建立时间：2026-11-25（zcode 模拟器测试交接，tl1539）。用户指示：「如果发现 GC 代码问题，及时记录到文档」。
> 协作约定：GC 域任务的修复派子对话，不派 zcode（见 `AGENTS.md` 派单纪律）。本文件只记录，修复后请把状态改为「已修」并附 commit。

## 状态说明

| 状态 | 含义 |
|---|---|
| 🔴 待修 | 已确认是缺陷，未修 |
| 🟠 修复中 | 工作区已有改动但尚未提交；行号以当前工作区为准 |
| 🟡 待定 | 需要产品/负责人决定是否算问题、怎么改 |
| 🔵 观察 | 现象确凿但触发条件未完全查清，或依赖外部状态 |
| ✅ 已修 | 已修复，附 commit |
| ⚪ 待清理 | 不影响功能的清理项（死代码、小的效率瑕疵），有空再处理 |

## 问题清单

> 最后核对：2026-11-27 15:3x。
> - **已进发布包**：GC-01~04（commit `ddff33e`，CI 正式包 v0.1.03）——zcode 已在 CI 包上独立实测通过。
> - **已提交但未进任何发布包**：GC-06、GC-07（commit `62a1d3e`，在 v0.1.03 之后；版本号未变，仍是 `0.1.03` / versionCode 4）——zcode 已用该提交的 debug 构建独立实测通过。
> - **待定**：GC-08（向导返回键，等口径）。
> - **zcode 直接修改的一批（20261127）**：用户授权「分析优化 GC…对其中的无风险项展开开发」后，GC-09~15、GC-17~20、GC-23、GC-25、GC-27~30 由 zcode 在分支 `feat-gc-usability-20261127` 上修改并在模拟器上验证，**未合并、未进发布包**。其中 GC-27 是 reasonix 桌面端的设计缺口在 GC 侧的过渡做法，交接文档见该条。详见《GC可用性问题与整改建议-20261127.md》。这是对该分支派单纪律的一次性例外，不是常态。
> - 位置列：GC-01~05 是**发现时**（v0.1.02，commit `1bca1f1`）的行号；GC-06~08 是 `6772b1e` 的当前行号，已逐行核对。各条的修复与实测记录见对应详情节。

| # | 状态 | 问题 | 严重度 | 位置 |
|---|---|---|---|---|
| GC-01 | ✅ 已修 | 扫码页「关闭」「相册」按钮被状态栏盖住点不动 | 高（功能不可用，真机同样复现） | `scan/ScannerActivity.kt:186`、`:193` |
| GC-02 | ✅ 已修 | 展开项目拉会话期间无任何加载反馈 | 中 | `ui/sessions/SessionListViewModel.kt:56`、`:446` |
| GC-03 | ✅ 已修 | 「能力探测 △（旧版 serve）」文案误导 | 低 | `connection/ConnectionTester.kt:261-270` |
| GC-04 | ✅ 已修 | 向导可保存无 token 连接，与编辑器「禁无 token」不一致 | 中（安全口径不一致） | `ui/wizard/WizardScreen.kt:68`、`:296-313`、`:129` |
| GC-05 | ✅ 已验证 | 会话请求超时后是否显示「加载失败」 | 未知→已定案 | 受控实验：45s readTimeout 生效，t+48s 出失败提示 |
| GC-06 | ✅ 已修 | 向导里残留不可达的密码认证代码 | 低（死代码） | `ui/wizard/WizardScreen.kt`（password 链已全删） |
| GC-07 | ✅ 已修 | 同一项目加载期间反复点开会重复发请求 | 低 | `ui/sessions/SessionListViewModel.kt:440-444`（加在飞判断；红绿对照实测通过） |
| GC-08 | 🟡 待定 | 向导里按 BACK 直接退到桌面，已填内容丢失（编辑器对话框无此问题） | 低（体验，待口径） | `ui/wizard/WizardScreen.kt`（无 BackHandler；全仓 BackHandler 命中 0） |
| GC-09 | ✅ 已修·已验 | 接管请求超时（10~20s）比桌面端确认窗口（30s）短——电脑前的人来不及点允许，手机已放弃 | 高 | `repository/SessionRepository.kt` `takeoverSession`；常量 `repository/LeasePolicy.kt` |
| GC-10 | ✅ 已修·已验 | 接管成功（204）后手机仍打不了字——界面与发送检查读的是进页面时的旧快照 | 高 | `ui/sessions/SessionDetailScreen.kt`、`SessionDetailViewModel.kt` |
| GC-11 | ✅ 已修·已验 | 等待电脑确认期间与失败后无任何有用提示；失败原因写进只有空会话才显示的 `error` | 高 | `SessionDetailViewModel.kt` `takeover()` |
| GC-12 | ✅ 已修·已验 | 发送失败被当成成功：`runCatching { repository.submit(...) }` 包住了 Result，`onFailure` 永远走不到 | 高 | `SessionDetailViewModel.kt` `send()`。实测：代理回 500 → 文字回框、消息移除、不转圈、通知条「发送失败：…」 |
| GC-13 | ✅ 已修·仓库层已验 | 审批提交失败被当成成功（同 GC-12 机制）——点了拒绝却没拒成功，卡片已收走 | 高 | `SessionDetailViewModel.kt` `approve()`。**界面上的审批卡片提交未实测**（需构造待审批事件）；仓库层由 `ServeResponseContractTest` 覆盖（204 判成功、409 判失败） |
| GC-14 | ✅ 已修·已验 | 空状态页对已有连接的用户也说「首次使用 / 去添加连接」；且刚建完第一条连接那次启动不会更新 | 中 | `ui/MainScreen.kt` `ChatEmptyHint`。实测：删掉连接→冷启动是「还没有连接任何电脑」；同一次启动里经向导建回连接后主界面变为「打开会话栏」 |
| GC-15 | ✅ 已修·已验 | 会话加载失败页直接显示「HTTP 400 Bad Request」原文 | 低 | `SessionDetailScreen.kt`；`SendGuard.kt` `loadFailureText`。实测：切换会话被拒（400）→「对话没有加载出来。请检查…」，无原文；点「重试」2.6s 后加载出来 |
| GC-16 | ⚪ 待清理 | 「接管并发送」分支在界面上走不到：只读时输入框禁用，用户无法先打字 | 低（死分支） | `SessionDetailScreen.kt` `onSend`（实测复核：只读态输入框 enabled=false，键入无效） |
| GC-17 | ✅ 已修·已验 | 「关于」页许可证写成 Apache-2.0（实为 AGPL-3.0）等 10 余处事实错误 / 内部术语 | 中 | 见《GC可用性问题与整改建议》问题 5。实测：关于页「GrandCouncil v0.1.03 · AGPL-3.0」；设置页、连接列表、连接编辑器内部用语命中 0。残留见 GC-24 |
| GC-18 | ✅ 已修·已验 | **接口声明与服务端不符：6 个写接口成功时在 App 里得到的是「失败」**——serve 成功时只回状态码不带响应体，App 却声明成返回 JSON 对象。以前被 GC-12 的吞失败掩盖；吞失败一修，发送/审批/停止每次成功都提示失败 | 高 | `api/ReasonixApi.kt`（`submit` `cancel` `approve` `answer` `bypass` `deleteSession` 改为 `Unit`）；契约测试 `ServeResponseContractTest`（修复前 10 个里 5 个红） |
| GC-19 | ✅ 已修·已验 | zcode 自己引入又改回：「未运行的项目点开时不发请求」拿掉了手机上**唯一**能启动一个已停止项目的途径（那个请求正是网关懒启动的触发点） | 高（能力倒退） | `ui/sessions/SessionListViewModel.kt` `loadProjectSessions`。实测：点开未运行项目 → 请求照常发出、显示「正在请电脑启动…」、就绪后列出会话；模拟冷启动 50s → 友好失败说法，再点开能接上 |
| GC-20 | ✅ 已修·已验 | **网关模式下从手机上删不掉会话**：删除请求直接用连接本身的配置，没带 `/p/<projectId>/` 前缀，打到网关根被 404 | 高（功能不可用） | `SessionListViewModel.kt` `deleteSession` → `scopedProfile()`；`ScopedProfileTest`。实测：代理日志里请求路径由 `/delete-session` 变为 `/p/<项目>/delete-session`，不再出现「删除失败」 |
| GC-21 | 🔴 待修 | 删除失败的提示只渲染在主列表区（`state.error`），抽屉开着时看不到——删除失败对用户是静默的 | 中 | `ui/sessions/SessionListScreen.kt` 约 211 行（主列表的错误分支）；抽屉内没有对应的显示 |
| GC-22 | 🟡 待定 | 会话行顶部的筛选标签（全部/运行中/待审批/失败/已收藏）在项目视图里**不起作用**（只作用于旧的平铺列表）；且「待审批」的实际筛选条件是「本机持有」，「失败」恒为空 | 中 | `SessionListScreen.kt` `FilterRow`；`SessionListViewModel.kt` `filteredSessions` |
| GC-23 | ✅ 已修·已验 | 「已在手机上使用 / 交还给电脑」卡片常驻画面中央且整卡可点，容易误触 | 中（体验） | 用户 20261127 定：显示约 3 秒后收拢为右上角小图标，点击回到中央。已实现（顶栏小图标，顶栏的文字按钮并入）；`HeldCardTest` + 模拟器 9 项通过。**整卡可点未改**，待定 |
| GC-24 | 🔵 观察 | 内部词「serve」的残留：连接测试的「HTTP xxx——服务异常，请检查 serve 是否正常运行」「连接成功，已确认 Reasonix serve」；会话列表的「本 serve 持有」「被其他进程占用（只读）」 | 低 | `connection/ConnectionTester.kt` 约 160-170 行；`res/values/strings.xml` `sessions_held_me` |
| GC-25 | ✅ 已修·已验 | 会话行长按激活时的反馈不够明显（原有震动、底色变化、副标题提示「左滑查看操作」；用户 20261127 要求长按要有交互效果） | 低（体验） | `ui/sessions/SessionListScreen.kt` `SwipeRevealItem`：激活时卡片缩到 97%、向左探出 20dp。截图取证：按住 0.9s 与 2.9s 一致，松手恢复，静止状态像素读数与改动前相同 |
| GC-26 | 🟡 待定 | 会话行的「收藏 / 删除」入口没有常驻提示，用户得先知道可以长按 | 低（可发现性） | `SessionListScreen.kt` `SwipeRevealItem`。是否加首次使用的引导，待定 |
| GC-27 | ✅ 已修·已验 | **电脑端的确认框 30 秒没人应答按「拒绝」处理——电脑前没人时，手机永远接管不了**。这是 reasonix 桌面端的设计缺口；GC 侧做了过渡：超时后在通知条上提供「仍然接管」，走协议里已有的强制通道（会中断电脑端正在进行的任务，所以让用户点一下并写明后果）。电脑端明确点了拒绝的不提供 | 高（「人不在电脑前，拿手机接着聊」走不通） | `SessionDetailViewModel.kt` `takeover(force)`；`SendGuard.kt` `shouldOfferForceTakeover`；`SessionRepository.takeoverSession` 的 `force` 参数。交接文档：reasonix 全局工作区 `docs/reasonix/handoff/GC-远程接管设计缺口-交接reasonix-20261127.md` |
| GC-28 | ✅ 已修·已验 | **接管的 202 应答被当成已接管**：电脑端点了允许、但电脑上还有回合在跑时，服务端回 202 让客户端轮询，GC 原先直接显示「已在手机上使用」。现在按约定轮询到终态，期间提示「电脑端已同意接管，正在等电脑上正在进行的任务结束…」，完成后才解锁输入。**真实流程实测又发现**：reasonix 当前构建的状态接口在主场景下不带轮询字段（`serve.go` 的 `status` 一处提前返回），所以加了兜底——状态里没字段时改看会话列表里目标会话的持有状态（`other` 还在等、`me` 已完成、空闲不算） | 高 | `repository/TakeoverPoll.kt`；`SessionRepository.takeoverSession` / `awaitTakeover`；`api/ReasonixApi.kt` `takeoverSessionRaw` / `takeoverStatus`。`TakeoverPollTest` 11 个 + 契约测试 7 个 |
| GC-29 | ✅ 已修·已验 | 只能在手机上查看的项目（如 Global）接管 / 发送时显示英文原文（网关回 501「virtual project supports…」）。现在显示「这个项目目前只能在手机上查看，还不能在手机上接管和发送」 | 低 | `SendGuard.kt` `VIRTUAL_PROJECT_VIEW_ONLY_TEXT`、`sendFailureMessage`、`takeoverFailureMessage` |
| GC-30 | ✅ 已修·已验 | **会话列表太满**：18 个项目每个占一整行（通常 16~17 个未运行），项目里的会话平铺。用户 20261127 要求 GC 侧做项目分组和会话分组。现在：Global 置顶 → 运行中的项目（按电脑端配的分组）→ 未运行的项目收成一行「未运行的项目（N）」默认收起；分组标题可收起；项目里的会话按「今天 / 昨天 / 更早」分组，日期组可收起 | 中（体验） | `ui/sessions/ProjectSections.kt` `projectSections`；`SessionListScreen.kt` `DeviceProjectList` / `projectWithSessions`；`SessionListViewModel.kt` `toggleSection` / `toggleStoppedSection` / `revealProjectSections`。`ProjectSectionsTest` 11 个。收起状态只在本次运行里记得，未持久化 |

---

## GC-01 扫码页「关闭」「相册」按钮被状态栏盖住点不动

**状态**：✅ 已修（commit `ddff33e`，v0.1.03 `ac1f55a`）　**发现**：2026-11-25　**发现时版本**：v0.1.02（commit `1bca1f1`）

**现象**：扫码页（相机预览）左上「🖼 相册」、右上「关闭」两个按钮点击无响应。编辑器对话框里的按钮都正常。

**根因**（针对 commit `1bca1f1` 的代码）：`targetSdk = 37`（`app/build.gradle.kts:14`）下系统强制 edge-to-edge，内容绘制到系统栏底下且不可关闭。`ScannerActivity` 没有任何 insets 处理：

- 根 `Box(Modifier.fillMaxSize().background(Color.Black))` 没有 `statusBarsPadding()`
- 两个 `TextButton` 用 `Modifier.align(Alignment.TopEnd / TopStart).padding(8.dp)` 贴顶

结果按钮 bounds 的 y 范围是 22~137，而状态栏高 128px——按钮主体嵌在状态栏区域，触摸被状态栏窗口接收，只有最下缘约 9px 可点。

对照：`MainActivity.kt:60` 调了 `enableEdgeToEdge()`，且各页面都用 Scaffold 自动避让，所以其它页正常。全仓 `setContent` 入口共 2 个，`ScannerActivity` 是唯一没有 insets 处理的。

**证据**（模拟器 grandcouncil_avd，1080x2400 / density 420，修复前）：

状态栏高度：`adb shell cmd overlay lookup android android:dimen/status_bar_height` → `128.0px`

| 按钮 | bounds | 点击 y | 结果 |
|---|---|---|---|
| 关闭 | `[907,22]–[1059,148]` | 85（语义树中心） | 无响应 |
| 关闭 | 同上 | 130（下缘） | 回到 MainActivity |
| 相册 | `[21,22]–[213,148]` | 85（语义树中心） | 无响应 |
| 相册 | 同上 | 130（下缘） | 弹出系统照片选择器 |

**修法**（已提交 `ddff33e`）：给两个按钮的 modifier 各加 `.statusBarsPadding()`——

- `ScannerActivity.kt:186` 关闭按钮：`Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)`
- `ScannerActivity.kt:193` 相册按钮：`Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)`

只避让按钮、不避让根 Box，相机预览仍然全屏铺底。

**遗留的小问题**：页面底部居中的提示文字「将连接二维码对准取景框…」仍是 `Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)`，没有避让导航栏。因为留了 96dp，在常见机型上应该不会被手势条盖住，但不是由 insets 保证的。

**验收标准**：扫码页两个按钮的语义树 `bounds.top` ≥ 状态栏高度（本机 128px）；点语义树中心即生效。

**排除的假设**：不是 PreviewView 消费触摸，也不是 Compose hit-test 问题——语义树里两个按钮的点击容器都是 `clickable: true`，事件绑定正常。

---

## GC-02 展开项目拉会话期间无任何加载反馈

**状态**：✅ 已修（commit `ddff33e`，v0.1.03 `ac1f55a`）　**发现**：2026-11-25　**发现时版本**：v0.1.02

**现象**：在会话栏点开一个项目后，展开标记（▾）立刻出现，但在会话列表返回之前，项目下方是空白的——没有「加载中」提示。

**代码事实**（针对 commit `1bca1f1`）：

- `SessionListViewModel.loadProjectSessions`：进入时只设置 `expandedProject = key`，没有设置任何 loading 状态
- `SessionListScreen` 展开后三选一——有错误显示「⚠ 加载会话失败」；无会话显示「该项目暂无会话」；否则显示会话行。没有「正在加载」这一态
- `SessionRepository.kt:43-47`：会话列表请求用 45 秒专属超时（注释说明是为慢速链路预留）

**影响**：慢速链路或服务端响应慢时，用户点开项目后最长会看到约 45 秒空白，无法区分「在加载」和「出错了」。

**实测**（修复前）：

| 项目状态 | 表现 | 证实方式 |
|---|---|---|
| 有会话 | 4~6 秒内展开并显示会话行（实测 7 条） | 实测 |
| 0 会话 | 显示「该项目暂无会话」 | 实测 |
| 请求进行中 | 空白，无提示 | 代码事实 |
| 请求超时/失败 | 代码上应显示「⚠ 加载会话失败」 | **未实测**，见 GC-05 |

**修法**（已提交 `ddff33e`）：

- `SessionListUiState` 新增 `sessionsLoading: Set<String>`（**采纳下文边界情况建议改 Set**，并发拉取互不覆盖）
- 进入时 `+ key`，成功/失败时 `- key`
- `SessionListScreen` 读取 `key in state.sessionsLoading`，在错误分支之后、空会话分支之前显示「加载会话中…」

**验收标准**：点开任意项目后立即出现加载提示；请求结束后（成功 / 失败 / 空）提示消失并被对应内容替换；加载期间切换到另一个项目，两个项目的状态互不干扰。

**⚠️ 当前修法里的一个边界情况**（读代码推演得出，未实测；提交前建议处理）：

`sessionsLoading` 是单个 `String?`，同一时刻只能记一个项目。在「A 加载中 → 点 B → B 先返回 → A 后返回」的顺序下会出问题：

| 步骤 | 动作 | `sessionsLoading` |
|---|---|---|
| 1 | 点 A | `"A"` |
| 2 | A 未返回，点 B | `"B"`（覆盖了 `"A"`） |
| 3 | B 先返回，`:453` 清掉 `"B"` | `null` |
| 4 | A 的请求仍在进行，但已无标记 | `null` |
| 5 | 用户切回 A，`:440` 发现未加载，重新请求 | `"A"`（自愈） |

`:452` 的注释「期间切换到其他项目时不清别人的」只覆盖了「A 的回调晚于 B 的赋值」这一种顺序，没有覆盖「B 的回调早于 A 的回调」。后果是步骤 4 的窗口期里 A 没有加载标记，且 A 会被重复请求一次（步骤 5）；不影响数据正确性，属于体验瑕疵。

**可选处理**：**已采纳**——`sessionsLoading` 改为 `Set<String>`，进入时 `+ key`，结束时 `- key`，UI 判断 `key in state.sessionsLoading`（commit `ddff33e`）。

---

## GC-03 「能力探测 △（旧版 serve）」文案误导

**状态**：✅ 已修（commit `ddff33e`，v0.1.03 `ac1f55a`）　**发现**：2026-11-25

**现象**：连接测试第四层显示「△ 能力探测：服务端未提供能力宣告（旧版 serve）——新增能力入口将隐藏，既有功能不受影响」，但服务端其实是新版。

**根因**（针对 commit `1bca1f1`）：`ConnectionTester.kt` 里 `GET /capabilities` 返回 404 或 405 时，一律显示「旧版 serve」。

**实际情况**：本机 18789 是 servepool **网关根**（`servepool.json` 里 `enabled: true`，进程 `reasonix-desktop v1.38.3-20261124-2208`）。网关根只提供 `/manifest`、`/status` 和 `/p/<id>/…`；`/capabilities` 在根上不存在。宿主机侧实测（同一 token）：

| 路径 | 网关根 | 带 `/p/<id>/` 前缀 |
|---|---|---|
| `/manifest` | 200 | — |
| `/status` | 200 | 501 |
| `/capabilities` | 404 | **501** |
| `/sessions` | 404 | 200 |

所以 404 的含义是「连到了网关根、端点不在这里」，而不是「服务端版本旧」。

**修法**（已提交 `ddff33e`）：按 `profile.projectId` 是否为空分流文案，**已按建议删掉「填项目 ID 后可按项目探测」引导**（网关对 `/p/<id>/capabilities` 返 501，走不通）。`projectId` 为空时显示：

> 服务端未提供能力宣告（旧版 serve，或当前连的是 servepool 网关根）——新增能力入口将隐藏，既有功能不受影响

~~（此段历史建议已全部采纳，见上「修法」）~~ 原建议三要点：①去掉「填项目 ID 后可按项目探测」（已删）②不再把网关 404 归因为「旧版 serve」（已分流）③网关场景能力探测需 serve 侧代理 `/p/<id>/capabilities`（属 reasonix serve 侧，未做，客户端暂不引导）。

---

## GC-04 向导可保存无 token 连接，与编辑器「禁无 token」不一致

**状态**：✅ 已修（commit `ddff33e`，v0.1.03 `ac1f55a`，采口径方案）　**发现**：2026-11-25

**背景**：提交 `8e2249b`（tl1539③）的说明是「认证固定 TOKEN 禁无 token……删 authMode/密码选择器」，实际只改了编辑器（`ProfileEditorDialog`）这一侧。

**代码事实**：

- 编辑器 `ui/connections/ConnectionScreen.kt:244` 注释「认证固定 TOKEN（不再提供无 token/密码方式）」，保存按钮需名称、URL、token 均非空才可点
- 向导 `ui/wizard/WizardScreen.kt:68` 默认 `AuthMode.TOKEN`，但第 2 步仍可选认证方式；第 3 步 `:296-313` 按选择显示 Token 框或「serve 密码」框，选「无认证」则都不显示
- 向导第 4 步 `:129` 保存的唯一条件是测试各层 `success` 均为 true——而能力探测层是「信息层永不判失败」，所以只要前三层通过就会保存

**实测**：向导第 2 步界面显示「无认证 / Token / 密码」三个选项（模拟器 v0.1.02）。

**影响**：两条「新建连接」入口的安全口径不一致。向导路径可以存下无 token 或密码认证的连接。

**入口关系**：首次使用的「➕ 添加连接」按钮和会话栏底部「🧭 向导」走向导；「远端连接」页右下角的 FAB「添加连接」走编辑器。两个入口的按钮文案相同（都是「添加连接」），走的是不同界面。

**处理**（已提交 `ddff33e`）：按用户 20261122 口径「不再允许无 token 认证」统一——向导 `authMode` 改 `val = AuthMode.TOKEN`（不可变），第 2 步删认证方式选择器（改为提示「认证方式：令牌（在下一步粘贴）」），第 3 步「下一步」加 token 非空校验。与编辑器口径一致。

---

## GC-05 会话请求超时后的表现未获实测证实

**状态**：✅ 已验证（2026-11-25 10:5x 受控实验定案：**完全不回态下 45s readTimeout 生效，失败提示正常显示**）　**发现**：2026-11-25

**受控实验**（GC 专员，慢响应代理 `tmp/gc05_slow_proxy.py`：本地 18999→18789，对 GET `/sessions` 完全不回、其余转发）：

- 环境：模拟器 grandcouncil_avd + v0.1.03 CI 包，连接 `http://10.0.2.2:18999`，代理日志确认 `/p/SillyTavern/sessions → HANG`
- **计时复测**：点开项目 t+16s 未出、t+32s 未出、**t+48s 出现「⚠ 加载会话失败：timeout」**——与 45s readTimeout 吻合（32~48s 窗口内触发）
- 结论：**readTimeout 生效、onFailure→projectErrors→UI 失败提示链路完整**；凌晨观察的「3 分钟无失败提示」在受控环境下不复现（当时实验对象不确定）
- 未覆盖第二态（周期字节致 readTimeout 不触发）：真实 serve 对 /sessions 无 partial 响应行为，属理论边缘，不追加 callTimeout
  - **zcode 补证（2026-11-27）**：这个判断有实测支撑。宿主机侧直接请求 `/p/<id>/sessions`，响应带 `Content-Length`、没有 `Transfer-Encoding`，是一次性发完的完整 JSON，不是分块也不是流式。所以服务端在挂住期间不会发部分字节，`readTimeout` 能被正常触发。不追加 `callTimeout` 合理。

**原观察记录（保留供参考）**：

**已知**（代码事实）：
- `SessionRepository.kt:43-47` `listSessionsForProject` 用 `runCatching`，超时会进 `onFailure` 并写入 `projectErrors`，UI 应显示「⚠ 加载会话失败：…」
- `HttpClientFactory.kt:41-43` 超时配置是 connect / read / write 各取 `timeoutMs`（会话列表为 45 秒），**没有 `callTimeout`**（总时长上限）

**没查清的**：2026-11-25 凌晨的一次测试里，曾观察到某个项目展开后长时间空白、没有出现失败提示。但事后复查发现：
- 当时**没有核实点中的是哪个项目**，实验对象不确定，不能作为证据
- 当时宿主机侧有 5 个实例的 `/p/<id>/sessions` 请求超时不返回（18 个实例里 17 个处于 stopped 状态）；几小时后复测，18 个实例全部正常返回（17 个 running）。**那次的超时与实例处于 stopped 状态同时出现，之后没能复现**

~~（下述凌晨观察的「既未证实也未否定」状态已被上文受控实验取代）~~

**一个未经证实的可能机制**：`readTimeout` 计的是相邻两次收到数据之间的间隔。如果服务端在请求挂住期间仍有数据包陆续到达，`readTimeout` 不会被触发，请求可以一直挂着。是否真的发生，需要网络层日志才能确认。

**建议的验证方法**：用调试代理让 `/p/<id>/sessions` 的响应延迟超过 45 秒（分别试「完全不回」和「周期性发少量字节」两种），点开该项目，记录从点击到出现「加载会话失败」的时间。如果远超 45 秒或永不出现，再考虑加 `callTimeout`。

**附：关于「实例 stopped 时 `/sessions` 要等很久」——结论已于 20261127 下午更正，下面的「服务端缺陷」说法作废**

> **更正（2026-11-27 15:xx，读桌面端代码后）**：网关对已停止的项目是**按需懒启动**的，不是缺陷。`internal/servepool/gateway.go` 的 `handleProxy` 对任何 `/p/<id>/…` 请求都先调 `Manager.Open(id)`——注释原文「ensures the project's serve is running… blocks until the serve is ready or the spawn times out」，默认启动超时 30 秒；之后每次请求都会给实例续命，空闲后由网关回收。所以下面的交叉表只说明了一件事：**stopped 实例的第一个请求要等冷启动**（实测 30.4 秒才返回），客户端超时短于它就表现为「超时」。原文「挂住不返回……对调用方是最差结果……根因在 serve 侧」「serve 侧应该快速返回错误码还是先拉起来」的讨论都建立在误判上，作废。
>
> 另一个副作用也在这里如实记录：**那几次「并发探测全部 18 个实例」的测量，等于请网关把 16 个停止的项目全部拉了起来**。原文「11-25 上午 17 running」很可能就是探测造成的，不是自然状态变化。教训：交叉表只能证相关，定因要读实现。
>
> 对 GC 的影响不变——点开一个未运行的项目要等半分钟上下，需要把这段等待解释清楚（已做，见 GC-19）。注意**这个请求本身就是手机上唯一的启动途径**。

**原记录（保留，数据有效，解释以上面的更正为准）**

zcode 宿主机侧实测（2026-11-27 00:00 前后，同一时刻并发探测全部实例，每个 10 秒超时；实例状态为请求前现测）：

| 实例状态 | 数量 | 200 正常返回 | 超时不返回 |
|---|---|---|---|
| running | 2 | 2（25~196 ms） | 0 |
| stopped | 16 | 0 | **16** |

状态与结果完全对应，没有例外。再对照前两次测量：

| 时刻 | 实例状态 | stopped 实例的 `/sessions` |
|---|---|---|
| 11-25 凌晨 | 17 stopped / 1 running | 5 个超时（当时未逐个确认其余的） |
| 11-25 上午 | 1 stopped / 17 running | 0 个超时 |
| 11-27 凌晨 | 16 stopped / 2 running | 16 个全部超时 |

**原结论（已作废）**：~~不是偶发——只要实例是 stopped，这个请求就会挂住。~~ 现在的解释见本节开头的更正：stopped 实例的第一个请求在等冷启动。

~~**对 GC 用户的实际影响**：manifest 里有大量 stopped 实例是常态（本机 18 个里通常 16~17 个是 stopped）。用户在会话栏点开一个 stopped 项目，会看到「加载会话中…」转约 45 秒，然后才出「⚠ 加载会话失败：timeout」。~~
→ 仍成立的部分：点开未运行的项目要等冷启动（约 30 秒，电脑忙时超过 45 秒）；GC 现在会显示「正在请电脑启动…」，超时给友好的说法（GC-19）。

~~**这引出一个产品层面的问题（供 GC 线与 serve 线讨论，zcode 不替任何一方定）**：serve 侧 stopped 实例应快速返回错误码还是先拉起来；GC 侧可对 `state == "stopped"` 的项目给出不同呈现。~~
→ 现在剩下的产品问题只有一个：「点开即自动在电脑上启动一个实例」是否符合预期，还是改成显式的「启动」按钮。

~~zcode 没有把这条记成 GC 的缺陷，因为根因在 serve 侧；但上面第二条是 GC 力所能及的改善，是否做由 GC 线定。~~
→ 已按 GC-19 处理（行上标「未运行」、点开照常发请求并把等待解释清楚）。

---

## GC-06 向导里残留不可达的密码认证代码（清理项）

**状态**：✅ 已修（本轮清理，password 链全删：state/调用参数/draftProfile/StepCommand/密码框分支；49/49 测试绿，随下批出包）　**发现**：2026-11-25（读 `ddff33e` 的 diff 时发现）

**现象**：GC-04 修复把向导的 `authMode` 改成不可变的 `val = AuthMode.TOKEN`，功能上已正确。但 `WizardScreen.kt` 里密码认证相关的代码没有一起删，变成了永远走不到的死代码：

| 位置 | 残留内容 |
|---|---|
| `WizardScreen.kt:72` | `var password by remember { mutableStateOf("") }` |
| `WizardScreen.kt:114-117` | 向 `StepCommand` 传 `authMode`、`password`、`onPassword` |
| `WizardScreen.kt:122` | `draftProfile(..., authMode, token, password)` |
| `WizardScreen.kt:170-181` | `draftProfile` 的 `auth` / `password` 参数 |
| `WizardScreen.kt:263-265` | `StepCommand` 的 `authMode` / `password` / `onPassword` 参数 |
| `WizardScreen.kt:295-302` | `if (authMode == AuthMode.PASSWORD) { 密码输入框 }` 分支 |

**影响**：无功能影响——`authMode` 恒为 `TOKEN`，密码分支恒不执行。只是读代码时会产生「向导还支持密码认证」的误解，和 GC-04 要消除的口径不一致是同一类问题。

**建议**：把上述参数与分支删掉，`draftProfile` 和 `StepCommand` 去掉 `authMode` / `password` 相关入参。

### GC-06 独立实测（zcode，2026-11-27 00:0x）

验证对象：`6772b1e` 的 debug 构建（本机 `gradlew :app:assembleDebug`，`BUILD_EXIT=0`）。

| 检查点 | 结果 |
|---|---|
| dex 里的「serve 密码」字符串 | 已消失（修复前的包里存在） |
| 向导第 2 步全部可见文本 | 没有「认证方式」选择器，没有「无认证」「密码」字样；只有「认证方式：令牌（在下一步粘贴）」 |
| 向导第 3 步全部可见文本 | 没有「serve 密码」字样 |
| 向导第 3 步的输入框数量 | 1 个（只有 Token 框） |

**回归**：删掉 `password` 参数后，`draftProfile` → 测试 → 保存这条链路没有被打坏——用向导完整走了一遍（填地址、填 token、第 4 步测试四层 ✓✓✓△、「已保存」），正常。

---

## GC-07 同一项目加载期间反复点开会重复发请求（清理项）

**状态**：✅ 已修（本轮按建议采纳：`:440` 判断加 `key in sessionsLoading`，在飞时只切展开目标不重发；49/49 测试绿，随下批出包）　**发现**：2026-11-25（读代码推演，未实测复现）

**现象**：`SessionListViewModel.kt:440` 的缓存判断只看 `sessionsByProject.containsKey(key)`——也就是只认「已成功加载过」。请求还在进行中时，再点同一个项目会再发一次请求。

推演（同一项目 A，请求 R1 还没返回时）：

| 步骤 | 动作 | `sessionsLoading` | 请求 |
|---|---|---|---|
| 1 | 点开 A | `{A}` | R1 发出 |
| 2 | 收起 A（不发请求） | `{A}` | R1 在飞 |
| 3 | 再点开 A，`:440` 缓存未命中 | `{A}`（Set 幂等） | R2 发出 |
| 4 | R1 返回，写入缓存，`- A` | `{}` | R2 仍在飞 |
| 5 | R2 返回，写入相同缓存 | `{}` | — |

**影响**：多发一次重复请求；步骤 4 之后 R2 仍在飞但加载标记已被清。不过此时 R1 已把会话写入缓存，界面上直接显示会话，用户看不出异常。

**未实测**：我试过在模拟器上快速「展开 → 收起 → 再展开」来复现，但抽屉里项目行的顺序每次冷启动都会变，脚本没点中加载慢的那个项目（点到的是 1 条会话、亚秒返回的项目），没有制造出两个请求同时在飞的窗口。所以这条是**代码推演结论，没有运行时证据**。

**建议**：`:440` 的判断加上「或正在加载」——`if (key in sessionsByProject || key in sessionsLoading) { 只切换展开目标; return }`。若想更彻底，可把 in-flight 的 `Job` 存起来，重复点击时复用而不是重发。

### GC-07 独立实测（zcode，2026-11-27 00:0x）——红绿对照闭合

上面「未实测」那一节记录的困难（点不中加载慢的项目）用一个**请求计数代理**解决了：本地起代理（`127.0.0.1:18998 → 18789`），对所有以 `/sessions` 结尾的 GET 请求统一延迟 12 秒并逐条记日志。这样任何一个项目都慢，且不需要知道点的是哪个项目——直接数代理收到的请求数。

对**修复前**（`ac1f55a`，临时 detached worktree 构建）和**修复后**（`6772b1e`）各跑一遍**完全相同**的点击序列（同一项目行，展开 → 收起 → 再展开 → 收起 → 再展开，共 5 次点击、3 次展开）：

| | 修复前 `ac1f55a` | 修复后 `6772b1e` |
|---|---|---|
| 3 次展开点击 → 代理收到的 `/p/<id>/sessions` 请求数 | **3 条** | **1 条** |
| 「再展开」时加载提示 | 有 | 有（在飞标记保留） |
| 首个请求返回后 | 加载提示消失，但另 2 个请求仍在飞（推演的「标记被提前清掉」） | 提示消失，无在飞请求 |

修复前的读数与上面的推演表一致（R1、R2、R3 三个请求；R1 返回即清标记）。**GC-07 现在有运行时证据，红绿两侧都有。**

---

## GC-08 向导里按返回键直接退出，已填内容丢失

**状态**：🟡 待定（是否处理、怎么处理由 GC 线定口径）　**发现**：2026-11-25（zcode 测试时附带发现）　**行为确证**：2026-11-27

**现象**：在连接向导里按系统返回键（BACK），App 直接退到系统桌面。再回到 App 时，向导已经关闭，之前填的内容全部丢失。

**实测**（v0.1.03，模拟器 grandcouncil_avd）：

| 步骤 | 观察 |
|---|---|
| 进向导，走到第 2 步，地址框填入 `http://10.0.2.2:18789` | 步数 = 2，地址框有值 |
| 按 BACK | 前台变成系统桌面（`NexusLauncherActivity`）；**App 进程 pid 不变** |
| 从桌面重新拉起 App | 回到主界面；不在向导里；地址框不存在 |

补充：向导第 1 步按 BACK 同样直接退到桌面。

**代码事实**：

- `ui/wizard/WizardScreen.kt` 全文没有 `BackHandler`。唯一和「返回」有关的是 L150「上一步」按钮（`if (step > 1) step--`）
- **全仓 `BackHandler` 命中数为 0**——不只是向导，整个 App 都没有拦截返回键
- 向导不是独立路由或 Activity，而是 `MainScreen.kt:198` 里的一个分区状态（`section = MainSection.WIZARD`），没有 Navigation Compose 的返回栈。所以 BACK 落到 Activity 的默认行为——`finish()`
- `step` / `baseUrl` / `token` 是向导里的 `remember` 状态，Activity 重建后清空

**对照**：编辑器是对话框（`AlertDialog`），BACK 由对话框消费、只关闭对话框。两个「新建连接」入口在返回键上的行为不一致。

**影响**：用户在第 3 步粘贴完 64 位 token 后误触返回键（手势导航的边缘滑动很容易触发），得从头再来一遍。属体验问题，不涉及数据安全。

**备选处理**（由 GC 线定）：

| 方案 | 改动 | 效果 |
|---|---|---|
| A | 向导里加 `BackHandler`：第 2~4 步返回时 `step--`，第 1 步返回时调 `onDone()` 退出向导 | 返回 = 回上一步（内容保留）；第 1 步返回 = 退出向导。与「上一步」按钮行为一致 |
| B | 在 A 的基础上，当已填内容非空且即将退出向导时先弹确认 | 防误触丢内容，多一次交互 |
| C | 不处理 | 维持现状。全 App 本来就没有返回键拦截，单独给向导加可能显得不一致 |

倾向性说明（仅供参考）：A 改动最小、最不容易出错，也符合「返回 = 撤销上一步」的常见预期。但如果 GC 线认为返回键行为应该全 App 统一设计，那就属于更大的话题，不适合只改向导。

---

## 独立实测验证（zcode，2026-11-25 07:3x）

GC-01~04 的「已修」状态已由 zcode 在 CI 正式包上独立验证。

**验证对象**：`GrandCouncil-v0.1.03.apk`（GitHub Release `v0.1.03`，CI workflow success，34,127,882 字节）。

**包的真实性**：本机没有可直接调用的 JDK，`apksigner` 跑不起来，所以没有做离线验签。改用系统行为佐证：

- 直接对 v0.1.02 做覆盖安装（`adb install -r`）→ `Success`
- 签名摘要升级前后一致（`dumpsys package` 的 `signatures:[9277681c]`）
- `versionCode` 3 → 4、`versionName` 0.1.02 → 0.1.03，`firstInstallTime` 保持不变（数据保留）

Android 会拒绝签名不同的覆盖安装，所以这同时说明 v0.1.03 与 v0.1.02 是同一把 CI key 签的，老用户可以直接升级。

| # | 验证方法 | 结果 |
|---|---|---|
| GC-01 | 进扫码页，点两个按钮的语义树中心 | ✅ 通过。「关闭」文本 bounds.top 由 58 → 186，下移 128px（=状态栏高度）；点中心 (983,212) 回到 MainActivity。「相册」点中心 (117,212) 弹出系统照片选择器。修复前同样的中心点击两键都无响应 |
| GC-02 | 冷启动后点开一个有会话的项目，连续采样 | ✅ 通过。t+3.0s、t+5.5s 两次采样都读到「加载会话中…」，t+8.1s 消失并显示会话 |
| GC-03 | 对现有连接点「测试连接」 | ✅ 通过。第 4 层显示「服务端未提供能力宣告（旧版 serve，或当前连的是 servepool 网关根）——…」，走不通的引导语已删；前三层 ✓✓✓ |
| GC-04 | 走向导第 2、3 步 | ✅ 通过。第 2 步的认证方式选择器已消失，显示「认证方式：令牌（在下一步粘贴）」；第 3 步 token 为空时「下一步」`enabled=false`，点击后仍停在第 3 步；填入 token 后变为 `enabled=true` |

**没能从界面上验证的一点**：GC-02 改用 `Set<String>` 后，「A 加载中 → 点 B → B 先返回」时 A 的加载标记是否保住。界面只显示**当前展开**的那一个项目的加载提示（`expandedProject` 是单值），A 被收起后即使标记还在也看不到。这一条是**读代码确认**的：`:446` 用 `+ key`、`:453`/`:460` 用 `- key`，集合运算下 B 的回调不会清掉 A 的标记，原先单值版本的问题已不存在。

**升级后的回归**：现有连接配置在覆盖升级后保留；连接测试四层结果与升级前一致。

**未覆盖**：真机；相机实际扫码；剪贴板回填；tunnel 地址。GC-05（超时后的表现）本次没有构造慢响应环境，仍未验证。

---

## 附：测试方法备注

供后续在模拟器上复测这些问题的人参考。

- **读界面**：用 UI Automator 语义树（`uiautomator dump`）。GC 页面里 emoji 在语义树中是 HTML 实体（如 `&#128247;`）。
- **系统栏高度**：`adb shell cmd overlay lookup android android:dimen/status_bar_height`
- **输入框回读**：长输入（如 64 位 token）后必须 dump 回读并逐字比对；命令返回成功不代表输入正确。分两段各 32 字符输入实测无丢失。
- **键盘遮挡**：输完内容直接点对话框底部按钮（如「保存」）会点不到——输入法还开着，键盘盖住了下半屏。先按 BACK 收键盘（输入法开着时 BACK 被输入法消费，不会关闭对话框），再点按钮。可用 `dumpsys input_method` 里的 `mInputShown` 判断键盘状态。
- **同地址连接会合并**：`ConnectionProfile.mergeByIdentity`（任务 542）按 scheme + host + port 合并，同地址新建的连接会更新原条目而不是新增。
- **ScannerActivity 未导出**：`android:exported="false"`，`adb shell am start` 会被拒绝，只能从界面进入（远端连接 → 添加连接 → 扫码）。

---

## zcode 20261127 批次（GC-09~30）：怎么验的、遗留什么

**验证方式**：分支 `feat-gc-usability-20261127`，debug 构建装在模拟器 `grandcouncil_avd` 上。App 经本地测试代理（`127.0.0.1:18998`）连真实网关；伪造项目用合成 id `zcode-fake-project`，该前缀下全部由代理本地应答，对真实网关只读。最终包（15:29 构建）上七组脚本一次跑完，63 项通过；各项读数见《GC可用性问题与整改建议-20261127.md》4.3。单测全量 129 个全绿。

**过程中被验证拦下的问题**（都在提交前修掉，没有合并出去）：

- GC-18：修「吞失败」之后，成功路径集体变成了假失败
- GC-19：「未运行项目不发请求」砍掉了手机上唯一的启动途径
- GC-20：删除请求没带项目前缀，网关模式下删不掉会话

**测试对真实环境的影响**：见问题文档 4.5（测试流量拉起过 `ai-passport` 实例，已由网关自动回收；没有会话被创建或修改）。

**遗留与待定**：GC-08、GC-16、GC-21（删除失败在抽屉里看不到提示）、GC-22（筛选标签在项目视图里失效）、GC-24（「serve」残留）、GC-26（长按入口没有常驻提示）；GC-23 的后半（卡片展开时整卡可点）。设计取舍见问题文档 4.4 与第五节。

**第二批（用户当天下午拍板的两项）**：GC-23（卡片 3 秒后收拢成顶栏右上角的小图标）和 GC-25（长按反馈更明显）已实现；最终包上九组场景重跑通过，单测 134 个全绿。

**第三批（用户当天定：设计缺口 GC 端先做过渡，写交接文档留给 reasonix）**：GC-27（没人确认后的「仍然接管」）、GC-28（接管 202 的轮询，含状态接口不带轮询字段时的兜底）、GC-29（只读项目的文案）。交接文档在 reasonix 全局工作区 `docs/reasonix/handoff/GC-远程接管设计缺口-交接reasonix-20261127.md`。**这一批里契约测试拦下了两个会直接影响真机的错误**：「电脑端持有 → 还在等」这一支没有等待上限（会永远转圈）、「判断不了」被映射成了「完成」（没接管成功却显示已持有）——见问题文档 7.2。

**交接给 reasonix 的事项**（详见交接文档）：确认框超时改成允许；把 202 的轮询约定写进协议文档；产品决策——排除范围（整个项目实例）是否改成对话级、桌面端加「收回」；虚拟项目 Global 补上接管 / 发送 / 新建。reasonix 改完之后 GC 要跟着改的地方也列在交接文档里（窗口常量、等待提示文案、可以删掉的过渡分支）。

**第四批（用户当天定：「项目分组和会话分组 GC 侧先做再测试」）**：GC-30。项目分区（Global 置顶 → 运行中的 → 未运行的项目收成一行、默认收起）、分组标题可收起、项目里的会话按「今天 / 昨天 / 更早」分组。单测 `ProjectSectionsTest` 11 个。

**交接给 reasonix 的事项**（详见交接文档第四节的立项清单 R1~R6，第五节是联调场景）：R1 状态接口补上轮询字段（先做，改动最小）；R2 查清并修正「点了允许之后没有让出」；R3 确认框超时改成允许（依赖 R2）；R4 把应答约定写进协议文档；R5、R6 两个产品决策。reasonix 改完之后由 zcode 联调，GC 要跟着改的地方也列在交接文档里。

**测试脚本与场景清单**：场景定义见《GC-e2e测试场景清单》（约 50 个场景，含未覆盖项）；原型脚本留档在 reasonix 全局工作区的 `tasks/gc-e2e-测试原型/`，没有进本仓。
