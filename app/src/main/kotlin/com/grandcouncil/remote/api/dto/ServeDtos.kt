package com.grandcouncil.remote.api.dto

import kotlinx.serialization.Serializable

/**
 * serve 协议 DTO（v1.21.3+ 源码确认：internal/serve/serve.go sessions/status handler）。
 * 统一 ignoreUnknownKeys：serve 协议随版本演进，客户端做 DTO 容错（风险对策）。
 */

/** GET /manifest 响应元素（网关 /manifest：servepool.ProjectState） */
@Serializable
data class ProjectEntryDto(
    val id: String,
    val name: String = "",
    val root: String = "",
    /** stopped | starting | running | degraded | failed —— 取值见下方 STATE_* 常量 */
    val state: String = STATE_STOPPED,
    val color: String = "",
    val group: String = "",
    val sessions: Int? = null,
    val err: String? = null,
) {
    companion object {
        const val STATE_STOPPED = "stopped"
        const val STATE_STARTING = "starting"
        const val STATE_RUNNING = "running"
        const val STATE_DEGRADED = "degraded"
        const val STATE_FAILED = "failed"
    }
}

/** GET /sessions 响应元素（serve.go:1477 sessionEntry） */
@Serializable
data class SessionEntryDto(
    val name: String,
    val path: String = "",
    val title: String? = null,
    val turns: Int? = null,
    val current: Boolean? = null,
    /** lease 归属："me"（本 serve）/ "other"（桌面版等其他进程）/ ""（空闲） */
    val heldBy: String? = null,
    /** 会话分组标题（桌面侧会话分组，如"1.常用"/"2.不常用"；空=未分组） */
    val group: String? = null,
    /** 桌面侧会话标签（topic registry Record.Title；空=无 registry 条目） */
    val desktopLabel: String? = null,
    /** 桌面标签来源："manual"（用户手动改名）/"auto"（自动生成）；显示时 manual 优先 */
    val desktopLabelSource: String? = null,
    /** tl2478：会话最后活动时间（epoch 毫秒；serve mtimeMilli），供会话列表显示三档时间 */
    val mtimeMilli: Long = 0,
)

/** GET /projects 响应元素（serve.go projects.go projectEntry）：一个项目的全部会话 */
@Serializable
data class ProjectSessionsDto(
    val root: String = "",
    val name: String = "",
    val sessions: List<SessionEntryDto> = emptyList(),
)

/** POST /attachments 响应（serve.go attachments.go）：图片上传后返回 @ref 引用路径 */
@Serializable
data class AttachmentRefDto(
    val ref: String = "",
)

/** GET /status 响应（serve.go:1369，宽松解析——只取握手特征字段） */
@Serializable
data class StatusDto(
    val label: String? = null,
    val running: Boolean? = null,
    val plan: Boolean? = null,
    val goal: String? = null,
    val goalStatus: String? = null,
    val cwd: String? = null,
    /** 实测为整数（token 数），源码 ContextSnapshot 返回 map[string]int */
    val used: Int? = null,
    val window: Int? = null,
    /** 工具审批模式：ask | auto | yolo（POST /tool-approval-mode 切换） */
    val toolApprovalMode: String? = null,
)

/** GET /history 响应元素（serve.go:838 historyMessage，JSON 数组） */
@Serializable
data class HistoryMessageDto(
    val role: String = "",
    val content: String = "",
    val reasoning: String? = null,
    val toolCalls: List<HistoryToolCallDto>? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
)

/**
 * tl2163 增量 envelope（`GET /history?since=&prefix=` 响应体）。
 * Messages 与全量数组元素同形态（HistoryMessageDto），失配时 reset=true 且 messages 全量。
 */
@Serializable
data class HistoryDeltaEnvelopeDto(
    val head: Int = 0,
    val reset: Boolean = false,
    val cursor: String = "",
    val messages: List<HistoryMessageDto> = emptyList(),
)

@Serializable
data class HistoryToolCallDto(
    val id: String = "",
    val name: String = "",
    val arguments: String = "",
)

// ---- SSE 事件（serve /events，源码 internal/event/event.go + Web UI 解析确认） ----

/** /events 流事件（扁平结构：kind + 各 payload 字段共存） */
@Serializable
data class ServeEventDto(
    val kind: String = "",
    val text: String = "",
    val reasoning: String = "",
    val tool: ToolEventDto? = null,
    val approval: ApprovalEventDto? = null,
    val ask: AskEventDto? = null,  // tl2497: ask_request 事件负载
    val err: String? = null,
    val outcome: String? = null,
    // tl2354: TURN_STARTED 事件携带用户消息（减少渲染延迟）
    val userMessage: UserMessageDto? = null,
)

