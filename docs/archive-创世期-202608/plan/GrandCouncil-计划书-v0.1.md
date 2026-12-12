# 项目计划书：GrandCouncil — 手机端多 agent 编排客户端

> 版本：v0.1（草案）  
> 日期：2026-08-12  
> 状态：待评审

---

## 1. 项目背景与目标

### 1.1 背景

用户需要在手机上获得类 Claude 手机版的体验：

1. **手机端本地 agent**：手机本身能跑 agent（bash 等工具）——**v1 不做**（见 1.3），从零实现时仅保留基础聊天能力
2. **远程 Reasonix 会话**：App 内切换到远端 Reasonix（电脑/NAS），查看和使用全部会话，体验接近桌面版（聊天、审批、历史、rewind/fork/summarize、Goal、Todo）
3. **编排层愿景（2026-08-13 用户确认，长期目标）**：最终对标 **Paseo**（多 agent 编排平台）——手机端通过 agent **编排多台设备上的多个会话**（跨设备并行/接力/汇总），而非局限于控制单台设备；**开发路线从远程控制起步，编排为终局**（v1 远程控制 → v2 多 agent → v3 编排层）

已评估的替代方案及否决原因：

| 方案 | 否决原因 |
|:---|:---|
| IM 机器人（飞书/微信/QQ） | 单会话模型，无法查看/管理远端全部会话；体验碎片化 |
| 手机浏览器访问 serve | 非原生体验，无系统通知、无离线、交互受限 |
| 纯 PWA 壳 | 仅是 WebView 包装，达不到"接近桌面版"的交互目标 |

### 1.2 目标

**从零开发**（Kotlin/Compose），实现 **Remote Reasonix 模式**（2026-08-13 决策：不 fork rikkahub-agent，避免 AGPL 传染，见 1.4）：

- [x] ~~本地 agent 模式（rikkahub-agent 既有能力）~~ → **v1 不做**，见 1.3
- [ ] 远程模式：连接远端 `reasonix serve`，完整会话管理（列表/查看/切换/删除）
- [ ] 远程模式：聊天、工具审批、rewind/fork/summarize、Goal、Todo 面板
- [ ] 会话完成后系统通知（本地推通知，无需服务器）
- [ ] 多远端配置（电脑、NAS、多项目）
- [ ] **多穿透方式支持**（定位：面向所有 Reasonix 用户而非仅自用）：连接层抽象 + 内置节点小宝/花生壳/Tailscale/frp/LAN 五种方式预设 + 连接向导/诊断（2026-08-13 用户确认）
- [ ] **多 agent 接入路线**（2026-08-13 用户确认）：**v1 只接 Reasonix；v2 接入 MiMo Code（小米）**——主打国产 harness/model 生态（差异化定位，见 1.6）
- [ ] **编排层（远期 v3，对标 Paseo）**：手机端编排多设备多会话——跨设备并行任务、会话接力、结果汇总（2026-08-13 用户确认愿景，详见 3.1）
- [ ] **商业模式**（Obsidian 模式，2026-08-13 用户确认）：官方托管隧道订阅 + 插件市场（远期），自建/免费方案完全兼容（见 5.3）

### 1.3 非目标（v1 不做）

- 不做 iOS 版（Kotlin 生态，后续可评估 KMP）
- 不做远端文件浏览器（serve 协议无此能力，用 SSH 客户端替代）
- 不做多用户/团队协作
- **不做穿透服务本身**（App 不内嵌 frpc/Tailscale 客户端、不提供中转服务器）：穿透是"用户侧基础设施"，App 只负责连接层（Base URL + 认证 + 测试 + 向导），把各方式配置步骤做成帮助文档内置
- **v1 不做手机端本地 agent**（80+ 设备工具、Shizuku、Workflows、Telegram Bot）：与 rikkahub 差异化定位，避免 AGPL 传染；如远期需要，从零实现或仅连接开源 MCP 工具

### 1.4 许可证与代码来源决策（2026-08-13 用户确认）⚠️ 重要

**决策：不 fork rikkahub-agent，从零开发，选择宽松协议（候选：Apache-2.0 / MIT）**

| 对比 | fork rikkahub-agent | 从零开发 |
|:---|:---|:---|
| 协议 | **AGPL-3.0**（继承上游，无法改） | 自选 Apache-2.0/MIT ✅ |
| 付费功能 | 付费功能源码必须公开（AGPL 无商业例外） | 无限制 ✅ |
| 插件市场 | AGPL 传染插件生态受限 | 自由（可混开源/闭源插件） ✅ |
| 官方隧道服务 | 服务端若复用 App 代码触发 §13 源码义务 | 服务端独立协议 ✅ |
| 开发成本 | 低（复用 80+ 工具/UI） | 中（Remote 核心是新建，工作量相近） |
| 需要的功能 | 本地 agent 我们用不上 | 只做 Remote 模式，更聚焦 ✅ |
| 商标 | RikkaHub 名称受限 | 全新品牌 ✅ |

**结论**：AGPL 的 copyleft 会传染到付费功能、插件市场、隧道服务三个营收点，与商业模式冲突；而我们要的 Remote 模式（连接层+会话+聊天 UI）本来就是新写代码，rikkahub 的复用价值主要在用不上的本地 agent 功能。**从零开发 + Apache-2.0 是正确选择。**

**合规注意**：从零开发可以"参考" rikkahub 的功能设计和 UI 模式（思想不受版权保护），但**不得复制其代码文件/结构**（复制代码即使改名也是衍生作品）。建议：不 clone 其仓库进本项目，开发中不参考其源码，仅参考功能列表/截图。

**协议选择**：Apache-2.0（推荐，含专利授权，适合商业公司）或 MIT（更简）；待 M1 建仓时最终确认并写入 LICENSE。

### 1.5 项目命名（2026-08-13 用户提出，待定）⚠️

