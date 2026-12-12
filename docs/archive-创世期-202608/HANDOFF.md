# GrandCouncil — 交接文档（HANDOFF）

> 生成：2026-08-13 · 交接给新会话开始开发
> 新会话第一步：通读本文件 + `temp/plan/GrandCouncil-计划书-v0.1.md` + `temp/plan/竞品调研报告-20260813.md`

---

## 1. 项目是什么

**GrandCouncil（军机处）**：手机端多 agent 编排客户端。
- **v1**：远程控制 Reasonix（serve 协议，HTTP+SSE）——会话列表/聊天/审批/历史
- **v2**：接入 MiMo Code（小米，opencode 系协议）
- **v3**：编排层（对标 Paseo）——手机编排多设备多会话
- 主打**国产 harness + 国产模型**生态；Apache-2.0；从零开发（不 fork rikkahub-agent）

## 2. 环境与位置

| 项 | 路径 |
|:---|:---|
| 项目工作目录 | `D:\1.workspace\GrandCouncil\` |
| Git 仓库 | `https://github.com/Linearl/GrandCouncil`（PRIVATE，main 分支，Apache-2.0） |
| 计划书/报告 | `temp/plan/`（不提交；源在 `%APPDATA%\reasonix\global-workspace\GrandCouncil-plan\`） |
| 参考项目 | `temp/ref/`（待 clone，见下） |
| 文档源 | `%APPDATA%\reasonix\global-workspace\GrandCouncil-plan\` |

## 3. 目录结构

```
D:\1.workspace\GrandCouncil\
├── app\          # Android App 源码（Kotlin/Compose，M1 起）
├── docs\         # 文档
├── temp\         # 不提交（.gitignore）
│   ├── ref\      # 参考项目 clone（协议参考，不进入产品代码）
│   └── plan\     # 计划书 + 竞品报告
├── .gitignore    # temp/ 排除
├── LICENSE       # Apache-2.0
├── README.md
└── HANDOFF.md    # 本文档
```

## 4. 待办：clone 参考项目到 temp/ref/

```bash
cd D:\1.workspace\GrandCouncil\temp\ref
git clone --depth 1 https://github.com/anomalyco/opencode.git              # MIT，serve 协议参考
git clone --depth 1 https://github.com/XiaomiMiMo/MiMo-Code.git            # v2 接入目标
git clone --depth 1 https://github.com/giuliastro/harness-remote.git       # Apache-2.0，多 agent 客户端参考
git clone --depth 1 https://github.com/dzianisv/opencode-mobile.git        # MIT，单 agent 手机客户端参考
# ⚠️ paseo（getpaseo/paseo）仅读架构文档，不 clone——AGPL 传染风险（计划书 1.4/1.7）
```

## 5. 开发起点（计划书 8 节）

1. [x] 评审计划书 · M0 协议验证 · 上游 issue/PR（#8745/#8749）· 穿透调研 · 许可证决策 · 竞品调研
2. [x] 定名 GrandCouncil · 建 GitHub 仓库 · 建本地目录
3. [ ] clone 参考项目（上节）
4. [ ] 定 serve 部署形态（计划书 2.5：桌面版并存 vs 无头 serve）
5. [ ] **M1**：从零建 Android 项目（Kotlin/Compose，Android 8+）→ AgentAdapter 接口 + ReasonixAdapter + ConnectionProfile + 连接管理页

## 6. 关键技术结论（已实测，勿重复调研）

### 6.1 Reasonix serve 协议（v1.21.3 实测）
- 端点：`GET /sessions` `GET /history` `GET /events`(SSE) `POST /submit` `POST /new` `POST /cancel` `POST /approve` 等 26 个
- SSE 事件：`reasoning`→`text`→`message`→`usage`→`turn_done`
- 中文测试必须用 UTF-8 文件提交（Git Bash 内联中文会 GBK 乱码）
- 语言指令（reasoning-language/response-language）会作为 user 消息前缀注入——App 解析需剥离
- 会话有 lease 锁（`*.jsonl.lease.json`），serve 与桌面版不能同时写同一会话；测试用 `POST /new` 独立会话

### 6.2 上游联动（本项目的技术前置）
- **issue #8745 + PR #8749**（esengine/DeepSeek-Reasonix）：会话所有权 handoff（release/takeover 端点）——实现"手机无缝接管桌面版会话"，PR 待 review；每周五 10:00 heartbeat 自动检查合并（任务 pr8749-check）
- v1 开发不阻塞：App 用独立会话 + 只读查看即可；handoff 合并后加 v1.1 无缝切换

### 6.3 关键决策（用户确认，勿改）
| 决策 | 内容 |
|:---|:---|
| 许可证 | Apache-2.0（从零开发，不 fork rikkahub-agent，规避 AGPL） |
| 名称 | GrandCouncil（军机处意象；撞名仅 2 个 0⭐ 空壳） |
| 路线 | v1 Reasonix → v2 MiMo Code → v3 编排层（对标 Paseo） |
| 穿透 | 连接层抽象支持 5 种：局域网/节点小宝/花生壳/Tailscale/frp |
| 商业模式 | Obsidian 模式：免费开源 + 官方隧道订阅 + 自建第一等公民 |
| 本地 agent | v1 不做（差异化定位） |

## 7. 常用命令

```bash
# git
cd D:\1.workspace\GrandCouncil
git pull            # 拉取
git add <文件>      # ⚠️ 用显式路径，禁止 git add -A（记忆教训）
git commit -m "..." && git push

# 验证 temp 未跟踪
git status --short

# Reasonix serve 测试（v1.21.3，桌面版自带的 reasonix-cli）
KEY=$(grep "^DEEPSEEK_API_KEY=" "$APPDATA/reasonix/.env" | cut -d= -f2-)
cd "$APPDATA/reasonix/global-workspace"
DEEPSEEK_API_KEY="$KEY" "C:/Users/yinji/AppData/Local/Programs/Reasonix/reasonix-cli.exe" serve --addr 127.0.0.1:8787
```

## 8. 注意（踩过的坑）

- 写 D 盘文件用 Python（write_file 工具只允许工作区 `%APPDATA%\reasonix\global-workspace`）
- Python 字符串里 `\1` 会被当八进制转义（\x01）——写 `D:\1.workspace` 用 `\1` 或字节拼接（本仓库 README 已踩过）
- Git Bash 内联中文参数会 GBK 乱码——写文件再传
- 提交 GitHub 写操作需 `unset GITHUB_TOKEN`（fine-grained PAT 权限不足），用 keyring OAuth token

---

*本交接文档与计划书配套；计划书是规范，本文档是上手指引。*