/** tl2354: TURN_STARTED 事件中的用户消息 */
@Serializable
data class UserMessageDto(
    val id: String = "",
    val role: String = "user",
    val content: String = "",
    val timestamp: Long = 0,
)

/** tool_dispatch / tool_result 的 tool 字段 */
@Serializable
data class ToolEventDto(
    val id: String = "",
    val name: String = "",
    val args: String = "",
    val output: String = "",
    val err: String = "",
    val readOnly: Boolean = false,
    val durationMs: Long = 0,
)

/** approval_request 的 approval 字段 */
@Serializable
data class ApprovalEventDto(
    val id: String = "",
    val tool: String = "",
    val subject: String = "",
)

/** tl2497: ask_request 的 ask 字段（rx eventwire.Ask JSON 契约） */
@Serializable
data class AskEventDto(
    val id: String = "",
    val questions: List<AskQuestionDto> = emptyList(),
    val turnId: String = "",
    val autoDecideWaitMs: Long = 0,
)

/** tl2497: ask 的单个问题（rx eventwire.AskQuestion） */
@Serializable
data class AskQuestionDto(
    val id: String = "",
    val header: String = "",
    val prompt: String = "",
    val options: List<AskOptionDto> = emptyList(),
    val multi: Boolean = false,
)

/** tl2497: ask 选项（rx eventwire.AskOption） */
@Serializable
data class AskOptionDto(
    val label: String = "",
    val description: String = "",
)

/** 事件 kind 常量（serve Web UI index.html switch 确认） */
object ServeEventKind {
    const val TURN_STARTED = "turn_started"
    const val REASONING = "reasoning"
    const val TEXT = "text"
    const val MESSAGE = "message"
    const val TOOL_DISPATCH = "tool_dispatch"
    const val TOOL_RESULT = "tool_result"
    const val TOOL_PROGRESS = "tool_progress"
    const val USAGE = "usage"
    const val NOTICE = "notice"
    const val PHASE = "phase"
    const val APPROVAL_REQUEST = "approval_request"
    const val ASK_REQUEST = "ask_request"
    const val TURN_DONE = "turn_done"
}

/** tl2383: GET /models 响应（对象含 models 数组+current/default）——GC 端 models() 期望数组但 rx 返回对象 */
@Serializable
data class ModelsResponseDto(
    val current: String = "",
    val label: String = "",
    val default: String = "",
    val models: List<ModelEntryDto> = emptyList(),
)

/** GET /models 响应元素（serve.go:1258 modelEntry） */
@Serializable
data class ModelEntryDto(
    val ref: String = "",
    val provider: String = "",
    val model: String = "",
    val kind: String? = null,
    val active: Boolean = false,
    val default: Boolean = false,
    // tl2377/tl2375：effort 候选（键名对齐 rx EffortDomainView，auto 先行恒非 null）
    val effort: ModelEffortDto? = null,
)

/** tl2377：models 响应每 entry 的 effort 对象（键集对齐 rx EffortDomainView） */
@Serializable
data class ModelEffortDto(
    /** 是否支持 effort（reasoning_protocol=none 的模型 false + 空 levels） */
    val supported: Boolean = false,
    /** effort 候选档位（auto 先行，恒非 null；不会被 honour 的档位不进此列表） */
    val levels: List<String> = emptyList(),
    /** 别名折叠（键集对齐 rx EffortDomainView） */
    val aliasFold: Boolean = false,  // tl2383: rx 返回布尔（非对象），别名折叠标志
)

/** GET /capabilities 响应（任务 540：实验能力经此下发；老 serve 无新字段也能解析） */
@Serializable
data class CapabilitiesDto(
    val protocol: Int = 0,
    val minProtocol: Int = 0,
    val capabilities: List<String> = emptyList(),
)

/** POST /spawn-child-session 响应（任务 540：path=子会话新文件，source=派生源） */
@Serializable
data class ChildSessionDto(
    val path: String = "",
    val source: String = "",
)

/**
 * tl2475 Q6：GET /todos 响应元素（serve.go todos handler：content/status/activeForm/level）。
 * status 值域：pending|in_progress|completed；level 为缩进层级（1 起）。
 */
@Serializable
data class TodoItemDto(
    val content: String = "",
    val status: String = "",
    val activeForm: String? = null,
    val level: Int = 0,
)

// ---- 桌面代理模式（tl2222：/tabs 系列 DTO）----

/**
 * GET /tabs 响应元素（tl2222 契约 TabListEntry）。
 * 字段全量按契约，ignoreUnknownKeys 容错。activityStatus 值域：
 * thinking|streaming|waiting_confirmation|background_job|paused|error。
 * phase 值域：starting|ready|lease_blocked|failed|closing。
 */