**约束**：不绑定 RikkaHub/RikkaHub-agent；不绑定 Reasonix（后续接入 MiMo Code 等国产 agent）；简洁可注册、GitHub 可搜。

候选（按推荐度，2026-08-13 GitHub 撞名实测）：

| 名称 | 含义 | GitHub 同名仓库数 | 优点 | 风险 |
|:---|:---|:---:|:---|:---|
| **AgentFerry** | Agent 渡船/摆渡 | **3** | 意象独特（把 agent 摆渡到手机上）；撞名少；易记 | 需确认商标 |
| **PocketAgent** | 口袋 Agent | **40** | 手机端定位直白；好记 | 略普通 |
| **AgentPilot** | Agent 领航员 | 45 | 驾驶意象；手机控制感强 | 与飞行类 app 语义混淆 |
| **AgentTerminal** | Agent 终端 | **6** | 终端/控制台意象贴切；撞名少 | 略技术向 |
| **NanoAgent-Mobile** | 微型 Agent 移动端 | **0** | 零撞名 | 前缀 nano 与"轻量"绑定 |
| **AgentDeck** | Agent 控制台/驾驶舱 | 112 | 直白表达"多 agent 远程控制" | 同名多，需组合词 |
| **Tether** | 系绳/绑定 | 8（tether-mobile） | 意象贴合"连接远程 agent" | 含义隐晦 |
| **Conductor** | 指挥家 | 69 | 多 agent 编排意象 | 与音乐类 app 撞名 |
| **AgentHub** | Agent 枢纽 | 809 | 通用 | 太泛、撞名极多 |

**✅ 最终定名：GrandCouncil（2026-08-13 用户确认）**
- 意象：军机处/最高议事中枢——"统一指挥多 agent"的编排层定位；中文"军机处"有历史底蕴，英文 Grand Council 庄重
- 撞名实测：GitHub 仅 2 个同名仓库（均为 0⭐ 无关空壳），基本空白
- 品牌延伸：GrandCouncil App / GrandCouncil Cloud / GrandCouncil Relay
- 备选（未采纳）：AgentFerry（撞名 3）、Chancery（撞名 0）、Orchestra-Mobile（编排意象）
- 待办：域名（grandcouncil.dev/.app/.io）、Google Play 包名、商标检索

### 1.6 竞品调研与差异化定位（2026-08-13 联网调研）⚠️ 重要

**结论："手机端远程控制多 agent"方向已有人做过，但 Reasonix 生态的手机客户端仍是空白**。

| 竞品 | Stars | 许可证 | 支持的 agent | 形态 | 差异化差距 |
|:---|:---:|:---|:---|:---|:---|
| **Paseo** (getpaseo/paseo) | 13.5k | 非标准 | Claude Code/Codex/Copilot/OpenCode/Pi | 桌面+手机多 agent 编排平台 | 面向 coding agent；我们的定位是 Reasonix（通用 agent）+轻量客户端 |
| **Harness Remote** (giuliastro) | 271 | Apache-2.0 | OpenCode/PI/OMP/Claude Code | 手机 companion app | 仅 coding agent；无 Reasonix |
| **opencode-mobile** (dzianisv) | 70 | MIT | 仅 OpenCode | Android 客户端（F-Droid） | 单 agent；依赖 Tailscale |
| **C3** (@naarang/ccc) | npm | — | Claude Code/OpenCode/Codex | QR 配对+手机 App | 单机配对；无隧道订阅商业模式 |
| **Keypress** (@keypressai/cli) | npm | — | Claude Code/Codex/Gemini/OpenCode/Copilot | CLI+手机 | 面向开发者 CLI 生态 |
| **Shellular / Cosyra** | 商业 | 闭源 | Claude Code/Codex/OpenCode | 托管云端+手机 | 订阅贵（$29.99/mo）；无自建/免费路径 |
| **Claude Code Remote Control** | 官方 | — | 仅 Claude Code | Anthropic 官方 | 单 agent；锁定 Anthropic |

**我们的差异化空间**：
1. **Reasonix 生态空白**：serve 协议（HTTP/SSE/审批/会话）已有成熟实现（本项目 M0 已验证），但没有任何手机客户端
2. **国产 harness/model 生态（核心定位，2026-08-13 用户确认）**：竞品（Paseo/Harness Remote/opencode-mobile 等）全部服务海外 coding agent（Claude Code/Codex/OpenCode）+ 海外模型；**我们 v1=Reasonix、v2=MiMo Code（小米），服务国产 harness 和国产模型**——Reasonix 是国内开源社区（SivanCola 维护）的通用 agent，MiMo Code 是小米基于 opencode 的 fork + 小米模型
3. **MiMo Code 接入可行性**（2026-08-13 核实）：MiMo Code 有 `serve` 子命令且是 opencode 系（README 确认基于 opencode fork），协议与 Reasonix serve 同构（session/message/event/permission/abort/fork/revert/summarize/todo）→ 一个 AgentAdapter 层可同时支持；且 MiMo 提供免费模型额度，对国产用户友好
4. **Obsidian 模式**：竞品要么纯开源（无商业化）要么纯商业（无自建路径）；我们是"免费开源 App + 可选官方隧道订阅 + 自建第一等公民"
5. **中文生态**：节点小宝/花生壳/局域网等穿透方式内置向导，面向中文用户（竞品仅 Tailscale/ngrok）

**行动**：M1 开发时可参考竞品的连接协议实现（opencode/MiMo serve 协议设计可借鉴），但代码从零写（见 1.4 合规红线）。

### 1.7 工作目录与 GitHub 仓库规划（2026-08-13 用户确认）

**工作目录**：`D:\1.workspace\GrandCouncil`（与 data_platform、video_comprehension 等平级；2026-08-13 定名）

