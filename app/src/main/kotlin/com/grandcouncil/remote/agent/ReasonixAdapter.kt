package com.grandcouncil.remote.agent

import com.grandcouncil.remote.api.ReasonixApi
import com.grandcouncil.remote.api.dto.HistoryMessageDto
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.RemoteSession
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.model.ToolCall
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** tl2163 增量游标：客户端持有的历史前缀位置（count=条数，digest=前缀哈希链） */
data class HistoryCursor(val count: Int, val digest: String)

/** tl2163 游标存储（进程内，按会话 path 键控）。后续可扩展 DataStore 持久化。 */
object HistoryCursorStore {
    private val map = java.util.concurrent.ConcurrentHashMap<String, HistoryCursor>()
    fun load(path: String): HistoryCursor? = map[path]
    fun save(path: String, cursor: HistoryCursor?) {
        if (cursor == null) map.remove(path) else map[path] = cursor
    }
}

/** 解析 `X-History-Cursor: v1:<count>:<digest>` 头（tl2163 格式） */
fun parseCursor(header: String): HistoryCursor? {
    val parts = header.trim().split(":")
    if (parts.size < 3) return null
    val count = parts[1].toIntOrNull() ?: return null
    val digest = parts[2]
    return if (digest.isEmpty()) null else HistoryCursor(count, digest)
}

/**
 * Reasonix serve 适配实现（v1，26 端点协议 M0 已实测验证）。
 * M1 实现 listSessions + loadSessionHistory（只读）；其余方法走 AgentAdapter 默认实现。
 */
class ReasonixAdapter(
    private val api: ReasonixApi,
    private val historyCursorStore: HistoryCursorStore = HistoryCursorStore,
) : AgentAdapter {

    override val agentType: AgentType = AgentType.REASONIX

    /** A1 能力字典：Reasonix serve 实际支持集 */
    override fun supports(feature: Feature): Boolean = when (feature) {
        Feature.STREAMING, Feature.APPROVAL, Feature.MODELS, Feature.CONTEXT,
        Feature.DELETE_SESSION, Feature.NEW_SESSION, Feature.EXPORT -> true
        // serve 已具备 /takeover-session（fork 合入 #8749）；任务 538：GC 侧释放统一走
        // 设备级 /heartbeat release，/release-session 已从 GC 删除
        Feature.TAKEOVER -> true
    }

    override suspend fun listSessions(): List<RemoteSession> =
        api.listSessions().map { dto ->
            RemoteSession(
                id = dto.name,
                title = dto.title?.takeIf { it.isNotBlank() } ?: dto.name,
                turns = dto.turns ?: 0,
                isCurrent = dto.current ?: false,
                heldBy = when (dto.heldBy) {
                    "me" -> HeldBy.ME
                    "other" -> HeldBy.OTHER
                    else -> HeldBy.FREE
                },
                agent = AgentType.REASONIX,
                path = dto.path,
                group = dto.group ?: "",
                // tl2217: desktopLabel 优先 manual（用户手动改名），auto 兜底；
                // 无 registry 条目时留空，UI 回退 title（与桌面 tab 显示一致）
                desktopLabel = dto.desktopLabel ?: "",
                desktopLabelSource = dto.desktopLabelSource ?: "",
            )
        }

    override suspend fun loadSessionHistory(session: RemoteSession): List<RemoteMessage> {
        // tl2329：走增量合并读取（合并前缀 + 增量，不覆盖旧消息）；NeedFullReload 时回读全量。
        // 为兼容旧接口（直接返回完整列表）在此包一层。
        val outcome = loadSessionHistoryMerged(session, existing = emptyList(), existingCursor = historyCursorStore.load(session.path))
        val messages = when (outcome) {
            is com.grandcouncil.remote.repository.HistoryLoadOutcome.Success -> outcome.messages
            else -> parseHistoryBody(fetchHistoryRaw(session))
        }
        return messages.filter { it.role != "system" }.map { it.toRemoteMessage() }
    }

    /**
     * tl2329：增量历史读取（合并语义）。
     *
     * @param existing 已展示的完整消息列表（前缀口径与游标一致）
     * @param existingCursor 客户端持有游标（前缀校验用）
     * @return [com.grandcouncil.remote.repository.HistoryLoadOutcome]（Success 含合并后完整列表 + 新游标；
     *  NeedFullReload 表示前缀不符需回读全量；Failure 保留旧画面）
     */
    suspend fun loadSessionHistoryMerged(
        session: RemoteSession,
        existing: List<HistoryMessageDto>,
        existingCursor: HistoryCursor?,
    ): com.grandcouncil.remote.repository.HistoryLoadOutcome {
        // /history 返回「当前绑定会话」的历史——先 /resume 切换到目标会话
        // （会话被其他进程占用时 serve 返回 409，此处向上抛出由 UI 提示）
        api.resume(JsonObject(mapOf("path" to JsonPrimitive(session.path))))
        val cached = existingCursor ?: historyCursorStore.load(session.path)
        val resp = if (cached != null) {
            api.history(since = cached.count, prefix = cached.digest)
        } else {
            api.history()
        }
        if (!resp.isSuccessful) {
            return com.grandcouncil.remote.repository.HistoryLoadOutcome.Failure(
                IllegalStateException("HTTP ${resp.code()}"),
            )
        }
        val raw = resp.body()?.string().orEmpty()
        val cursorHeader = resp.headers()["X-History-Cursor"]
        val outcome = com.grandcouncil.remote.repository.HistoryLoader.apply(
            raw = raw,
            existingFull = existing,
            cursor = cached,
            responseCursorHeader = cursorHeader,
        )
        if (outcome is com.grandcouncil.remote.repository.HistoryLoadOutcome.Success && outcome.newCursor != null) {
            historyCursorStore.save(session.path, outcome.newCursor)
        }
        return outcome
    }

    /** 拉一次历史原文（NeedFullReload 回读全量用） */
    private suspend fun fetchHistoryRaw(session: RemoteSession): String {
        historyCursorStore.save(session.path, null)
        val resp = api.history()
        return resp.body()?.string().orEmpty()
    }

    /**
     * 解析 /history 响应体：顶层数组（全量）或 envelope 对象（增量）。
     * 两种形态的 messages 元素同构（HistoryMessageDto），统一返回 List。
     */
    private fun parseHistoryBody(raw: String): List<HistoryMessageDto> {
        if (raw.isBlank()) return emptyList()
        return try {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val element = json.parseToJsonElement(raw)
            when (element) {
                is kotlinx.serialization.json.JsonArray ->
                    json.decodeFromJsonElement(
                        kotlinx.serialization.builtins.ListSerializer(HistoryMessageDto.serializer()),
                        element,
                    )
                is kotlinx.serialization.json.JsonObject -> {
                    val envelope = json.decodeFromJsonElement(
                        com.grandcouncil.remote.api.dto.HistoryDeltaEnvelopeDto.serializer(),
                        element,
                    )
                    envelope.messages
                }
                else -> emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

private fun HistoryMessageDto.toRemoteMessage(): RemoteMessage = RemoteMessage(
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