@Serializable
data class TabListEntryDto(
    val tabId: String = "",
    /** serve 池 id（history/代理路由用），global tab 固定 "global" */
    val projectId: String = "",
    val workspaceRoot: String = "",
    val scope: String = "",
    val topicId: String? = null,
    val sessionName: String? = null,
    val sessionPath: String? = null,
    val title: String = "",
    val desktopLabel: String = "",
    val desktopLabelSource: String = "",
    val phase: String = "ready",
    val running: Boolean = false,
    /** 回合正在等人（RuntimeStatus().PendingPrompt） */
    val pendingPrompt: Boolean = false,
    /** 活动状态（设计稿 streamState 的现状名，契约硬点①：activityStatus 非 streamState） */
    val activityStatus: String = "",
    val turnId: String? = null,
    /** 停止档位 0-3（三级停止升级镜像） */
    val stopLevel: Int = 0,
    /** 遥控开的 tab=true（GC 可关）；桌面用户开的=false（不可关） */
    val remoteOpened: Boolean = false,
    val openedAtUnix: Long = 0,
)

/** POST /tabs/open 请求体（scope：project|global；scope 省略时按 projectId/workspaceRoot 推断） */
@Serializable
data class TabsOpenRequest(
    val scope: String? = null,
    val projectId: String? = null,
    val workspaceRoot: String? = null,
    val topicId: String? = null,
    val sessionPath: String? = null,
)

/** POST /p/{projectId}/inbox/items 响应（tl2222 增强：202 + receipt） */
@Serializable
data class InboxReceiptDto(
    val itemID: String = "",
    /** "immediate"（立即派发）/"followup"（回合结束发送） */
    val disposition: String = "",
    val position: Int = 0,
    val paused: Boolean = false,
    val idempotent: Boolean = false,
    /** 来源回显（gateway-inbox:<deviceId>） */
    val source: String = "",
)

/** POST /tabs/{id}/cancel 响应（stopLevel：1 温和取消/2 强制宽限/3 强杀） */
@Serializable
data class TabCancelResponseDto(
    val status: String = "",
    val stopLevel: Int = 0,
)

/** POST /tabs/{id}/close 响应 */
@Serializable
data class TabCloseResponseDto(
    val status: String = "",
)

// ---- tl2331 桌面代理 /tabs/events SSE 外层报文 ----

/**
 * tl2331：GET /tabs/events 的**外层**报文（desktop/gateway_tabs_bridge.go fanoutEnvelope）。
 *
 * 三种 type：
 *  - `tab_event`：某桌面标签的 wire 帧（frame=WireEventTab，含 tabId + 事件正文）——
 *    只有目标 tabId 的帧才能改本页正文/排队提示/审批/停止状态（任务书：按标签分发事件）。
 *  - `runtime_event`：应用级状态推送（tab:meta、runtime-state:changed 等，name+payload）——
 *    列表刷新信号交给现有列表数据源（与 tl2332 衔接），不改正文。
 *  - `gap`：消费过慢丢帧标记（dropped=N）——必须重新核对（tl2329 历史读取 + 标签状态）。
 *
 * 旧 GC 把外层 envelope 当扁平 ServeEventDto 解析（kind 恒空），事件全被静默丢弃——本 DTO 修正。
 */
@Serializable
data class TabEventEnvelopeDto(
    /** "tab_event" | "runtime_event" | "gap" */
    val type: String = "",
    /** runtime_event 事件名（如 tab:meta / runtime-state:changed） */
    val name: String = "",
    /** runtime_event 负载 */
    val payload: kotlinx.serialization.json.JsonElement? = null,
    /** tab_event 的 wire 帧（WireEventTab：tabId + kind/text/tool/…） */
    val frame: TabWireFrameDto? = null,
    /** gap 标记丢失帧数 */
    val dropped: Int = 0,
) {
    companion object {
        const val TYPE_TAB_EVENT = "tab_event"
        const val TYPE_RUNTIME_EVENT = "runtime_event"
        const val TYPE_GAP = "gap"
    }
}

/**
 * tl2331：tab_event 的 wire 帧（WireEventTab：tabcore.ToWireTab）。
 * 字段与 [ServeEventDto] 对齐（kind/text/reasoning/tool/approval/err/outcome）+ tabId 路由键。
 * ignoreUnknownKeys 容错（wire 字段随版本演进）。
 */
@Serializable
data class TabWireFrameDto(
    val tabId: String = "",
    val kind: String = "",
    val text: String = "",
    val reasoning: String = "",
    val tool: ToolEventDto? = null,
    val approval: ApprovalEventDto? = null,
    val ask: AskEventDto? = null,  // tl2497: ask_request 事件负载
    val err: String? = null,
    val outcome: String? = null,
    // tl2354: TURN_STARTED 事件携带用户消息（减少渲染延迟）
    val userMessage: UserMessageDto? = null,
)
