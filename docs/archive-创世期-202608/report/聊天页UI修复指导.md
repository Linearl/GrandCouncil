# GrandCouncil 聊天页 UI 问题修复指导（对标 RikkaHub）

> 来源：2026-08-14 评测（模拟器实测改造版 + rikkahub-src 源码对照），报告见 `temp/report/RikkaHub-UI评测报告.md`
> 本文件用途：交给开发对话，按此修复。三件事：①表格渲染 ②工具等字体紧凑化 ③过程默认折叠 + 工作中滚动
> 对照参考源码（只读，勿改）：`temp/ref/rikkahub-src/app/src/main/java/me/rerere/rikkahub/ui/`

---

## 问题一：表格等格式没有正确渲染

### 现状（已定位）

- `app/src/main/kotlin/com/grandcouncil/remote/ui/components/MarkdownText.kt` **第 71-83 行**：表格行（`| ... |`）只做了"连续 | 行收集 + 等宽字体原样显示"，**没有真正的表格布局**（无表头加粗、无边框、无列宽、无横向滚动），长表格在窄屏直接溢出或被挤成一坨。
- `MessageContent.kt` 第 292-320 行：只对 ```` ``` ```` 围栏做了代码块分段，表格没有独立组件分支。
- 对比：rikkahub 用专门组件 `components/table/DataTable.kt`（281 行，Compose 原生表格：表头/边框/列宽测量/横向滚动）。

### 修复要求

1. **新增表格组件** `MarkdownTable.kt`（放 `ui/components/`，无第三方依赖，与现有轻量渲染风格一致）：
   - 解析 markdown 表格：表头行 + 分隔行（`|---|---|`）+ 数据行
   - 渲染：表头加粗（`FontWeight.SemiBold`）+ 底色区分（`surfaceContainerHighest`）；单元格 padding 6-8dp；列宽按内容测量（`IntrinsicSize` 或固定权重），窄屏**横向滚动**（`horizontalScroll`）
   - 外观：`RoundedCornerShape(8.dp)` 容器 + 1dp `outlineVariant` 描边；表头下 1dp 分隔线
   - 单元格内文字用 `bodySmall`（12-13sp），长单元格 `maxLines=2 + ellipsis`，点整行展开全文
2. **接入 `MarkdownText.kt`**：第 71-83 行表格分支改为调用新组件（保留"连续 | 行收集"逻辑，整体交给组件）。
3. 顺带检查其他"格式"短板（同文件已有能力可复用）：多级列表缩进、任务列表 `- [x]`（可暂缓，P1）。

### 验收

- serve 会话里让模型输出含表格的回答（如"对比 A/B/C 三方案，用表格"），表格显示为**带边框、表头加粗、可横向滚动**的卡片，不再是一坨等宽文本。
- 表格两侧文字换行/滚动互不影响；暗色主题同样可读。

---

## 问题二：聊天中的工具等字体过大，不够紧凑

### 现状（已定位）

`app/src/main/kotlin/com/grandcouncil/remote/ui/sessions/SessionDetailScreen.kt`：

| 位置 | 现状 | 问题 |
|---|---|---|
| `ToolCard` 第 734-738 行 | 工具名用 `labelLarge`（16sp）+ `TextButton("详情")`（约 40dp 高） | 工具行占位过高，一屏只能看 2-3 个工具 |
| `ToolCard` 第 720 行 | 卡片内 padding 10dp | 偏大 |
| `StreamingItem` 第 651-658 行 | 推理头部 `labelMedium` + TextButton | 头部过高 |
| `MessageItem` 第 617-622 行 | 历史消息工具行 `labelSmall` + `🔧` | 可保留但统一风格 |
| `ApprovalCard` 第 800 行 | `bodySmall` | 已紧凑，不动 |

对比 rikkahub `components/message/ChatMessageTools.kt`：工具一律 **`labelSmall`/`bodySmall`（11-12sp）+ 紧凑行高**，工具区是"信息行"不是"卡片堆"。

### 修复要求

1. **`ToolCard` 紧凑化**：
   - 工具名 `labelLarge` → **`labelSmall`（12sp）**，行高收紧（`lineHeight` 对齐 labelSmall 默认）
   - 「详情」TextButton → 改为 `IconButton`（`Icons.Filled.ExpandMore`/`ExpandLess`，24dp）或小号 `TextButton`（`contentPadding = PaddingValues(4.dp)`）
   - 卡片 padding `10dp` → **`horizontal 8dp, vertical 4dp`**；工具间间距保持 4-6dp
   - 卡片内边距统一后再看：状态点/时长(`labelSmall`)不动
2. **`StreamingItem` 推理头部**：`labelMedium` → `labelSmall`；「展开/收起」同款小 TextButton 或图标按钮
3. **统一字号表**（聊天页内）：正文 `bodyMedium`(14sp) / 工具与推理头部 `labelSmall`(12sp) / 元信息（时长、轮数）`labelSmall`+`onSurfaceVariant`。任何地方不要再出现 `labelLarge`/`titleSmall` 级别的工具 UI。
4. 密度联动（已有 `DensityPreset`）：**紧凑模式下**工具卡片 padding 再减半、时长隐藏——密度选项要真正影响聊天页（现在只影响会话列表）。

### 验收

- 一个含 5+ 工具调用的会话，工具区总高度比现在减少约 40%；单工具行高度 ≈ 28-32dp（一行文字 + 图标）。
- 工具名/推理标题与正文有明显的"注释级"视觉层级（小字、弱色）。

---

## 问题三：过程应该默认折叠（工作中滚动展示）

### 现状（已定位）

- `StreamingItem` 第 638/656-666 行：推理**已默认折叠**（`reasoningExpanded=false`）✓，但展开后**无高度上限**（长推理会撑爆一屏）；工具卡 `ToolCard` 第 709 行**已默认折叠** ✓
- **滚动跟随**：`SessionDetailScreen` 第 127-135 行：`LaunchedEffect(state.messages.size, state.streaming?.text?.length, state.streaming?.tools?.size)` → `lastVisible >= count - 2` 才 `animateScrollToItem(count - 1)`
  - **问题**：阈值 `count - 2` 过严 + 只监听 text/tools 长度（工具输出展开/收起、推理状态变化不触发）；用户停在"底部附近"但最后一项是展开的大工具卡时，新内容出来滚动不动，看起来就是"工作中不跟随"

### 修复要求

1. **默认折叠**（保持现状并强化）：
   - 推理展开时**限高**：内容区 `heightIn(max = 240.dp)` + 内部滚动（`verticalScroll`），外层标题行固定
   - 工具详情展开同理限高（`max 200.dp` 内部滚动），避免撑屏
   - 历史消息的推理摘要（`MessageItem` 第 590-598 行"🤔 首行 80 字"）补一个展开入口：点摘要展开完整推理（复用 `StreamingItem` 的折叠交互）
2. **工作中滚动展示**（对标 rikkahub 规格"生成中且用户位于底部 → 持续跟随"）：
   - 触发条件从 `lastVisible >= count - 2` 放宽为：**`streaming != null`（生成中）且用户未主动上翻**（用户上翻超过 1 屏后暂停跟随，回到底部附近恢复）——用 `listState.interactionSource` 或 `layoutInfo` 计算"距底距离 < 2 屏"判定，而不是固定 `count - 2`
   - 监听键补上 `state.streaming?.reasoning`（推理边想边滚）；滚动用 `scrollToItem`（瞬时）替代 `animateScrollToItem`（生成中动画卡顿，rikkahub 同）
   - 生成结束时（streaming 变 null）如果列表不在底部，**不要**强制拉回（用户可能在看上面的内容）
3. 新事件到达时（工具开始/完成、推理更新、文本增量），工具/推理若处于**折叠态**，列表滚动到"该折叠行可见"即可（不用展开）。

### 验收

- 让 serve 跑一个多工具任务（如"读 README 后总结并写个测试"）：生成过程中列表**持续滚动展示**最新工具/文本；用户上翻查历史时停止跟随，回到底部后恢复。
- 推理/工具详情展开后不超半屏，内部可滚动；所有过程项默认折叠为一行。

---

## 修改文件清单（供开发对话）

| 文件 | 改动 |
|---|---|
| `ui/components/MarkdownText.kt` | 表格分支（71-83 行）改为调用新表格组件 |
| `ui/components/MarkdownTable.kt` | **新增**：markdown 表格解析 + 渲染（表头/边框/横滚） |
| `ui/components/MessageContent.kt` | 表格段识别（可选：把 `|` 开头的连续行整体作为一个 segment 传给表格组件，避免被 60 行纯文本截断逻辑误伤） |
| `ui/sessions/SessionDetailScreen.kt` | `ToolCard`(698-781)、`StreamingItem`(636-696)、`MessageItem`(590-623) 字号/密度/限高；滚动逻辑(127-135) 改为"生成中+未上翻→跟随" |

## 验收总清单（改完自测）

1. 表格：边框/表头/横滚 ✓
2. 工具行：labelSmall + 图标折叠 + 高度减 40% ✓
3. 推理/工具默认折叠、展开限高内滚 ✓
4. 生成中列表持续跟随、上翻暂停、回底恢复 ✓
5. 暗色主题下以上全部可读 ✓
6. 不引入新依赖（纯 Compose）✓
