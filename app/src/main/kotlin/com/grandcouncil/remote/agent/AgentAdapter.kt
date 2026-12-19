package com.grandcouncil.remote.agent

import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.RemoteEvent
import com.grandcouncil.remote.model.RemoteSession
import kotlinx.coroutines.flow.Flow

/**
 * 能力字典（A1）：UI 按 supports(feature) 显隐入口，而不是按 try/catch 探测。
 * 静态默认（adapter 实现类声明）+ 运行时按 profile/agent 覆盖；未知 agent 静默回退。
 */
enum class Feature {
    /** SSE 流式聊天 */
    STREAMING,
    /** 工具审批（approve/bypass） */
    APPROVAL,
    /** 模型列表/切换 */
    MODELS,
    /** 上下文用量 */
    CONTEXT,
    // tl2372: TAKEOVER 已删除（接管模式全面移除）
    /** 会话删除 */
    DELETE_SESSION,
    /** 新建会话 */
    NEW_SESSION,
    /** 消息导出 */
    EXPORT,
}

/**
 * 多 agent 适配层抽象（核心差异化）：
 * 覆盖 Reasonix 与 MiMo Code serve 的共同协议子集
 * （session/message/event/permission/abort/fork/revert/summarize/todo）。
 * 协议差异在 adapter 内隔离，UI/Repository 层只见 agent 无关的 model。
 *
 * v1 只实现 ReasonixAdapter；MiMoCodeAdapter 为 v2 接入目标。
 */
interface AgentAdapter {

    val agentType: AgentType

    /** A1 能力字典：默认 false（未知能力不展示入口），实现类按实际能力覆盖 */
    fun supports(feature: Feature): Boolean = false

    /** 会话列表（M1 实现） */
    suspend fun listSessions(): List<RemoteSession>

    /** 会话详情/历史加载（只读；内部会切换 serve 当前会话） */
    suspend fun loadSessionHistory(session: RemoteSession): List<com.grandcouncil.remote.model.RemoteMessage> =
        throw UnsupportedOperationException("loadSessionHistory 待实现")

    /** 发送消息（M2） */
    suspend fun submitMessage(sessionId: String?, message: String): Unit =
        throw UnsupportedOperationException("submitMessage 在 M2 实现")

    /** 事件流（M2：GET /events SSE 流式聊天） */
    fun streamEvents(sessionId: String?): Flow<RemoteEvent> =
        throw UnsupportedOperationException("streamEvents 在 M2 实现")

    /** 审批通过（M2） */
    suspend fun approve(requestId: String): Unit =
        throw UnsupportedOperationException("approve 在 M2 实现")

    /** 取消当前任务（M2） */
    suspend fun abort(): Unit =
        throw UnsupportedOperationException("abort 在 M2 实现")

    /** 历史操作（M3：fork/rewind/summarize） */
    suspend fun fork(sessionId: String): Unit =
        throw UnsupportedOperationException("fork 在 M3 实现")

    /** Todo 列表（M3） */
    suspend fun getTodos(): List<String> =
        throw UnsupportedOperationException("getTodos 在 M3 实现")
}