**目录结构**：
```
D:\1.workspace\GrandCouncil\     ← Git 仓库根（GitHub 新建）
├── app\                      # Android App 源码（Kotlin/Compose）
├── docs\                     # 文档（计划书副本/设计/协议笔记）
├── temp\                     # ⚠️ 临时目录：不提交到仓库（.gitignore 排除）
│   └── ref\                  # 参考项目 clone（opencode、MiMo-Code、harness-remote 等）
└── .gitignore                 # 含 temp/
```

**GitHub 仓库**：新建（命名待定，见 1.5；owner 用 Linearl 账号或新组织）；初始 LICENSE=Apache-2.0（1.4 决策）、README、.gitignore（temp/ 排除）

**temp/ref 参考项目清单**（前期 clone，仅供阅读/协议参考，不进入产品代码）：
- `anomalyco/opencode`（MIT，serve 协议参考，197k⭐）
- `XiaomiMiMo/MiMo-Code`（v2 接入目标，opencode 系）
- `giuliastro/harness-remote`（Apache-2.0，多 agent 客户端/ACP bridge 参考）
- `dzianisv/opencode-mobile`（MIT，单 agent 手机客户端功能清单参考）
- `getpaseo/paseo`（AGPL，仅阅读架构，不参考代码——许可证传染）

**合规红线**（1.4 延续）：temp/ref 只做协议/架构阅读；产品代码从零写；AGPL 项目（paseo）只读架构文档，不 clone 源码到 ref 以免误用。

---

## 2. 技术可行性验证（已完成）

### 2.1 serve HTTP 协议确认 ✅

源码 `internal/serve/serve.go`（main-v2 分支）确认 26 个端点：

| 类别 | 端点 |
|:---|:---|
| **SSE 事件流** | `GET /events`（15s keepalive） |
| **会话管理** | `GET /sessions`（列表）、`GET /sessions/{id}`、`POST /new`、`POST /delete-session` |
| **对话** | `POST /submit`、`POST /cancel`、`GET /history`、`GET /context` |
| **审批** | `POST /approve`、`POST /bypass`、`POST /answer`、`POST /tool-approval-mode`、`POST /auto-approve-tools` |
| **历史操作** | `POST /rewind`、`POST /fork`、`POST /compact`、`POST /summarize`、`GET /checkpoints`、`GET /branches` |
| **Goal/Todo** | `POST /goal`、`GET /todos` |
| **系统** | `GET /status`、`GET /models`、`GET /skills`、`POST /plan`、`POST /resume`、`POST /forget`、`POST /extensions/reload` |

**结论**：协议完整覆盖桌面 WebView 能力，原生 App 可直接对接，**无服务器中间层需求**。

### 2.2 认证机制 ✅

- `auth_mode = none | token | password`（`internal/serve/auth.go`）
- token 模式：`?token=...` 参数；password 模式：bcrypt hash（用户 NAS 已配）
- 生产部署必须 `--auth` 开启认证

### 2.2.1 会话独占语义（2026-08-13 实测确认）⚠️ 重要设计约束

实测结论（v1.21.3，`reasonix-cli.exe serve`）：

| 场景 | 行为 |
|:---|:---|
| serve 启动（无 --resume） | 默认无 current 会话，**不抢**桌面版正在用的会话；提交消息进入 serve 自己的新会话 |
| serve `--resume` 无主会话 | 成功抢占 lease（`.jsonl.lease.json` 的 writer_id 变为 serve 进程） |
| serve `--resume` 桌面版活跃会话 | **拒绝**：`this session is in use by another Reasonix process (pid ...); close the other Reasonix window or process first` |
| serve 优雅退出 | lease 释放，桌面版恢复可用 |
| serve 被强杀（taskkill /F） | **lease 文件残留**，桌面版误判会话仍被占用，报 "already open in another window"——需清理残留 lease 或重启桌面版 |

**对 App 的设计约束**：
1. **App 与桌面版不能同时操作同一会话**——会话有单 writer lease（`*.lease.json` + `.lease.lock`）
2. App 连 serve 时应**新建/使用独立会话**（`POST /new`），不要 resume 桌面版正在用的会话
3. 若必须查看桌面版会话：只读查看（`GET /history`/`/sessions` 不碰 lease），不提交消息
4. App 关闭时优雅断开（正常退出会话，不 kill 进程），避免 lease 残留
5. 会话列表 "current" 标记 = 当前绑定会话；App 需区分可写/只读状态并提示用户

### 2.2.2 所有权转移测试（2026-08-13 实测，serve vs 桌面版）

完整四步测试（serve 创建会话 → 断开 → 桌面版接管并发消息 → serve 尝试收回）：

| 步骤 | 操作 | 结果 |
|:---|:---|:---|
| 1 | serve 创建会话并发消息 | ✅ agent 正常响应 |
| 2 | 断开 serve（进程退出） | ✅ **桌面版自动接管 lease**（writer 变 7748，acquired_at=serve 退出时刻） |
| 3 | 桌面版打开会话发消息（不退出标签页） | ✅ turns 1→2，消息写入 |
| 4 | serve `--resume` 尝试获取所有权 | ❌ **被拒绝**：`this session is in use by another Reasonix process (pid 7748, since ...)` |

**核心结论：会话所有权是单向转移，无法从活跃持有者手中抢走：**

```
serve 持有 → serve 退出 → 桌面版自动接管 ✅（自动转移）
桌面版持有 → serve 尝试接管 → 拒绝 ❌（无抢占机制）
```

源码级确认（v1.21.3）：
- `TryAcquireSessionLease`（`internal/agent/session_lease.go:69`）用 **OS 文件锁**（`tryLockSessionLeaseFile`），持有者进程存活时直接返回 `ErrSessionLeaseHeld`
- `SessionLeaseKeeper`（`internal/control/session_lease_keeper.go`）只有 `Rebind`（正常接管）和 `Release`，**没有 force/steal/takeover 选项**
- 唯一释放路径：持有者**主动退出**（优雅关闭）

