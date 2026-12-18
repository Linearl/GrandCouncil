package com.grandcouncil.remote.repository

import com.grandcouncil.remote.agent.HistoryCursor
import com.grandcouncil.remote.api.dto.HistoryMessageDto
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.model.ToolCall

/**
 * tl2329：历史加载与合并的「响应」。直连与代理两条数据源都产出这个结构，
 * 由 VM 据此更新屏幕（增量追加 / 全量替换 / 需全量重读）。
 */
sealed class HistoryLoadOutcome {
    /** 成功：完整消息列表（已合并前缀+增量），以及应保存的新游标 */
    data class Success(
        val messages: List<HistoryMessageDto>,
        val newCursor: HistoryCursor?,
    ) : HistoryLoadOutcome()

    /** 本次是增量但前缀不符，需要调用方走全量重读（不覆盖旧画面） */
    object NeedFullReload : HistoryLoadOutcome()

    /** 请求失败（网络/非 2xx/坏包）：调用方保留旧画面并显示可重试错误 */
    data class Failure(val error: Throwable) : HistoryLoadOutcome()
}

/**
 * tl2329：一次历史读取的结果解析器。把「响应原文 + 既有前缀 + 既有游标 + 响应头」
 * 归一成 [HistoryLoadOutcome]，两条数据源共用（任务书要求「复用同一套解析与合并逻辑」）。
 *
 * [existingFull] 是**完整的、已展示过滤后**的消息列表（前缀口径与游标一致）。
 * 若响应解析失败（坏包）→ Failure（保留旧画面）。
 */
object HistoryLoader {

    fun apply(
        raw: String,
        existingFull: List<HistoryMessageDto>,
        cursor: HistoryCursor?,
        responseCursorHeader: String?,
    ): HistoryLoadOutcome {
        // 坏包判定：非空且不是合法 JSON 顶层（数组/对象）→ 失败，不覆盖旧画面
        if (raw.isNotBlank() && !isParsableJson(raw)) {
            return HistoryLoadOutcome.Failure(IllegalStateException("历史响应格式异常"))
        }
        return when (val merged = HistoryMerge.merge(raw, existingFull, cursor, responseCursorHeader)) {
            is HistoryMergeResult.Full -> HistoryLoadOutcome.Success(merged.messages, merged.newCursor)
            is HistoryMergeResult.Delta -> HistoryLoadOutcome.Success(merged.merged, merged.newCursor)
            HistoryMergeResult.NeedFullReload -> HistoryLoadOutcome.NeedFullReload
        }
    }

    private fun isParsableJson(raw: String): Boolean {
        return try {
            val el = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.parseToJsonElement(raw)
            el is kotlinx.serialization.json.JsonArray || el is kotlinx.serialization.json.JsonObject
        } catch (e: Exception) {
            false
        }
    }
}

/** tl2329：HistoryMessageDto → RemoteMessage（展示层转换，与 ReasonixAdapter 同口径） */
fun HistoryMessageDto.toRemoteMessage(): RemoteMessage = RemoteMessage(
    id = toolCallId?.takeIf { it.isNotBlank() } ?: "msg-${content.hashCode()}",
    role = when (role) {
        "user" -> Role.USER
        "assistant" -> Role.ASSISTANT
        "tool" -> Role.TOOL
        "notice" -> Role.NOTICE
        else -> Role.NOTICE
    },
    content = content,
    reasoning = reasoning,
    toolCalls = toolCalls?.map { ToolCall(id = it.id, name = it.name, arguments = it.arguments) }
        ?: emptyList(),
)
