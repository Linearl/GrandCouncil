package com.grandcouncil.remote.repository

import com.grandcouncil.remote.agent.HistoryCursor
import com.grandcouncil.remote.api.dto.HistoryDeltaEnvelopeDto
import com.grandcouncil.remote.api.dto.HistoryMessageDto
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.model.ToolCall

/**
 * tl2163 历史增量合并（tl2329：增量不得覆盖旧消息）。
 *
 * 直连与代理模式共用同一套解析与合并逻辑（任务书要求「复用同一套解析与合并逻辑」）。
 *
 * 旧缺陷（tl2329 现场）：两条路径都把 /history 响应「直接替换」屏幕消息列表——
 * 带 cursor 的增量响应里只有新增的那几条，替换后旧消息整屏消失；首读 4 条、二读空增量、
 * 再来 1 条时屏幕分别只剩 4、0、1 条（评审第一节、图证 27/28/31）。
 *
 * 正确语义（本模块）：
 *  - 全量（顶层数组 / reset=true）→ 整体替换，这是「新的完整前缀」；
 *  - 增量 envelope（reset=false）→ **追加**到既有前缀之后，前缀不动；
 *  - 增量但前缀对不上（head/count/digest 校验失败）→ 丢弃增量、走全量重读（调用方 [HistoryMergeResult.NeedFullReload]）。
 *
 * 顺序、ID、重复文字均按原始列表保序（不排序、不按 id 去重——serve 侧 id 可能重复，
 * 稳定性靠 index 化由调用方 `mapIndexed` 保证，见 SessionDetailViewModel）。
 * 计数包含 system 消息（游标口径与 serve X-History-Cursor 一致），展示过滤在本模块之外做。
 */
object HistoryMerge {

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** 解析 /history 响应体（顶层数组=全量；顶层对象=增量 envelope）。与旧 parseHistoryBody 同口径。 */
    fun parseMessages(raw: String): List<HistoryMessageDto> {
        if (raw.isBlank()) return emptyList()
        return try {
            val element = json.parseToJsonElement(raw)
            when (element) {
                is kotlinx.serialization.json.JsonArray ->
                    json.decodeFromJsonElement(
                        kotlinx.serialization.builtins.ListSerializer(HistoryMessageDto.serializer()),
                        element,
                    )
                is kotlinx.serialization.json.JsonObject -> {
                    val envelope = json.decodeFromJsonElement(HistoryDeltaEnvelopeDto.serializer(), element)
                    envelope.messages
                }
                else -> emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 顶层是否为增量 envelope（对象）而非全量数组。用于判定合并方向。 */
    fun isDeltaEnvelope(raw: String): Boolean {
        if (raw.isBlank()) return false
        return try {
            val element = json.parseToJsonElement(raw)
            element is kotlinx.serialization.json.JsonObject
        } catch (e: Exception) {
            false
        }
    }

    /** 解析 envelope 的 head/cursor/reset 字段（全量数组时返回 null）。 */
    fun envelopeInfo(raw: String): Triple<Int, String, Boolean>? {
        if (raw.isBlank()) return null
        return try {
            val element = json.parseToJsonElement(raw)
            if (element is kotlinx.serialization.json.JsonObject) {
                val envelope = json.decodeFromJsonElement(HistoryDeltaEnvelopeDto.serializer(), element)
                Triple(envelope.head, envelope.cursor, envelope.reset)
            } else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 合并历史：把一次 /history 响应应用到已有的完整前缀 [existing]。
     *
     * @param raw 响应体原文（数组或 envelope）
     * @param existing 既有完整消息列表（已展示过滤，但顺序/条数与游标口径需一致——调用方保证）
     * @param cursor 客户端持有游标（含 count=前缀条数、digest=前缀哈希；用于校验增量前缀）
     * @param responseCursorHeader X-History-Cursor 响应头（服务端宣称的前缀位置）
     */
    fun merge(
        raw: String,
        existing: List<HistoryMessageDto>,
        cursor: HistoryCursor?,
        responseCursorHeader: String?,
    ): HistoryMergeResult {
        val messages = parseMessages(raw)
        val isDelta = isDeltaEnvelope(raw)

        if (!isDelta) {
            // 全量：整体替换（新完整前缀）
            return HistoryMergeResult.Full(messages, parseCursorOrNull(responseCursorHeader))
        }

        val info = envelopeInfo(raw)
        val head = info?.first ?: 0
        val isReset = info?.third == true

        if (isReset) {
            // reset=true：服务端失配回退全量，messages 即完整前缀 → 整体替换
            return HistoryMergeResult.Full(messages, parseCursorOrNull(responseCursorHeader))
        }

        // 前缀校验（任务书：缺前缀或身份不符须回读全量，前缀不可跨设备/项目/会话混用）
        val prefixMatches = cursor != null &&
            cursor.count == existing.size &&
            head == existing.size &&
            responseCursorHeader != null &&
            parseCursorOrNull(responseCursorHeader)?.digest == info?.second

        return if (prefixMatches) {
            // 增量：追加到既有前缀之后
            HistoryMergeResult.Delta(
                merged = existing + messages,
                newCursor = parseCursorOrNull(responseCursorHeader),
            )
        } else {
            // 前缀不符：本次走全量重读（不覆盖旧画面，调用方负责重新请求）
            HistoryMergeResult.NeedFullReload
        }
    }
}

/** 历史合并结果 */
sealed class HistoryMergeResult {
    /** 全量响应（或 reset）：完整替换 */
    data class Full(
        val messages: List<HistoryMessageDto>,
        val newCursor: HistoryCursor?,
    ) : HistoryMergeResult()

    /** 增量响应且前缀校验通过：追加合并 */
    data class Delta(
        val merged: List<HistoryMessageDto>,
        val newCursor: HistoryCursor?,
    ) : HistoryMergeResult()

    /** 增量但前缀不符：需回读全量（调用方重新发起全量请求） */
    object NeedFullReload : HistoryMergeResult()
}

/** 解析 `X-History-Cursor: v1:<count>:<digest>` 头（tl2163 格式）；无效返回 null */
fun parseCursorOrNull(header: String?): HistoryCursor? {
    if (header.isNullOrBlank()) return null
    val parts = header.trim().split(":")
    if (parts.size < 3) return null
    val count = parts[1].toIntOrNull() ?: return null
    val digest = parts[2]
    return if (digest.isEmpty()) null else HistoryCursor(count, digest)
}