**对 GrandCouncil 的致命约束（影响产品设计）**：
- 若 App（serve）要操作桌面版正在用的会话，**必须让用户先在桌面版关闭标签页**（释放 lease），否则 App 只能只读
- **远程控制场景需要"释放会话所有权"机制**：否则用户被迫关闭桌面版会话或新建会话，无法无缝切换设备——这是 GrandCouncil 可行性的关键缺口，已向 Reasonix 上游提 feature（**issue [#8745](https://github.com/esengine/DeepSeek-Reasonix/issues/8745)**，PR **[#8749](https://github.com/esengine/DeepSeek-Reasonix/pull/8749)** 已提交待 review）

### 2.3 CORS 与 CSRF 注意 ⚠️

- 默认无 CORS（同源保护）；App 原生 HTTP 客户端**不受 CORS 限制**（非浏览器）→ 无需开启 CORS，更安全
- `csrfGuard` 要求 state-changing 请求带 `application/json` Content-Type → App 必须遵守
- 安全建议：App 用 Bearer token 而非 cookie（serve token 模式返回分享链接含 token）

### 2.4 网络拓扑（零服务器成本）✅

```
手机 App ──┬─ 局域网：http://192.168.x.x:8787（WiFi 内直连）
           ├─ Tailscale/ZeroTier：加密组网，外出可用
           └─ 公网：NAS 8787（已有 v2rayA + password 认证）
```

### 2.5 桌面版不会自动起 serve（2026-08-13 源码确认）⚠️ 重要部署事实

- **桌面版（reasonix-desktop.exe，wails app）不启动 HTTP serve**：`desktop/` 下无 serve 启动代码；`8787` 端口只出现在 `internal/cli/cli.go` 的 serve 子命令默认地址（`--addr 127.0.0.1:8787`）
- 实测：桌面版进程运行中，`netstat` 无 878x 监听
- **结论：GrandCouncil 连接的目标必须是独立常驻的 `reasonix serve` 进程**，不能依赖桌面版自动提供
- 部署形态（二选一，M2 前定）：
  1. **桌面版 + 独立 serve 并存**（推荐开发期）：`reasonix serve --addr 0.0.0.0:8787 --auth password` 常驻；serve 与桌面版共享会话目录，靠 lease 锁防冲突（见 2.2.1）
  2. **仅 serve 无头运行**（推荐部署期）：不装桌面版，serve 作为唯一进程，会话管理全部走 REST/SSE
- serve 常驻方式：Windows 计划任务（登录自启）或 `pm2`（用户已有 pm2 经验）

---

## 3. 架构设计

### 3.1 整体架构

```
┌─────────────────────────────────────────────────┐
│           GrandCouncil (Android App)           │
│  ┌───────────────────────────────────────────┐  │
│  │ Remote Tab（唯一 v1 视图）                 │  │
│  │  ┌────────────────┐  ┌──────────────────┐ │  │
│  │  │ RemoteClient   │  │ 连接层            │ │  │
│  │  │ (Retrofit +    │  │ (ConnectionProfile│ │  │
│  │  │  OkHttp SSE)   │  │  5 种穿透方式)    │ │  │
│  │  └────────────────┘  └──────────────────┘ │  │
│  └───────────────────────────────────────────┘  │
└─────────────────────────────────────────────────┘
         │                          │
         │ HTTPS/HTTP + token        │ 穿透隧道（用户自选）
         ▼                          ▼
   ┌──────────┐              ┌──────────────┐
   │ 手机本地  │              │ 远端 Reasonix │
   │ 无（v1）  │              │ serve :8787  │
   └──────────┘              └──────────────┘
```

> 注：v1 为纯 Remote 客户端，本地 agent 模式不做（见 1.3/1.4）
> **编排层路线图**：v1 单 agent 远程控制 → v2 多 agent（Reasonix + MiMo Code，AgentAdapter 接口已预留）→ v3 编排层（对标 Paseo：跨设备多会话并行/接力/汇总；届时 App 之上增加 orchestrator 层，ConnectionProfile 扩展为 FleetProfile）

### 3.2 RemoteClient 模块设计（新增核心模块）

```
com.grandcouncil.remote/
├── agent/                      # 多 agent 适配层（核心差异化）
│   ├── AgentAdapter.kt         # 抽象：listSessions/submit/stream/approve/abort/todo
│   ├── ReasonixAdapter.kt      # Reasonix serve 实现（26 端点，M0 已验证）
│   ├── MiMoCodeAdapter.kt      # MiMo Code serve 实现（opencode 系，v2）
│   └── dto/                    # 各 agent 协议 DTO（适配层内隔离差异）
├── api/
│   ├── ReasonixApi.kt          # Retrofit 接口（26 端点）
│   ├── MiMoCodeApi.kt          # MiMo Code serve 接口（v2）
│   ├── SseClient.kt            # OkHttp SSE 事件流（通用）
│   └── dto/                    # 消息/事件/会话 DTO
├── connection/                 # 连接层抽象（多穿透方式支持）
│   ├── ConnectionProfile.kt    # 连接配置：id/名称/agentType/穿透type/BaseURL/token
│   ├── ConnectionType.kt       # enum: LAN/Tailscale/节点小宝/花生壳/frp/自定义
│   ├── ConnectionTester.kt     # 连接测试：网络可达→认证→协议握手 三层诊断
│   └── ConnectionGuide.kt      # 各方式内置配置向导文案（面向新用户）
├── model/
│   ├── RemoteSession.kt        # 远端会话模型（agent 无关）
│   ├── RemoteMessage.kt        # 消息模型（含 tool use/审批状态）
│   └── RemoteEvent.kt          # SSE 事件模型（agent 无关）
├── repository/
│   ├── SessionRepository.kt    # 会话列表/切换/删除（经 AgentAdapter）
│   └── ChatRepository.kt       # 提交/流式接收/审批（经 AgentAdapter）
├── ui/
│   ├── SessionListScreen.kt    # 会话列表（搜索/排序）
│   ├── ChatScreen.kt           # 聊天（流式渲染/工具调用展示）
│   ├── ApprovalDialog.kt       # 审批卡片
│   ├── GoalTodoPanel.kt        # Goal/Todo 面板
│   ├── ConnectionScreen.kt     # 连接管理页（增删改/测试/向导入口）
│   └── ConnectionWizard.kt     # 新建连接向导（选 agent→选穿透→填配置→测试）
└── notification/
    └── SessionNotifier.kt      # 完成/审批通知
```

**多 agent 适配层设计要点**（v1 只实现 ReasonixAdapter，接口预留 MiMoCodeAdapter）：
- `AgentAdapter` 接口：`listSessions() / getSession(id) / submit(msg) / streamEvents() / approve() / abort() / fork() / revert() / summarize() / getTodos()`——覆盖 Reasonix 与 MiMo Code serve 的共同协议子集
- `ConnectionProfile.agentType`：`reasonix | mimocode`（v2）；新建连接向导第一步选 agent 类型
- 协议差异在 adapter 内隔离，UI/Repository 层只见 agent 无关的 model
- **MiMo Code 接入**（v2）：`mimo serve` 命令（opencode 系，OpenAPI/SSE 协议），小米模型免费额度；详见 [[mimo-code-research]]

### 3.3 会话管理设计

| 功能 | 实现 |
|:---|:---|
| 会话列表 | `GET /sessions` + `/events` 实时刷新 |
| 会话切换 | `GET /sessions/{id}` 加载 history |
| 删除会话 | `POST /delete-session`（需确认弹窗） |
| 多远端 | 配置文件存储多个远端（名称/URL/token/穿透方式），Tab 内切换 |
| 离线 | 缓存最近会话列表 + 消息（Room），离线可查看已缓存内容 |

### 3.4 审批流程设计

```
App 收到 SSE 审批事件
  → 系统通知（高优先级，横幅）
  → 点通知 → 打开审批卡片（approve/deny/bypass/answer）
  → POST /approve 或 /answer
  → 结果经 SSE 回流 → UI 更新
```

---

## 3.5 内网穿透方案：多方式支持（2026-08-13 调研+用户确认）

**场景**：用户电脑无公网 IP，手机（移动网络）需要连上电脑的 serve 8787。

**产品定位**：App 面向所有 Reasonix 用户，**不绑定单一穿透方案**——连接层抽象为 `ConnectionProfile`（Base URL + 认证 + 方式类型），内置五种方式预设；穿透服务本身由用户自行选择/搭建（见 1.3 非目标）。

### 3.5.1 五种穿透方式对比

| 方式 | 原理 | 需要公网服务器 | 成本 | 固定地址 | 优点 | 缺点 |
|:---|:---|:---:|:---:|:---:|:---|:---|
| **局域网直连** | WiFi 内直连 `192.168.x.x:8787` | 否 | ¥0 | 否 | 零配置、低延迟 | 仅限同一 WiFi |
| **节点小宝** | 托管隧道（玩物科技，`.iepose.cn` 域名），电脑装同账号客户端即组网 | 否 | ¥0 | ✅ | 与绿联 NAS 体验一致、有 Windows 客户端、国密加密、免费 | 依赖服务商；免费版带宽受限 |
| **花生壳** | 托管隧道（贝锐，`.oray.com`/`.hsk.oray.com` 域名），Windows 客户端成熟 | 否 | 免费版限流量 | ✅ | 国内老牌、文档多 | 免费版限 1GB/月流量 |
| **Tailscale** | WireGuard P2P 组网，手机+电脑同账号 | 否 | ¥0 | ✅(100.x) | 加密、零配置、NAT 穿透强 | 国内依赖 DERP 中继可能慢 |
| **frp（自建）** | 自己租 VPS 跑 frps + 电脑跑 frpc | **是（VPS ~¥99/年）** | VPS 费 | ✅(IP:端口) | 完全自控、无服务商依赖 | 需维护 VPS + systemd + 安全组 |
| 自定义 | 任意 HTTPS 地址（cloudflared/ngrok/其他） | 视方案 | 视方案 | — | 通用兜底 | 需要用户自己配置 |

### 3.5.2 App 侧设计（多方式支持的关键）

```
ConnectionProfile {
  id, 名称, type(枚举 5+自定义)
  baseUrl      // http(s)://host:port，如 https://xxx.iepose.cn / http://100.x.x.x:8787
  authMode     // none | token | password
  token        // token 模式值（Keystore 加密存储）
  password     // password 模式值（Keystore 加密存储）
  timeoutMs, 自签名TLS开关（穿透域名证书可选）
}
```

- **对 App 透明**：无论哪种方式，App 只按 Base URL 发起 HTTP/SSE，穿透差异全在 URL 层面；内置方式预设仅为"配置向导 + 帮助文案 + 诊断提示"服务
- **新建连接向导**：选方式 → 按内置步骤引导（每方式一段图文配置说明）→ 填 Base URL/认证 → 连接测试
- **连接测试三层诊断**（ConnectionTester）：
  1. 网络可达（TCP 连通）→ 2. 认证（HTTP 401/403 判断）→ 3. 协议握手（`GET /status` 返回 JSON 确认是 serve）
  失败时给出对应层提示（"无法连接——请检查穿透隧道是否开启" / "认证失败——token 是否正确" / "不是 Reasonix serve 或端口不对"）
- **推荐组合（内置帮助文案）**：
  1. 局域网直连（同 WiFi，开发期主力）
  2. 外出：节点小宝（已有账号/NAS 同款）或花生壳（Windows 客户端成熟）或 Tailscale（免费 P2P）
  3. 自控/开源：frp（自建 VPS）

### 3.5.3 电脑端服务准备（所有方式共用，内置帮助文案）

1. 安装/启动 `reasonix serve --addr 0.0.0.0:8787 --auth password`（见 2.5 部署形态）
2. 选一种穿透方式把 8787 映射出去，得到公网地址
3. 在 App 新建连接填入地址 + 认证信息

### 3.5.4 各方式配置速查（内置向导内容）

| 方式 | 电脑端配置 | 得到的地址 |
|:---|:---|:---|
| 节点小宝 | 装 Windows 客户端同账号登录 → 创建隧道指向 127.0.0.1:8787 | `https://xxx.iepose.cn` |
| 花生壳 | 装 Windows 客户端 → 添加映射内网 8787 | `https://xxx.oray.com` |
| Tailscale | 电脑装 Tailscale 登录 → 手机装 Tailscale 同账号 | `http://100.x.x.x:8787`（Tailscale IP） |
| frp | 租 VPS 跑 frps + 电脑跑 frpc（见 3.5.5） | `http://VPS-IP:映射端口` |
| 局域网 | 无 | `http://192.168.x.x:8787` |

### 3.5.5 frp 自建方案（面向想自控的用户，完整配置）

frp（fatedier/frp，Apache 2.0，v0.67.0）原理：内网电脑主动出站连公网 VPS，手机访问 VPS 端口经隧道转发。

**frps（VPS，Linux）`frps.toml`**：

```toml
bindAddr = "0.0.0.0"
bindPort = 7000
auth.method = "token"
auth.token = "<openssl rand -hex 32 生成>"
allowPorts = [{ start = 6000, end = 7000 }]   # 限制客户端可用端口
webServer.addr = "127.0.0.1"                  # 面板不暴露公网
webServer.port = 7500
```

**frpc（Windows 电脑）`frpc.toml`**：

```toml
serverAddr = "<VPS IP>"
serverPort = 7000
auth.token = "<与 frps 一致>"
[[proxies]]
name = "reasonix"
type = "tcp"
localIP = "127.0.0.1"
localPort = 8787
remotePort = 6787
[proxies.transport]
useEncryption = true    # 链路加密
useCompression = true   # SSE 文本流压缩收益明显
```

- VPS 安全组需放行 7000 + 6787；frpc 用计划任务/NSSM 注册自启
- 安全：`auth.token` 鉴权 + `useEncryption` + serve 自身 `--auth`（frp 只转发不鉴权）

### 3.5.6 安全基线（所有方式共用，写入 M2 验收）

1. 公网访问必须开认证，禁止 `auth_mode=none` 暴露公网
2. App 连接配置支持 `https://` 前缀；穿透域名证书尽量用 HTTPS（节点小宝/花生壳/Tailscale 均自带 TLS；frp 需 `transport.tls` 或自行前置）
3. token 存 Android Keystore/EncryptedSharedPreferences，不落日志
4. 连接失败诊断提示不泄露 token 明文

## 3.6 安全性设计（2026-08-13）

| 层级 | 措施 | 说明 |
|:---|:---|:---|
| 传输层 | TLS / 加密隧道 | 局域网内可明文（信任网络）；**公网必须加密**——Tailscale 自带 WireGuard 加密；frp 需开 tls；cloudflared 自带 TLS |
| 认证层 | serve `--auth`（token 或 password bcrypt） | 已有源码确认：`auth_mode = none | token | password`；NAS 已用 password 模式。**公网暴露必须开认证** |
| 应用层 | Bearer token 而非 cookie | serve token 模式返回分享链接含 token；App 端存储用 Android Keystore/EncryptedSharedPreferences，禁止明文 |
| 会话层 | lease 锁防并发写 | 见 2.2.1：同一会话单 writer，App 与桌面版不能同时写同一会话 |
| 网络层 | 最小暴露面 | 优先 Tailscale（不暴露公网端口）；若走公网必须开 `--auth` + 防火墙只放行必要端口 |
| CSRF | state-changing 请求带 `application/json` Content-Type | serve 的 `csrfGuard` 要求；App 原生 HTTP 客户端不受 CORS 限制，但必须遵守 JSON Content-Type |

**安全基线（写入 M2 验收）**：
1. 公网访问必须开认证，禁止 `auth_mode=none` 暴露公网
2. App 连接配置支持 `https://` 前缀（为将来 TLS 预留）
3. token 存 Keystore，不落日志/不写 SharedPreferences 明文

---

## 4. 开发计划（里程碑）

### M0：协议验证（1-2 天）
- [ ] 用 curl 对本地 serve 实测：`GET /events`、`POST /submit`、`GET /sessions`
- [ ] 抓取 Web UI 的 SSE 消息格式，确认 DTO 结构
- [ ] 验证 token/password 认证流程
- **产出**：协议确认文档 + DTO 初稿

### M1：项目骨架（3-5 天）
- [ ] **从零建项目**（不 fork rikkahub，见 1.4）：Android 8+、Compose、确定协议 Apache-2.0/MIT 并写 LICENSE
- [ ] Remote Tab 骨架 + 多远端配置界面（ConnectionProfile 模型）
- [ ] Retrofit + OkHttp SSE 接入，`GET /sessions` 列表展示
- **产出**：可运行 App，能显示远端会话列表

### M2：核心对话（1-2 周）
- [ ] `GET /sessions/{id}` + `/events` 流式聊天
- [ ] `POST /submit` 发送消息
- [ ] 审批卡片 + 系统通知
- [ ] 会话删除/切换
- **产出**：可实际对话 + 审批的 MVP

### M3：完整功能（1-2 周）
- [ ] rewind/fork/summarize/compact
- [ ] Goal/Todo 面板
- [ ] 历史/检查点/branches
- [ ] 模型选择、status、skills
- **产出**：功能完整版（v1.0）

### M4：打磨发布（1 周）
- [ ] 离线缓存（Room）
- [ ] 深色模式/主题适配
- [ ] 错误处理/重连机制（SSE 断线自动重连 + 退避）
- [ ] APK 发布（GitHub Releases + 侧载）

**总工期：4-6 周（单人全职）**

---

## 5. 成本评估

### 5.1 开发成本

| 项 | 成本 |
|:---|:---|
| 人力 | 单人 4-6 周（有 Kotlin/Compose 基础；纯 Remote 客户端，无本地 agent 包袱，工作量可控） |
| 工具 | Android Studio（免费）、GitHub（免费） |
| 测试设备 | 已有安卓手机 |

### 5.2 服务器成本：¥0

| 组件 | 成本 | 说明 |
|:---|:---|:---|
| 局域网 | ¥0 | 手机直连电脑 serve |
| 远程组网 | ¥0 | Tailscale/ZeroTier 免费版（100 设备） |
| 公网入口 | ¥0 | 复用 NAS（已有 reasonix v1.21.0 + 公网 serve 8787 + v2rayA） |
| 通知推送 | ¥0 | 本地系统通知（无需 FCM/APNs 服务器） |
| 云服务器 | 不需要 | 无中间层，App 直连 serve |
| 官方隧道服务（可选） | 订阅制（商业化后） | Obsidian Sync 模式：不想自建穿透的用户付费买托管隧道，见 5.3 |

### 5.3 商业模式（Obsidian 模式，2026-08-13 用户确认）⚠️ 营收定位

**核心原则：官方付费服务与免费/自建方案完全共存，互不锁死**——仿照 Obsidian（官方托管 Sync 付费，同时支持第三方同步插件）。

| 营收点 | 模式 | 说明 | 状态 |
|:---|:---|:---|:---:|
| **官方隧道/连接服务** | 订阅制（月/年） | 托管穿透隧道（类似节点小宝/花生壳的官方版），用户免配置直连；对话流量小，成本可控 | 🎯 主营收（v2+） |
| **插件市场** | 抽佣/付费包 | 类似 Obsidian 社区插件 + 官方付费插件；App 内核开源，插件可闭源（Apache-2.0 允许） | 🎯 主营收（v2+） |
| 应用内高级功能 | 内购解锁 | 如多设备连接数、历史统计等 | 辅（v1 后期） |
| 捐赠/赞助 | 可选 | GitHub Sponsors | 辅 |

**为什么不影响免费用户**：
- 自建/免费方案（局域网直连、Tailscale、节点小宝、花生壳、frp）**永远是第一等公民**——连接层抽象使穿透方式对 App 完全透明（3.5 节），官方隧道只是多一种 `ConnectionType`
- 官方服务卖的是"省心"（免配置、稳定、客服），不锁功能：**不订阅的用户功能不减**，只有连接方式差异
- 与 Obsidian 完全同构：Obsidian 本体免费开源，Sync 付费；我们用 Apache 协议，App 免费开源，隧道订阅付费

**流量成本测算（验证订阅定价空间）**：
- 对话为主：SSE 文本流 + 少量 JSON，单次对话约 10-100KB；
- 极端活跃用户（每天 50 次对话 + 历史同步）≈ 5-10MB/天 ≈ 300MB/月——主流云厂商流量价 ¥0.5/GB 以内，单人成本 <¥0.15/月；
- 即使 1 万付费用户，隧道带宽成本 <¥1500/月——订阅定价（如 ¥6-12/月）毛利极高，验证"卖连接服务"可行。

### 5.4 维护成本

| 项 | 频率 | 说明 |
|:---|:---|:---|
| serve 协议变更跟踪 | 低 | Reasonix 迭代快，serve 协议可能变化（跟进 changelog） |
| rikkahub-agent 上游 | 低 | fork 可定期 merge 上游更新 |
| 依赖安全 | 低 | Gradle 依赖定期检查 |

---

## 6. 风险与对策

| 风险 | 等级 | 对策 |
|:---|:---:|:---|
| serve 协议无公开文档，可能随版本变化 | 高 | M0 先验证；锁定 serve 版本；客户端做兼容层（DTO 容错） |
| SSE 事件格式未确认（M0 核心） | 高 | M0 用 curl + WebSocket 抓包确认；必要时读源码 `internal/serve/broadcaster.go` |
| CSRF guard 要求 JSON Content-Type | 中 | App 统一 JSON header（已在设计） |
| 多远端认证方式不一（token/password） | 中 | App 支持两种认证配置；password 模式用登录接口换 token（确认 serve 是否提供） |
| 网络中断/SSE 断线 | 中 | OkHttp SSE 自动重连 + 指数退避 + 事件游标续传（确认 serve 是否支持 last-event-id） |
| 多 agent 协议差异（MiMo Code 等） | 中 | AgentAdapter 接口隔离差异；v1 只实现 Reasonix；MiMo Code 为 opencode 系（serve 协议与 Reasonix 同构，1.6 节已核实） |
| 竞品挤压（Paseo 13.5k⭐、Harness Remote 等） | 中 | 差异化：Reasonix 生态空白 + 中文穿透 + Obsidian 模式（1.6 节）；窗口期尽快 v1 发布 |
| 上游 agent 协议变动（Reasonix/opencode serve） | 低 | AgentAdapter 接口隔离协议差异；锁定已验证版本 |

---

## 7. 验收标准（v1.0）

- [ ] 手机 App 可在局域网/远程连接 Reasonix serve（token + password 两种认证）
- [ ] 会话列表完整显示（含搜索、切换、删除）
- [ ] 聊天支持流式渲染、工具调用展示、审批卡片
- [ ] 审批通知实时到达（系统通知）
- [ ] rewind/fork/summarize/compact/Goal/Todo 可用
- [ ] 断线自动重连，不丢消息
- [ ] 本地 agent 模式不受影响（v1 不做，见 1.3）
- [ ] 4-6 周内交付 APK

---

## 8. 下一步行动

1. [x] **评审计划书**（用户确认范围与优先级）
2. [x] **M0 协议验证**（curl 实测 serve：SSE 格式、认证流程、会话独占语义、UTF-8 提交）
3. [x] **上游 issue/PR**：session ownership handoff → issue #8745 + PR #8749（2026-08-13 提交，待 review；每周五 10:00 自动检查合并，见 heartbeat 任务 pr8749-check）
4. [x] **穿透方案调研**（2026-08-13）：确认多方式支持定位——节点小宝/花生壳/Tailscale/frp/局域网，连接层抽象 + 内置向导（3.5 节）
5. [x] **许可证与代码来源决策**（2026-08-13）：不 fork rikkahub，从零开发 + Apache-2.0/MIT（1.4 节）；商业模式 Obsidian 模式（5.3 节）
6. [x] **竞品调研**（2026-08-13）：Paseo/Harness Remote/opencode-mobile 等 8 家已做"手机远程 agent 客户端"；差异化 = **国产 harness/model 生态（Reasonix v1 + MiMo Code v2）** + 中文穿透 + Obsidian 模式（1.6 节）
6b. [x] **多 agent 路线确认**（2026-08-13）：v1 只接 Reasonix，v2 接 MiMo Code（小米，opencode 系协议）
7. [x] **确定项目名称**：**GrandCouncil**（2026-08-13 定名，见 1.5）
8. [ ] 建 GitHub 仓库 + 本地工作目录 `D:\1.workspace\<项目名>\`（.gitignore 排除 temp/，LICENSE=Apache-2.0）
8b. [ ] clone 参考项目到 `temp/ref/`（opencode、MiMo-Code、harness-remote、opencode-mobile；paseo 仅读文档）
9. [ ] 定 serve 部署形态（2.5：桌面版并存 vs 无头 serve）
10. [ ] 开始 M1（App 骨架 + AgentAdapter 接口 + ReasonixAdapter + ConnectionProfile + 连接管理页）

---

## 附录 A：serve 端点速查（源码确认）

| 方法 | 路径 | 功能 |
|:---|:---|:---|
| GET | `/` `/sessions/{id}` | Web UI 页面 |
| GET | `/events` | SSE 事件流（15s keepalive） |
| GET | `/history` `/context` | 对话历史/上下文 |
| POST | `/submit` | 发送消息 |
| POST | `/cancel` | 取消当前 |
| POST | `/approve` `/answer` `/bypass` | 审批/回答/绕过 |
| POST | `/plan` | 计划模式 |
| POST | `/compact` `/summarize` | 压缩/总结 |
| POST | `/new` `/delete-session` | 新建/删除会话 |
| POST | `/rewind` `/fork` | 回退/分叉 |
| GET | `/checkpoints` `/branches` | 检查点/分支 |
| GET | `/models` `/status` `/skills` `/todos` | 模型/状态/技能/Todo |
| POST | `/goal` `/resume` `/forget` | Goal/恢复/遗忘 |
| POST | `/tool-approval-mode` `/auto-approve-tools` | 审批模式 |
| POST | `/extensions/reload` | 扩展重载 |

## 附录 B：参考资源

- rikkahub-agent: https://github.com/ExTV/rikkahub-agent（179⭐，Kotlin）
- Reasonix serve 源码: `internal/serve/serve.go`（main-v2）
- Reasonix 认证: `internal/serve/auth.go`
- Reasonix SSE: `internal/serve/broadcaster.go`
- NAS 部署: `~/reasonix/reasonix` v1.21.0，公网 serve 8787（password 认证，v2rayA 代理）

---

## 9. 决策记录（2026-08-13 追加）

### 9.1 UI 方向（用户拍板）
- 设计稿选 V3 友好引导型；主题多套（对标 reasonix TUI 8 套取 4 套 × 明暗，默认暖阳）
- **布局：rikkahub 式**——左上汉堡抽屉会话栏（默认折叠）、抽屉底部配置/向导、主区常驻聊天（点会话直接展示，无页面跳转）
- 会话聚合视图：多连接（项目）会话合并 + 设备筛选 + 日期分组；卡片密度可配置（默认清爽）
- **移除「本地聊天」筛选**（短期不做本地功能）
- 审批模式三档（询问/自动/YOLO）必选可用；敏感工具（记忆/计划/沙箱）即使 YOLO 也强制审批

### 9.2 架构决策
- 一个 serve = 一个项目（协议无项目端点，源码确认）；多项目 = 多 serve + App 聚合
- serve 常驻管理：scripts/serve-manager.sh（识别 desktop 清单，按需启停，懒加载）
- 测试 serve 迁移到 GrandCouncil 根项目（手机 ↔ 桌面版会话互通）
- 已向上游提 issue #8789（serve 多项目只读端点，含 file:line 证据）

### 9.3 rikkahub 对齐（观察驱动，未接触其源码——AGPL 合规）
- 已对齐：抽屉布局/主区聊天/底部入口/模式 chip 位置
- 待开发（2026-08-13 确认）：A1 新建会话入口、A2 会话搜索、A3 会话删除/重命名（重命名待调研）、B1 文件夹分组（与日期分组并存——本质都是视图；reasonix 实际按项目分组，B1 落地为按项目视图）、B3 本地标签/收藏、B4 会话选项（模型切换——注意 reasonix 双模型模式：单模型 vs 执行-规划（plan 模式 + planner_model），rikkahub 仅单模型）
- 不做：Web Search（reasonix 无联网开关，通用 agent 默认联网）

### 9.4 clean-room 流程（2026-08-13 用户确认，替代 1.4 的绝对红线）
当需要借鉴 rikkahub（AGPL）等源码级机制时，走 clean-room：
1. **会话 A（读）**：clone 源码到 temp/ref/xxx-src/（不入库）→ 阅读 → 产出**规格文档**（仅功能/交互/数据流描述，零代码）到 temp/ref/xxx-spec.md
2. **会话 B（写）**：只读规格文档独立实现，不接触源码
3. 隔离保证：规格文档=思想层面（不受版权保护）；实现会话无源码接触
4. 触发条件：仅当运行观察无法看清其具体机制时启用；日常 UI 对齐继续用运行观察
