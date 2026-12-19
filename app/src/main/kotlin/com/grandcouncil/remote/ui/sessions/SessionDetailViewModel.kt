package com.grandcouncil.remote.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grandcouncil.remote.api.SseClient
import com.grandcouncil.remote.api.dto.ApprovalEventDto
import com.grandcouncil.remote.api.dto.ServeEventKind
import com.grandcouncil.remote.api.dto.ToolEventDto
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.RemoteSession
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.ui.AppPreferences
import com.grandcouncil.remote.model.ToolCall
import com.grandcouncil.remote.model.ToolCallStatus
import com.grandcouncil.remote.repository.LeasePolicy
import com.grandcouncil.remote.repository.SessionRepository
import com.grandcouncil.remote.repository.toRemoteMessage
import retrofit2.HttpException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** 工具调用状态（流式） */
data class ChatTool(
    val id: String,
    val name: String,
    val args: String,
    val output: String = "",
    val error: String = "",
    val durationMs: Long = 0,
    val status: ToolCallStatus = ToolCallStatus.RUNNING,
)

/** 正在流式构建的 assistant 消息 */
/** tl2353: 模型选项 */
data class ModelOption(
    val id: String,
    val name: String,
    val description: String,
)

data class StreamingMessage(
    val reasoning: String = "",
    val text: String = "",
    val tools: List<ChatTool> = emptyList(),
) {
    val isEmpty: Boolean get() = reasoning.isEmpty() && text.isEmpty() && tools.isEmpty()
}

/** 会话详情状态（聊天） */
data class SessionDetailUiState(
    val loading: Boolean = true,
    val messages: List<RemoteMessage> = emptyList(),
    val streaming: StreamingMessage? = null,
    val running: Boolean = false,
    val statusText: String = "",
    val pendingApproval: ApprovalEventDto? = null,
    /** 工具审批模式：ask | auto | yolo（PC 端三档，避免被审批卡住） */
    val approvalMode: String? = null,
    /** tl2380：协作模式（normal/plan/goal/autopilot，= rx collaborationMode） */
    val collaborationMode: String = CollaborationMode.NORMAL.wire,
    /** tl2380：goal 档的目标文本（goal 模式专用） */
    val goal: String = "",
    /** 已主动释放所有权（详情页提示状态） */
    val ownershipReleased: Boolean = false,
    /** 「释放所有权」按钮进行中（设备级 /heartbeat release 等待） */
    val releasingOwnership: Boolean = false,
    /** 释放所有权的一次性反馈消息（成功/失败；UI 消费后清空） */
    val releaseMessage: String? = null,
    val error: String? = null,
    /**
     * 操作失败的可见反馈（接管失败 / 发送失败 / 审批模式切换失败等），UI 以持续可见的提示条展示，
     * 消费后调 [SessionDetailViewModel.clearActionNotice]。
     *
     * 与 [error] 分开：error 是「会话加载失败」用的，只在没有任何消息时才显示；
     * 操作失败若也写进 error，在有历史消息的会话里用户完全看不到。
     */
    val actionNotice: String? = null,
    /** T7 上下文用量：(used, window) token；null=未加载/不可用 */
    val contextUsed: Int? = null,
    val contextWindow: Int? = null,
    /** T5 发送失败后待恢复的输入框文本（UI 消费后调 clearRestoreInput） */
    val restoreInput: String? = null,
    /** tl2330：输入框草稿（按会话身份隔离，切换会话时各留各的；UI 读写 state.input） */
    val input: String = "",
    /** tl2353: 当前选择的模型 ID */
    val currentModel: String = "mimo-v2.6-pro",
    /** tl2353: 可用模型列表 */
    val availableModels: List<ModelOption> = emptyList(),
    /** tl2353: 模型切换是否生效中 */
    val modelSwitching: Boolean = false,
    /** 联网搜索意图注入开关（文档 §2.2） */
    val webSearchEnabled: Boolean = false,
    val webSearchPrompt: String = AppPreferences.DEFAULT_WEB_SEARCH_PROMPT,
    /** 思考档位（auto=不干预；disabled/low/high/max 对应 /effort） */
    val effortLevel: String = "auto",
    /** serve 拒绝 /effort（不支持）→ 思考按钮置灰 */
    val effortUnsupported: Boolean = false,
    /** tl2375：当前模型的 effort 候选档位（entry.effort.levels，auto 先行）；空=未加载 */
    val effortLevels: List<String> = emptyList(),
    /** 右上角「新建对话」进行中（POST /new 等待） */
    val newSessionBusy: Boolean = false,
    /** serve 能力宣告含 "child-session"（任务 540：serve 实验开关开才显示派生入口；探测失败=false 静默） */
    val childSessionAvailable: Boolean = false,
    /** 「派生会话」进行中（POST /spawn-child-session 等待） */
    val spawnChildBusy: Boolean = false,
    /** 发送后排队提示（§1.3：submit 后 3-5s 无事件） */
    val queued: Boolean = false,
    /** 「接管」按钮进行中（POST /takeover-session 等待） */
    val takingOver: Boolean = false,
    /** 本页内已成功获取所有权。会话快照 heldBy 不会变，界面与发送检查以这个为准（见 isHeldLocally） */
    val acquiredHere: Boolean = false,
    /** 正在等待桌面端确认：界面显示「请在电脑上点允许」（见 takeoverWaitingText） */
    val takingOverNotice: Boolean = false,
    /** 本次接管走的是强制通道（不等电脑端确认）。按钮文字不提「等待确认」 */
    val forcingTakeover: Boolean = false,
    /** 上一次接管因为「电脑端没人确认」失败，通知条上提供了「仍然接管」（见 shouldOfferForceTakeover） */
    val forceTakeoverOffered: Boolean = false,
    /** 电脑端已同意接管，但它手上的回合还没让出，正在等服务端完成（见 repository.TakeoverPoll） */
    val takeoverPending: Boolean = false,
    /** GC-22 远程附件：已物化的 @ref（非空=随下条消息发送；内容物化在 PC 端，无手机路径外泄） */
    val attachmentRef: String? = null,
    /** 附件上传中（fail-closed：true 时禁发） */
    val attachmentUploading: Boolean = false,
    /** 附件上传失败提示（UI 消费后清空） */
    val attachmentError: String? = null,
    /** tl2334：审批请求提交中（原卡保留、按钮禁用防重复点击） */
    val approvalSubmitting: Boolean = false,
    /** tl2334：审批请求失败后允许重试（原卡保留 + retryable=true） */
    val approvalRetryable: Boolean = false,

    // ---- tl2222 代理模式专属字段 ----

    /** 代理模式（true=GET /tabs + POST /p/<id>/inbox/items + GET /tabs/events；false=直连模式现状） */
    val desktopProxyMode: Boolean = false,
    /** 代理模式 tab 元数据（GET /tabs 列表项；null=未加载/非代理模式） */
    val tabEntry: com.grandcouncil.remote.api.dto.TabListEntryDto? = null,
    /** 代理模式 activityStatus（thinking|streaming|waiting_confirmation|background_job|paused|error） */
    val activityStatus: String = "",
    /** 代理模式：遥控开 tab 进行中（POST /tabs/open 等待冷启动 ~9-28s） */
    val remoteOpening: Boolean = false,
    /** 代理模式：遥控关 tab 进行中（POST /tabs/<id>/close 等待） */
    val remoteClosing: Boolean = false,
    /** 代理模式：disposition 驱动的排队提示（"immediate"=立即派发 / "followup"=回合结束发送） */
    val inboxDisposition: String? = null,
)

/** 审批模式三档（对应 serve ask/auto/yolo）。label 只用于界面显示，wire 是发给 serve 的协议值——改 label 不影响协议 */
/** 工具审批模式（= rx toolApprovalMode，types.ts:1416：ask/auto/yolo 三档，无 dontAsk） */
enum class ApprovalMode(val wire: String, val label: String) {
    ASK("ask", "询问"),
    AUTO("auto", "自动"),
    YOLO("yolo", "放行"),
}

/**
 * 协作模式（= rx collaborationMode）。
 *
 * tl2380 修正（rx 线 task 465 两轴矩阵澄清）：**collaborationMode 是合成标签非互斥档**——
 * 优先级 plan>goal>autopilot>normal，autopilot 是**正交 flag**（可与 goal 同存）不是第 4 档。
 * /composer-profile 只收 normal/plan/goal（autopilot 待 tl2382 rx 端点支持）。
 * goal 与 autopilot 同投行为待 rx tl2382 回执口径后定。
 */
enum class CollaborationMode(val wire: String, val label: String) {
    NORMAL("normal", "普通"),
    PLAN("plan", "计划"),
    GOAL("goal", "目标"),
    // AUTOPILOT 是正交 flag 不是互斥档——此处保留枚举供 UI 显示，实际提交走 flag（待 tl2382 口径）
    AUTOPILOT("autopilot", "自动驾驶"),
}


/**
 * tl2340：会话详情页持有的连接配置是否已「生效性」变更（需要断开重连）。
 *
 * 判据字段=参与请求构造/事件流的全部连接参数（baseUrl/authMode/token/password/projectId/
 * timeoutMs/allowSelfSignedTls/desktopProxyMode）；name/color/type 等纯展示元数据变更不算——
 * 那些不需要重连（ConnectionProfile.copy 的非连接字段）。
 *
 * 纯函数，JVM 可测（破坏即红：漏判一个连接字段=配置改了却不断开重连，回到 tl2340 现场）。
 */
fun ConnectionProfile.isEffectivelyDifferentFrom(other: ConnectionProfile): Boolean {
    if (this === other) return false
    return baseUrl.trim() != other.baseUrl.trim() ||
        authMode != other.authMode ||
        token != other.token ||
        password != other.password ||
        (projectId ?: "") != (other.projectId ?: "") ||
        timeoutMs != other.timeoutMs ||
        allowSelfSignedTls != other.allowSelfSignedTls ||
        desktopProxyMode != other.desktopProxyMode
}

/** tl2340：配置已修改正在重连的提示文案（UI 与 VM 共用单一真相源） */
const val CONFIG_RECONNECTING_NOTICE = "配置已修改，正在重新连接…"

class SessionDetailViewModel(
    private val session: RemoteSession?,
    private val repository: SessionRepository,
    private val prefs: AppPreferences,
    initialProfile: ConnectionProfile,
    initialSseClient: SseClient? = null,
) : ViewModel() {

    /** tl2340：当前生效的连接配置（配置页改动后由 [reconnectOnProfileChange] 切换） */
    private var profile: ConnectionProfile = initialProfile
    private var sseClient: SseClient = initialSseClient ?: SseClient.forProfile(initialProfile)
    /** 在飞 SSE 事件流协程（tl2340 断开重连时 cancel） */
    private var sseJob: kotlinx.coroutines.Job? = null

    // ---- tl2329 历史增量合并状态（前缀口径与游标一致，含 system 消息） ----

    /** 已展示的完整历史前缀（HistoryMessageDto，含 system；供增量合并校验用） */
    private var historyPrefix: List<com.grandcouncil.remote.api.dto.HistoryMessageDto> = emptyList()

    /** 客户端持有游标（count=前缀条数，digest=前缀哈希） */
    private var historyCursor: com.grandcouncil.remote.agent.HistoryCursor? = null

    /** tl2329：历史请求代次（丢弃旧请求晚到的响应；双首载去重） */
    private var loadGeneration = 0
    private var loadingInFlight = false

    /** tl2349: 定时轮询增量消息的协程 Job */
    private var historyPollingJob: kotlinx.coroutines.Job? = null

    // ---- tl2330：输入草稿按会话身份隔离 ----

    /** 稳定会话身份键（连接标识+项目作用域+会话标识；未创建草稿独立区分） */
    private val draftKey: String = ChatDraftStore.keyFor(
        profile = initialProfile,
        session = session,
        draftTag = initialProfile.projectId?.takeIf { it.isNotBlank() } ?: "draft",
    )

    private val _uiState = MutableStateFlow(SessionDetailUiState())

    /** tl2354: 乐观用户消息保留窗口（毫秒）——超过视为已落盘/异常，不再保留防双绘 */
    private val OPTIMISTIC_KEEP_MS = 120_000L
    val uiState: StateFlow<SessionDetailUiState> = _uiState.asStateFlow()

    init {
        // tl2222：代理模式判定（ConnectionProfile 设备级开关）
        // tl2372：移除接管模式全面代理化——恒代理（忽略 profile.desktopProxyMode 存储值）
        val isProxyMode = true
        _uiState.value = _uiState.value.copy(desktopProxyMode = isProxyMode)

        // 收集联网/思考偏好（文档 §2.2 / §3.2 持久化）
        if (!isProxyMode) {
            // 直连模式：心跳/租约/接管链（代理模式结构性不启动——心跳/租约/接管 UI 只属于直连模式）
            startHeartbeat()
        }

        // tl2349: 定时轮询增量消息（透明原则：工作过程中实时看到进展）
        startHistoryPolling()
        viewModelScope.launch {
            prefs.webSearch.collect { enabled ->
                _uiState.value = _uiState.value.copy(webSearchEnabled = enabled)
            }
        }
        viewModelScope.launch {
            prefs.webSearchPrompt.collect { prompt ->
                _uiState.value = _uiState.value.copy(webSearchPrompt = prompt)
            }
        }
        viewModelScope.launch {
            prefs.effortLevel.collect { level ->
                _uiState.value = _uiState.value.copy(effortLevel = level)
            }
        }
        // 任务 540：探测 serve 能力宣告（实验开关开才有 "child-session"）；
        // 失败按不可用处理（老 serve/开关关 → 入口不出现，静默零暴露）。
        viewModelScope.launch {
            val caps = repository.capabilities(profile).getOrNull().orEmpty()
            _uiState.value = _uiState.value.copy(childSessionAvailable = caps.contains("child-session"))
        }
        // tl2330：恢复本会话草稿（输入文字 + 附件状态，按 draftKey 隔离）
        restoreDraft()
        load()
        startEventStream(true)  // tl2372: 恒代理
    }

    /**
     * tl2349: 启动定时轮询增量消息（透明原则：工作过程中实时看到进展）
     *
     * 每 5 秒检查一次增量消息，对比本地列表追加新消息。
     * 复用 reloadAfterGap() 方法，避免重复实现增量拉取逻辑。
     */
    private fun startHistoryPolling() {
        historyPollingJob?.cancel()
        historyPollingJob = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5000) // 5 秒轮询一次
                try {
                    reloadAfterGap()
                } catch (e: Exception) {
                    // 轮询失败不影响主流程，下次继续
                    e.printStackTrace()
                }
            }
        }
    }

    /** tl2330：从草稿存储恢复本会话输入（切换会话时各留各的，互不串） */
    private fun restoreDraft() {
        val draft = ChatDraftStore.load(draftKey)
        _uiState.value = _uiState.value.copy(
            input = draft.text,
            attachmentRef = draft.attachmentRef,
            attachmentUploading = draft.attachmentUploading,
        )
    }

    /** tl2330：输入框文字变更（写入本会话草稿，隔离存储） */
    fun setInput(text: String) {
        _uiState.value = _uiState.value.copy(input = text)
        val draft = ChatDraftStore.load(draftKey).copy(text = text)
        ChatDraftStore.save(draftKey, draft)
    }

    /** tl2330：附件状态变更同步草稿（隔离存储） */
    private fun syncDraftAttachment() {
        val cur = _uiState.value
        val draft = ChatDraftStore.load(draftKey).copy(
            attachmentRef = cur.attachmentRef,
            attachmentUploading = cur.attachmentUploading,
        )
        ChatDraftStore.save(draftKey, draft)
    }

    /** tl2330：发送成功后消费草稿（正文与附件已发出，清空本会话草稿） */
    private fun consumeDraft() {
        ChatDraftStore.clear(draftKey)
        _uiState.value = _uiState.value.copy(input = "", attachmentRef = null, attachmentUploading = false)
    }

    /**
     * tl2340：（重）启事件流。先停掉在飞 SSE（断开此前的会话连接），再按当前 profile 起新流。
     * 直连=POST /events；代理=GET /tabs/events。
     */
    private fun startEventStream(proxyMode: Boolean) {
        sseJob?.cancel()
        sseJob = null
        if (proxyMode) observeProxyTabsEvents() else observeEvents()
    }

    fun load() {
        // tl2329：双首载去重——init{} 与 SessionDetailScreen LaunchedEffect 各触发一次 load()，
        // 有效进入只应触发一组恢复和读取。若已有在飞读取且代次一致，跳过重复触发。
        val gen = ++loadGeneration
        viewModelScope.launch {
            // 保留能力探测结果（任务 540）：load 全量重置不能抹掉入口显隐判定
            // 保留「本页内的持有状态」（acquiredHere / ownershipReleased）：接管成功后紧接着就会调 load()，
            // 全量重置会把它抹回去——20261127 第二版实测：接管返回 204 后界面仍只读，就是因为这个。
            // 这两个字段描述的是「用户在本页做过的操作」，不属于「会话内容」，重新加载内容时不应丢。
            // tl2222：代理模式保留 desktopProxyMode/tabEntry/activityStatus/inboxDisposition（load 重置不能抹掉模式与 tab 元数据）
            _uiState.value = SessionDetailUiState(
                loading = true,
                childSessionAvailable = _uiState.value.childSessionAvailable,
                acquiredHere = _uiState.value.acquiredHere,
                ownershipReleased = _uiState.value.ownershipReleased,
                desktopProxyMode = _uiState.value.desktopProxyMode,
                tabEntry = _uiState.value.tabEntry,
                activityStatus = _uiState.value.activityStatus,
                inboxDisposition = _uiState.value.inboxDisposition,
                approvalSubmitting = _uiState.value.approvalSubmitting,
                approvalRetryable = _uiState.value.approvalRetryable,
            )
            // tl2353 修复：填充可用模型列表（之前 availableModels 恒空，模型菜单点开无项=「没反应」）
            loadAvailableModels()
            if (session == null) {
                // 草稿模式（新建会话）：无历史，直接就绪
                _uiState.value = _uiState.value.copy(loading = false)
            } else if (_uiState.value.desktopProxyMode) {
                // tl2222 代理模式：正文走 GET /p/<id>/history（tl2163 cursor 增量）
                loadProxyHistory(gen)
            } else {
            loadDirectHistory(gen)
            // 读取当前审批模式（服务端为准）
            repository.getStatus(profile).onSuccess { status ->
                _uiState.value = _uiState.value.copy(
                    approvalMode = status.toolApprovalMode ?: ApprovalMode.ASK.wire,
                )
            }
            // T7 上下文用量（used/window）
            repository.getContext(profile).onSuccess { (used, window) ->
                if (window > 0) {
                    _uiState.value = _uiState.value.copy(contextUsed = used, contextWindow = window)
                }
            }
            }
        }
    }

    /**
     * tl2329：直连模式增量历史读取（合并语义，增量追加到既有前缀，不覆盖旧消息）。
     * 与 [loadProxyHistory] 同一套合并逻辑（任务书要求「复用同一套解析与合并逻辑」）。
     */
    private suspend fun loadDirectHistory(gen: Int) {
        val s = session ?: return
        repository.loadHistoryMerged(profile, s, historyPrefix, historyCursor).let { outcome ->
            applyHistoryOutcome(outcome, gen, onRetry = { loadDirectHistory(++loadGeneration) })
        }
    }

    /**
     * tl2329：把 HistoryMessageDto 前缀转成屏幕消息列表（展示过滤 + index 化保证 LazyColumn key 唯一）。
     * 顺序保序（老在上新在下）；content.hashCode 会重复故 index 化。
     */
    private fun toUniqueRemoteMessages(dtos: List<com.grandcouncil.remote.api.dto.HistoryMessageDto>): List<RemoteMessage> {
        return dtos
            .filter { it.role != "system" }
            .map { it.toRemoteMessage() }
            .mapIndexed { i, m -> m.copy(id = "h-$i-${m.id}") }
    }

    /**
     * tl2354 修：history 全量替换时保留「未落盘的乐观用户消息」。
     *
     * 背景（rx tl2355 契约 + 装机实测）：链A（GC 主路径）的 TURN_STARTED 帧**早于落盘**且 id 恒空——
     * GC 收到帧立即插入的用户消息，在随后的 history 轮询（tl2349 定时 5s）里尚不存在，
     * 直接全量替换会冲掉它（实测现象：先渲染→丢失→落盘后又出现）。
     *
     * 合并规则（去重用 content+role，不用 timestamp——落盘时间与帧时间可能不同，用 timestamp 会双绘）：
     * - history 消息为主（真实落盘数据）
     * - 旧画面中「role=user 且 id 为空（链A 乐观行）」且 history 中无同 (role, content) 的行 → 保留追加
     * - 链B（id 非空）乐观行：history 有同 id 即已落盘，自然被替换，无需保留
     * - 保守上限：仅保留最近 [OPTIMISTIC_KEEP_MS] 内的乐观行，超时视为已落盘/异常，不再保留
     */
    private fun mergeKeepingOptimisticUserMessages(
        historyMsgs: List<RemoteMessage>,
        previous: List<RemoteMessage>,
    ): List<RemoteMessage> {
        val historyKeys = historyMsgs.map { it.role to it.content }.toSet()
        val now = System.currentTimeMillis()
        val optimistic = previous.filter { m ->
            m.role == Role.USER &&
                m.id.isEmpty() &&  // 链A 乐观行（id 空）
                (m.role to m.content) !in historyKeys &&  // history 里没有同 (role, content) 行
                (now - (m.timestamp ?: 0L)) < OPTIMISTIC_KEEP_MS  // 只保留近期乐观行，超时放弃
        }
        return historyMsgs + optimistic
    }

    /**
     * tl2329：把一次历史读取结果应用到屏幕。
     * - Success：合并后的完整前缀 → 替换 messages（index 化保证 LazyColumn key 唯一）
     * - NeedFullReload：前缀不符 → 回读全量（仅该次走全量，记录流量代价）
     * - Failure：保留旧画面并显示可重试错误（503/损坏 JSON 不得渲染成「没有消息」）
     */
    private suspend fun applyHistoryOutcome(
        outcome: com.grandcouncil.remote.repository.HistoryLoadOutcome,
        gen: Int = loadGeneration,
        onRetry: suspend () -> Unit,
    ) {
        // tl2329：丢弃旧请求晚到的响应（代次已推进则本次结果作废，不覆盖新画面）
        if (gen != loadGeneration) return
        when (outcome) {
            is com.grandcouncil.remote.repository.HistoryLoadOutcome.Success -> {
                historyPrefix = outcome.messages
                historyCursor = outcome.newCursor
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    messages = mergeKeepingOptimisticUserMessages(toUniqueRemoteMessages(outcome.messages), _uiState.value.messages),
                    error = null,
                )
            }
            com.grandcouncil.remote.repository.HistoryLoadOutcome.NeedFullReload -> {
                // 前缀不符：本次走全量重读（仅该次，记录流量代价）——清游标后重试一次
                historyPrefix = emptyList()
                historyCursor = null
                onRetry()
            }
            is com.grandcouncil.remote.repository.HistoryLoadOutcome.Failure -> {
                val msg = outcome.error.message ?: "加载失败"
                val friendly = if (msg.contains("409")) {
                    "该会话正被桌面版等其他进程使用（只读保护）。\n请先在占用它的设备/窗口关闭该会话，再回来重试。"
                } else msg
                // 保留旧画面（不覆盖），只显示可重试错误
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    error = friendly,
                )
            }
        }
    }

    /**
     * tl2222 代理模式：加载正文（GET /p/<id>/history，tl2163 cursor 增量）。
     * 首读可能触发项目 serve 冷启动（~9-28s），失败展示 503 摘要。
     *
     * 前置：先 POST /resume 绑定目标会话——虚拟项目（global）的 history 只返回「当前绑定
     * 会话」，不先绑定就一直加载不出来（tl2222 根因）。resume 失败即止，不读 history。
     */
    private suspend fun loadProxyHistory(gen: Int) {
        val s = session ?: return
        val projectId = profile.projectId?.takeIf { it.isNotBlank() } ?: "global" // 取连接作用域的 projectId（path 提取会错拿 sessions）
        repository.resumeSession(profile, projectId, s.path).fold(
            onSuccess = {
                val outcome = repository.loadProjectHistoryMerged(profile, projectId, s.id, historyPrefix, historyCursor)
                applyHistoryOutcomeProxy(outcome, projectId, gen)
            },
            onFailure = { e ->
                if (gen == loadGeneration) _uiState.value = _uiState.value.copy(loading = false, error = proxyHistoryError(e))
            },
        )
    }

    /** tl2329 代理模式：应用历史读取结果（与 [applyHistoryOutcome] 同构，失败文案用 proxyHistoryError） */
    private suspend fun applyHistoryOutcomeProxy(
        outcome: com.grandcouncil.remote.repository.HistoryLoadOutcome,
        projectId: String,
        gen: Int = loadGeneration,
    ) {
        if (gen != loadGeneration) return
        when (outcome) {
            is com.grandcouncil.remote.repository.HistoryLoadOutcome.Success -> {
                historyPrefix = outcome.messages
                historyCursor = outcome.newCursor
                _uiState.value = _uiState.value.copy(
                    loading = false,
                    messages = mergeKeepingOptimisticUserMessages(toUniqueRemoteMessages(outcome.messages), _uiState.value.messages),
                    error = null,
                )
                // 加载 tab 元数据（activityStatus/remoteOpened 等）
                loadTabEntry()
            }
            com.grandcouncil.remote.repository.HistoryLoadOutcome.NeedFullReload -> {
                historyPrefix = emptyList()
                historyCursor = null
                val s = session ?: return
                val outcome2 = repository.loadProjectHistoryMerged(profile, projectId, s.id, emptyList(), null)
                if (outcome2 is com.grandcouncil.remote.repository.HistoryLoadOutcome.Success) {
                    historyPrefix = outcome2.messages
                    historyCursor = outcome2.newCursor
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        messages = mergeKeepingOptimisticUserMessages(toUniqueRemoteMessages(outcome2.messages), _uiState.value.messages),
                        error = null,
                    )
                } else {
                    _uiState.value = _uiState.value.copy(loading = false, error = "对话没有加载出来，请点「重试」")
                }
                loadTabEntry()
            }
            is com.grandcouncil.remote.repository.HistoryLoadOutcome.Failure -> {
                _uiState.value = _uiState.value.copy(loading = false, error = proxyHistoryError(outcome.error))
            }
        }
    }

    /** tl2222 代理模式：正文/绑定失败的用户可读文案（不透出内部状态码与异常原文） */
    private fun proxyHistoryError(e: Throwable): String {
        val msg = e.message ?: "加载失败"
        return if (msg.contains("503") || msg.contains("desktop tab bridge")) {
            "桌面代理桥未接线或桌面端版本过旧，请升级桌面端后重试"
        } else if (msg.contains("404")) {
            "桌面端需升级（无 /tabs 代理端点）"
        } else {
            "对话没有加载出来。请检查电脑上的 Reasonix 是否还在运行、网络是否连通，然后点「重试」"
        }
    }

    /** tl2222 代理模式：加载 tab 元数据（GET /tabs 列表中找本会话的 tab） */
    private suspend fun loadTabEntry() {
        val s = session ?: return
        repository.listTabs(profile).fold(
            onSuccess = { tabs ->
                val tab = tabs.firstOrNull { it.sessionName == s.id || it.sessionPath == s.path }
                if (tab != null) {
                    _uiState.value = _uiState.value.copy(
                        tabEntry = tab,
                        activityStatus = tab.activityStatus,
                        running = tab.running,
                    )
                }
            },
            onFailure = { /* tab 元数据加载失败不影响正文展示，静默 */ },
        )
    }

    override fun onCleared() {
        // tl2349: 停止定时轮询
        historyPollingJob?.cancel()
        historyPollingJob = null

        // 任务 538 + 702 A②：离开会话统一释放租约（会话级 /release-session 路径已删除）。
        // G2（tl1854 R5/S2 客户端配套，20261212）：释放带当前会话名——serve 端 releaseDeviceSession
        // 只摘掉这个会话（多会话并持时不连坐其他会话）；老 serve 忽略 name 走设备级（行为不变）。
        // 注意本回调是 onCleared（导航退出/Activity 销毁）而非 onStop：仅切后台时 VM 存活、
        // 心跳协程继续跑，接管链不断（行为矩阵见 repository/LeasePolicy.kt）。
        // 失败静默：serve 端仍有 90s 过期兜底。
        kotlinx.coroutines.GlobalScope.launch {
            repository.releaseDeviceLease(profile, profile.projectId, session?.id)
        }
        super.onCleared()
    }

    /** 设备租约心跳（间隔见 LeasePolicy.HEARTBEAT_INTERVAL_MS；90s 无心跳 → serve 释放租约）。
     *  G1（tl1854 R5/S1 会话级互斥守卫的客户端配套，20261212）：心跳是「远程设备正在使用会话」的
     *  存活信号——serve 端 remoteDeviceHoldsWrite 按前台会话名查心跳覆盖，未持有也发会让 serve
     *  把该设备记为前台同名会话的占用方，桌面端在该会话上被互斥守卫锁写（手机只是进页面看看，
     *  电脑却打不了字，直到 90s 过期）。所以只在持有态（本页获取且未交还）发；未持有循环空转零请求。 */
    fun startHeartbeat() {
        val s = session ?: return
        viewModelScope.launch {
            while (isActive) {
                if (heldLocally()) {
                    repository.heartbeat(profile, profile.projectId, s.id)
                }
                delay(LeasePolicy.HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    /** 主动释放所有权（显式按钮「交还给电脑」；G2：带会话名走 serve 端会话级释放，见 onCleared 注） */
    fun releaseOwnership() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(releasingOwnership = true, releaseMessage = null)
            repository.releaseDeviceLease(profile, profile.projectId, session?.id)
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        releasingOwnership = false,
                        ownershipReleased = true,
                        // 已交还：页面内「获取过」的记录同时作废，否则先获取再释放会被判成仍持有
                        acquiredHere = false,
                        releaseMessage = "已释放，电脑端可以继续使用这个会话",
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(
                        releasingOwnership = false,
                        actionNotice = "释放没有成功：${e.message ?: "未知错误"}",
                    )
                }
        }
    }

    /** UI 消费完释放反馈后清空（避免重复弹） */
    fun clearReleaseMessage() {
        _uiState.value = _uiState.value.copy(releaseMessage = null)
    }

    /** 本机当前是否持有会话（页面内的获取/释放结果优先于进页面时的快照，见 isHeldLocally） */
    private fun heldLocally(): Boolean = with(_uiState.value) {
        isHeldLocally(session?.heldBy, acquiredHere, ownershipReleased)
    }

    /**
     * 显式接管会话（「获取所有权」按钮触发；POST /p/<id>/takeover-session）。
     *
     * [force]：电脑端没人确认之后，用户在通知条上点了「仍然接管」——走协议里的强制通道，桌面端不弹确认框、
     * 直接接管，正在跑的回合会被中断（见 [shouldOfferForceTakeover]）。这是桌面端「超时按拒绝处理」
     * 这一设计缺口在 reasonix 侧修正之前的过渡做法。
     */
    fun takeover(force: Boolean = false) {
        val s = session ?: return
        if (_uiState.value.takingOver) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                takingOver = true,
                forcingTakeover = force,
                takeoverPending = false,
                actionNotice = null,
                takingOverNotice = true,
                forceTakeoverOffered = false,
            )
            repository.takeoverSession(
                profile,
                profile.projectId,
                s,
                force,
                onPending = { _uiState.value = _uiState.value.copy(takeoverPending = true) },
            )
                .onSuccess {
                    // 204 = 已接管（常规：桌面端用户点了允许；强制：桌面端没弹框直接放行）；或 202 之后服务端完成了让出。
                    // 记下「页面内已获取」，界面据此解锁输入——会话快照 heldBy 不会变，不能靠它（20261127 实测：成功后界面毫无变化）。
                    _uiState.value = _uiState.value.copy(
                        takingOver = false,
                        forcingTakeover = false,
                        takeoverPending = false,
                        acquiredHere = true,
                    )
                    load()
                }
                .onFailure { e ->
                    // 失败原因走 actionNotice（可见）。原先写 error，而有历史消息时 error 不显示——
                    // 用户点了「获取所有权」后界面毫无反应（20261127 实测），卡在无法输入。
                    val body = httpErrorBody(e)
                    _uiState.value = _uiState.value.copy(
                        takingOver = false,
                        forcingTakeover = false,
                        takeoverPending = false,
                        actionNotice = takeoverFailureMessage(e, body),
                        // 「电脑端没人确认」（旧桌面 409）与「等让出超时」（回合没跑完）才提供「仍然接管」；明确被拒绝的不提供
                        forceTakeoverOffered = !force && shouldOfferForceTakeover(e, body),
                    )
                }
        }
    }

    /** 显式「接管并发送」按钮路径（任务 36 Phase 0）：接管成功后若输入非空
     *  连带发送；input 为空则仅完成接管（输入框随后启用）。 */
    fun takeoverThenSend(text: String) {
        val s = session ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                takingOver = true,
                forcingTakeover = false,
                takeoverPending = false,
                actionNotice = null,
                takingOverNotice = true,
                forceTakeoverOffered = false,
            )
            repository.takeoverSession(profile, profile.projectId, s, onPending = {
                _uiState.value = _uiState.value.copy(takeoverPending = true)
            })
                .onSuccess {
                    _uiState.value = _uiState.value.copy(takingOver = false, takeoverPending = false, acquiredHere = true)
                    load()
                    if (text.isNotBlank()) send(text)
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(
                        takingOver = false,
                        takeoverPending = false,
                        actionNotice = takeoverFailureMessage(e, httpErrorBody(e)),
                        // 接管没成功，消息没发出去：文字放回输入框，不让用户白打一遍。
                        // UI 层在调用前已把输入框清空，靠 restoreInput 回填。
                        restoreInput = text.takeIf { it.isNotBlank() },
                    )
                }
        }
    }

    /** 接管失败时服务端给的错误说明（409 的具体原因在里面）；拿不到返回 null */
    private fun httpErrorBody(e: Throwable): String? =
        runCatching { (e as? HttpException)?.response()?.errorBody()?.string() }.getOrNull()

    /**
     * 切换工具审批模式（询问 / 自动 / 放行）。
     *
     * 先乐观更新界面，再通知服务端；通知失败时回滚到切换前的值并提示。
     * 不回滚的话，界面显示的档位会和服务端实际生效的不一致——审批模式关系到「哪些操作
     * 会自动放行」，这种不一致不能留。
     */
    /**
     * tl2380：切换协作模式（normal/plan/goal，POST /composer-profile 三轴合一）。
     * autopilot 不在此端点（rx composer_profile.go 只收 normal/plan/goal），暂不支持。
     * goal 档带 goal 文本；plan 档 rememberPlan（模式记忆）。
     *
     * tl2380 口径（rx app_modes.go:313-395 权威）：
     * - goal×autopilot 合法同开（dim-2 存活，goal 不清）——合成标签只是展示层
     * - autopilot 偏好未开时静默回落（产品语义非 bug，GC 不造拒绝提示）
     * - autopilot 隐含 yolo（assumed_yolo 留痕）
     */
    fun setCollaborationMode(mode: CollaborationMode, goalText: String = "", autopilot: Boolean = false) {
        val previous = _uiState.value.collaborationMode
        val previousGoal = _uiState.value.goal
        // tl2380：合成标签（plan>goal>autopilot>normal）+ goal×autopilot 同投（goal 存活）
        // composer-profile 传合成标签 wire；autopilot flag 走 tl2382（rx 端点），此处先传 "autopilot"
        val wire = when {
            mode == CollaborationMode.AUTOPILOT -> "autopilot"  // 待 tl2382 后端支持
            mode == CollaborationMode.GOAL -> "goal"
            mode == CollaborationMode.PLAN -> "plan"
            else -> "normal"
        }
        // tl2380 同投口径终版（rx tl2382 回执）：
        // - goal 空 + autopilot → goal 不清（保持 previousGoal，与 normal/plan/goal 空 goal 清空不同）
        // - goal 非空 + autopilot → goal 落盘（goalText）
        // - normal/plan/goal：空 goal 清空，非空落盘
        val newGoal = when {
            autopilot && goalText.isBlank() -> previousGoal  // autopilot 空 goal 不清
            mode == CollaborationMode.GOAL || autopilot -> goalText  // goal 档或 autopilot 非空 → 落盘
            else -> ""  // normal/plan 空 goal 清空
        }
        _uiState.value = _uiState.value.copy(
            collaborationMode = wire,
            goal = newGoal,
            actionNotice = null,
        )
        viewModelScope.launch {
            repository.setComposerProfile(
                profile,
                collaborationMode = wire,
                toolApprovalMode = _uiState.value.approvalMode ?: ApprovalMode.ASK.wire,
                goal = newGoal,
            ).onFailure {
                // 回滚
                if (_uiState.value.collaborationMode == wire) {
                    _uiState.value = _uiState.value.copy(collaborationMode = previous, goal = previousGoal)
                }
                _uiState.value = _uiState.value.copy(actionNotice = "协作模式切换失败，已恢复")
            }
        }
    }

    fun setApprovalMode(mode: ApprovalMode) {
        val previous = _uiState.value.approvalMode
        _uiState.value = _uiState.value.copy(approvalMode = mode.wire, actionNotice = null)
        viewModelScope.launch {
            repository.setApprovalMode(profile, mode.wire).onFailure {
                // 仅当期间用户没有再切到别的档位时才回滚，避免覆盖更新的选择
                if (_uiState.value.approvalMode == mode.wire) {
                    _uiState.value = _uiState.value.copy(approvalMode = previous)
                }
                _uiState.value = _uiState.value.copy(
                    actionNotice = "审批模式没有切换成功，已恢复为原来的设置",
                )
            }.onSuccess {
                // tl2376：切换后回读 /status 确认 rx 端真生效（rx 线核实：204 即生效，/status 实时反映）
                val status = repository.getStatus(profile).getOrNull()
                val actual = status?.toolApprovalMode
                if (actual != null && actual != mode.wire) {
                    _uiState.value = _uiState.value.copy(
                        approvalMode = actual,
                        actionNotice = "审批模式已切换，但服务端当前为「$actual」",
                    )
                }
            }
        }
    }

    /** tl2353 修复：加载可用模型列表（GET /models），填充 availableModels + 标注当前模型 + effort 候选 */
    private suspend fun loadAvailableModels() {
        // tl2374：models 是 serve 项目级端点，代理模式 baseUrl 是根需带 projectId 拼 /p/<id>/
        repository.models(profile, profile.projectId).onSuccess { entries ->
            val options = entries.filter { it.active }.map { entry ->
                ModelOption(
                    id = entry.ref,
                    name = entry.model.ifBlank { entry.ref },
                    description = entry.provider,
                )
            }
            val currentEntry = entries.firstOrNull { it.default }
                ?: entries.firstOrNull()
            val current = currentEntry?.ref ?: _uiState.value.currentModel
            // tl2375：当前模型的 effort 候选（entry.effort.levels，auto 先行；supported=false/空=不支持）
            val effort = currentEntry?.effort
            _uiState.value = _uiState.value.copy(
                availableModels = options,
                currentModel = current,
                effortLevels = if (effort?.supported == true && effort.levels.isNotEmpty()) {
                    effort.levels
                } else {
                    emptyList()  // 不支持 effort → effortLevels 空，UI 置灰
                },
                effortUnsupported = effort?.supported != true,
            )
        }.onFailure {
            // 拉取失败不阻塞主流程（模型菜单空，但会话可正常用）
        }
    }

    /** tl2353: 切换模型（真正切换 switchModel + 本地持久化） */
    fun selectModel(modelId: String) {
        val previous = _uiState.value.currentModel
        _uiState.value = _uiState.value.copy(
            currentModel = modelId,
            modelSwitching = true,
            actionNotice = null,
        )
        viewModelScope.launch {
            // tl2353 修复：真正切换（之前只本地持久化，rx 端没切）
            repository.switchModel(profile, modelId).fold(
                onSuccess = {
                    repository.saveModelSelection(profile, modelId)  // 本地持久化
                    _uiState.value = _uiState.value.copy(modelSwitching = false)
                },
                onFailure = {
                    // 回滚
                    if (_uiState.value.currentModel == modelId) {
                        _uiState.value = _uiState.value.copy(currentModel = previous)
                    }
                    _uiState.value = _uiState.value.copy(
                        actionNotice = "模型切换失败，已恢复为原来的设置",
                        modelSwitching = false,
                    )
                },
            )
        }
    }

    /** 常开事件流：聊天/审批/状态全部由它驱动（SSE 为唯一真相源；断线自动重连） */
    private fun observeEvents() {
        sseJob = viewModelScope.launch {
            // 重试风暴治理（20261214）：断线重连从固定 3s 改指数退避（3s→6s→…→60s 封顶），
            // 任一事件到达即归零——目标不可达时不再以 3s 节奏持续制造新建连接
            //（AP 客户端会话表/conntrack 压力源；网关根 /events 404 循环同被治理）
            var reconnectAttempt = 0
            while (true) {
                try {
                    sseClient.events(SseClient.eventsUrl(profile)).collect { event ->
                        reconnectAttempt = 0
                        // 任何事件到达 → 清除排队提示
                        if (_uiState.value.queued) {
                            _uiState.value = _uiState.value.copy(queued = false)
                        }
                        when (event.kind) {
                    ServeEventKind.TURN_STARTED -> {
                        // tl2354: 渲染用户消息（如果携带）
                        event.userMessage?.let { userMsg ->
                            // tl2355 契约：链A id 空（GC 主路径），用 (content, timestamp) 对齐；链B id 有，用 id 去重
                            val exists = if (userMsg.id.isNotEmpty()) {
                                // 链B：按 id 去重
                                _uiState.value.messages.any { it.id == userMsg.id }
                            } else {
                                // 链A：按 (content, timestamp) 对齐
                                _uiState.value.messages.any {
                                    it.role == Role.USER && it.content == userMsg.content && it.timestamp == userMsg.timestamp
                                }
                            }
                            if (!exists) {
                                val remoteMsg = RemoteMessage(
                                    id = userMsg.id,
                                    role = Role.USER,
                                    content = userMsg.content,
                                    timestamp = userMsg.timestamp,
                                )
                                _uiState.value = _uiState.value.copy(
                                    messages = _uiState.value.messages + remoteMsg,
                                )
                            }
                        }

                        _uiState.value = _uiState.value.copy(
                            running = true,
                            streaming = StreamingMessage(),
                            statusText = "开始处理…",
                            pendingApproval = null,
                        )
                    }

                    ServeEventKind.REASONING -> {
                        val s = _uiState.value.streaming ?: return@collect
                        // 观察态（desktop 正在使用，GC 只读）：渲染做 ~1s 时延，跟随 desktop 输出
                        if (session?.heldBy == HeldBy.OTHER) delay(1000)
                        _uiState.value = _uiState.value.copy(
                            streaming = s.copy(reasoning = s.reasoning + event.text),
                        )
                    }

                    ServeEventKind.TEXT -> {
                        val s = _uiState.value.streaming ?: return@collect
                        // 观察态（desktop 正在使用，GC 只读）：渲染做 ~1s 时延，跟随 desktop 输出
                        if (session?.heldBy == HeldBy.OTHER) delay(1000)
                        _uiState.value = _uiState.value.copy(
                            streaming = s.copy(text = s.text + event.text),
                        )
                    }

                    ServeEventKind.MESSAGE -> finalizeStreaming()

                    ServeEventKind.TOOL_DISPATCH -> {
                        val tool = event.tool ?: return@collect
                        val s = _uiState.value.streaming ?: return@collect
                        _uiState.value = _uiState.value.copy(
                            streaming = s.copy(
                                tools = s.tools + ChatTool(
                                    id = tool.id,
                                    name = tool.name,
                                    args = tool.args,
                                ),
                            ),
                            statusText = "运行 ${tool.name}…",
                        )
                    }

                    ServeEventKind.TOOL_RESULT -> {
                        val tool = event.tool ?: return@collect
                        val s = _uiState.value.streaming ?: return@collect
                        _uiState.value = _uiState.value.copy(
                            streaming = s.copy(
                                tools = s.tools.map {
                                    if (it.id == tool.id) {
                                        it.copy(
                                            output = tool.output,
                                            error = tool.err,
                                            durationMs = tool.durationMs,
                                            status = if (tool.err.isNotEmpty()) ToolCallStatus.DONE
                                            else ToolCallStatus.DONE,
                                        )
                                    } else it
                                },
                            ),
                        )
                    }

                    ServeEventKind.APPROVAL_REQUEST -> {
                        event.approval?.let { approval ->
                            _uiState.value = _uiState.value.copy(
                                pendingApproval = approval,
                                statusText = "等待审批：${approval.tool}",
                            )
                        }
                    }

                    ServeEventKind.NOTICE -> {
                        if (event.text.isNotEmpty()) {
                            val msg = RemoteMessage(
                                id = "notice-${event.text.hashCode()}",
                                role = Role.NOTICE,
                                content = event.text,
                            )
                            _uiState.value = _uiState.value.copy(
                                messages = _uiState.value.messages + msg,
                            )
                        }
                    }

                    ServeEventKind.TURN_DONE -> {
                        finalizeStreaming()
                        _uiState.value = _uiState.value.copy(
                            running = false,
                            statusText = if (event.err != null) "回合失败：${event.err}" else "完成",
                        )
                        // tl2351: 回合结束立即拉取增量消息（体感延迟优化）
                        viewModelScope.launch {
                            reloadAfterGap()
                        }
                    }

                    ServeEventKind.PHASE -> {
                        if (event.text.isNotEmpty()) {
                            _uiState.value = _uiState.value.copy(statusText = event.text)
                        }
                    }
                }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 事件流断开（网络/服务重启）：保持已渲染内容，指数退避后重连
                //（3s→6s→12s→24s→48s→60s 封顶；不可达时不再以固定 3s 节奏制造新建连接）
                reconnectAttempt++
                val wait = (3000L shl (reconnectAttempt - 1).coerceAtMost(5)).coerceAtMost(60_000L)
                _uiState.value = _uiState.value.copy(
                    statusText = "事件流断开，${wait / 1000}s 后重连（第 $reconnectAttempt 次）…",
                )
                delay(wait)
            }
            }
        }
    }

    /**
     * tl2222 代理模式：GET /tabs/events SSE 事件流（事件流携带文本增量——桌面转录 30s 周期落盘，
     * 正文轮询只作兜底）。线格式与 serve/tl2244 一致：首帧 `: connected`；事件帧 `data: <json>`；静默 15s `: ping`。
     * data 帧三类：tab_event（frame.tabId 路由到对应 tab）/ runtime_event（列表刷新信号）/ gap（消费过慢丢帧，必须重置）。
     */
    private fun observeProxyTabsEvents() {
        sseJob = viewModelScope.launch {
            var reconnectAttempt = 0
            while (true) {
                try {
                    sseClient.tabEvents(SseClient.tabsEventsUrl(profile)).collect { envelope ->
                        reconnectAttempt = 0
                        when (envelope.type) {
                            // tab_event：按 frame.tabId 分发到目标标签（只有目标事件能改本页状态）
                            com.grandcouncil.remote.api.dto.TabEventEnvelopeDto.TYPE_TAB_EVENT -> {
                                val frame = envelope.frame
                                if (frame != null && isCurrentTab(frame.tabId)) {
                                    // 目标标签的事件才清排队提示、改正文
                                    if (_uiState.value.queued) {
                                        _uiState.value = _uiState.value.copy(queued = false)
                                    }
                                    applyTabFrame(frame)
                                }
                                // 非本标签帧：静默忽略（B 的事件不得清掉 A 的排队提示，验收①）
                            }
                            // runtime_event：列表刷新信号交给现有列表数据源（tl2332），不改正文
                            com.grandcouncil.remote.api.dto.TabEventEnvelopeDto.TYPE_RUNTIME_EVENT -> {
                                // tab:meta / runtime-state:changed 等：仅刷新本 tab 元数据
                                loadTabEntryQuiet()
                            }
                            // gap：消费过慢丢帧，必须重新核对（tl2329 历史读取 + 标签状态）
                            com.grandcouncil.remote.api.dto.TabEventEnvelopeDto.TYPE_GAP -> {
                                reloadAfterGap()
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 事件流断开（网络/服务重启）：保持已渲染内容，指数退避后重连
                    reconnectAttempt++
                    val wait = (3000L shl (reconnectAttempt - 1).coerceAtMost(5)).coerceAtMost(60_000L)
                    _uiState.value = _uiState.value.copy(
                        statusText = "事件流断开，${wait / 1000}s 后重连（第 $reconnectAttempt 次）…",
                    )
                    delay(wait)
                    // tl2331 丢帧与重连后恢复：重连成功后用历史读取+标签状态重新核对
                    reloadAfterGap()
                }
            }
        }
    }

    /** tl2331：frame.tabId 是否本会话标签（连接/项目/会话匹配按 tl2330，避免同名标签误关联） */
    private fun isCurrentTab(tabId: String): Boolean {
        if (tabId.isBlank()) return false
        val tab = _uiState.value.tabEntry ?: return false
        return tab.tabId == tabId
    }

    /** tl2331：应用目标标签的 wire 帧（正文/排队提示/审批/停止状态） */
    private fun applyTabFrame(frame: com.grandcouncil.remote.api.dto.TabWireFrameDto) {
        when (frame.kind) {
            ServeEventKind.TURN_STARTED -> {
                // tl2354: 渲染用户消息（如果携带）
                frame.userMessage?.let { userMsg ->
                    // tl2355 契约：链A id 空（GC 主路径），用 (content, timestamp) 对齐；链B id 有，用 id 去重
                    val exists = if (userMsg.id.isNotEmpty()) {
                        // 链B：按 id 去重
                        _uiState.value.messages.any { it.id == userMsg.id }
                    } else {
                        // 链A：按 (content, timestamp) 对齐
                        _uiState.value.messages.any {
                            it.role == Role.USER && it.content == userMsg.content && it.timestamp == userMsg.timestamp
                        }
                    }
                    if (!exists) {
                        val remoteMsg = RemoteMessage(
                            id = userMsg.id,
                            role = Role.USER,
                            content = userMsg.content,
                            timestamp = userMsg.timestamp,
                        )
                        _uiState.value = _uiState.value.copy(
                            messages = _uiState.value.messages + remoteMsg,
                        )
                    }
                }

                _uiState.value = _uiState.value.copy(
                    running = true,
                    streaming = StreamingMessage(),
                    statusText = "开始处理…",
                    pendingApproval = null,
                    activityStatus = "streaming",
                )
            }
            ServeEventKind.REASONING -> {
                val s = _uiState.value.streaming ?: return
                _uiState.value = _uiState.value.copy(streaming = s.copy(reasoning = s.reasoning + frame.text))
            }
            ServeEventKind.TEXT -> {
                val s = _uiState.value.streaming ?: return
                _uiState.value = _uiState.value.copy(streaming = s.copy(text = s.text + frame.text))
            }
            ServeEventKind.MESSAGE -> finalizeStreaming()
            ServeEventKind.TOOL_DISPATCH -> {
                val tool = frame.tool ?: return
                val s = _uiState.value.streaming ?: return
                _uiState.value = _uiState.value.copy(
                    streaming = s.copy(tools = s.tools + ChatTool(id = tool.id, name = tool.name, args = tool.args)),
                    statusText = "运行 ${tool.name}…",
                )
            }
            ServeEventKind.TOOL_RESULT -> {
                val tool = frame.tool ?: return
                val s = _uiState.value.streaming ?: return
                _uiState.value = _uiState.value.copy(
                    streaming = s.copy(
                        tools = s.tools.map {
                            if (it.id == tool.id) it.copy(output = tool.output, error = tool.err, durationMs = tool.durationMs) else it
                        },
                    ),
                )
            }
            ServeEventKind.APPROVAL_REQUEST -> {
                frame.approval?.let { approval ->
                    _uiState.value = _uiState.value.copy(
                        pendingApproval = approval,
                        statusText = "等待审批：${approval.tool}",
                    )
                }
            }
            ServeEventKind.TURN_DONE -> {
                finalizeStreaming()
                _uiState.value = _uiState.value.copy(
                    running = false,
                    statusText = if (frame.err != null) "回合失败：${frame.err}" else "完成",
                    activityStatus = "",
                )
                // tl2351: 回合结束立即拉取增量消息（体感延迟优化）
                viewModelScope.launch {
                    reloadAfterGap()
                }
            }
            ServeEventKind.PHASE -> {
                if (frame.text.isNotEmpty()) {
                    _uiState.value = _uiState.value.copy(statusText = frame.text)
                }
            }
        }
    }

    /** tl2331：gap/重连后恢复——用 tl2329 历史读取 + 标签状态重新核对（复用已有重连策略，避免重复订阅/追加/无限刷新） */
    private suspend fun reloadAfterGap() {
        val gen = ++loadGeneration
        if (_uiState.value.desktopProxyMode) {
            loadProxyHistory(gen)
        } else {
            loadDirectHistory(gen)
        }
        loadTabEntryQuiet()
    }

    /** tl2331：静默刷新 tab 元数据（失败不影响正文，不刷错误） */
    private suspend fun loadTabEntryQuiet() {
        runCatching { loadTabEntry() }
    }

    /**
     * tl2222 代理模式：发送消息走 inbox 通道（POST /p/<id>/inbox/items）。
     * receipt 的 disposition 驱动状态条（「已排队，回合结束后发送」）。
     * 与直连模式 send() 不同：不需要 heldBy 所有权门（代理模式注入不转移所有权），
     * 草稿保持 GC 本地，乐观插入用户消息，失败移除并恢复输入框文本。
     */
    fun sendProxy(text: String): Boolean {
        val raw = text.trim()
        val st = _uiState.value
        // tl2333：前置检查——上传中禁止丢弃附件只发文字；空文本且无附件静默拦截
        when (val pre = proxySendPreflight(raw, st.attachmentUploading, st.attachmentRef)) {
            is SendPreflight.Allowed -> Unit
            is SendPreflight.Blocked -> {
                if (!pre.silent) {
                    _uiState.value = _uiState.value.copy(
                        actionNotice = pre.reason,
                        restoreInput = if (pre.keepInput) raw else null,
                    )
                }
                return false
            }
        }
        val s = session ?: return false
        val projectId = profile.projectId?.takeIf { it.isNotBlank() } ?: "global" // 取连接作用域的 projectId（path 提取会错拿 sessions）
        // tl2333：wire 输入（附件 @ref 前缀 + 文本）
        val wire = proxyWireInput(raw, st.attachmentRef)
        val userMsg = RemoteMessage(
            id = "user-${System.currentTimeMillis()}",
            role = Role.USER,
            content = wire,
            timestamp = System.currentTimeMillis(),
        )
        _uiState.value = _uiState.value.copy(
            messages = _uiState.value.messages + userMsg,
            error = null,
        )
        viewModelScope.launch {
            repository.injectInboxItem(profile, projectId, s.id, wire).fold(
                onSuccess = { receipt ->
                    // disposition 驱动状态条
                    val dispositionText = when (receipt.disposition) {
                        "immediate" -> "已发送，桌面正在处理…"
                        "followup" -> "已排队，回合结束后发送"
                        else -> "已提交"
                    }
                    _uiState.value = _uiState.value.copy(
                        streaming = _uiState.value.streaming ?: StreamingMessage(),
                        running = true,
                        inboxDisposition = receipt.disposition,
                        statusText = dispositionText,
                        attachmentRef = null, // tl2333：附件已随消息发出，清空
                    )
                    consumeDraft() // tl2330：发送成功消费草稿（正文+附件已发出）
                },
                onFailure = { e ->
                    // 失败移除乐观消息，恢复输入框文本
                    _uiState.value = _uiState.value.copy(
                        messages = _uiState.value.messages.filterNot { it.id == userMsg.id },
                        actionNotice = "发送失败：${e.message ?: "未知错误"}",
                        restoreInput = raw,
                        running = false,
                    )
                },
            )
        }
        return true
    }

    /**
     * tl2222 代理模式：取消当前回合（POST /tabs/<id>/cancel，等效桌面终止按钮）。
     * 连按 = 桌面终止按钮连按（L1 温和取消 → L2 强制宽限 15s 倒计时 → L3 强杀）；stopLevel 回显当前档位。
     */
    fun cancelProxy() {
        val tabId = _uiState.value.tabEntry?.tabId ?: return
        viewModelScope.launch {
            repository.cancelTab(profile, tabId).fold(
                onSuccess = { resp ->
                    _uiState.value = _uiState.value.copy(
                        statusText = "已请求停止（档位 ${resp.stopLevel}）",
                        activityStatus = "paused",
                    )
                },
                onFailure = { e ->
                    val msg = e.message ?: ""
                    val friendly = when {
                        msg.contains("404") -> "tab 已不存在，请刷新列表"
                        msg.contains("owner_elsewhere") -> "回合跑在另一进程，请在拥有它的进程里停止"
                        msg.contains("workspace_starting") -> "工作区正在启动，请稍后重试"
                        msg.contains("workspace_start_failed") -> "工作区启动失败，请查看桌面端错误信息"
                        else -> "停止没有成功，请重试"
                    }
                    _uiState.value = _uiState.value.copy(actionNotice = friendly)
                },
            )
        }
    }

    /**
     * tl2222 代理模式：遥控关 tab（POST /tabs/<id>/close）。
     * 桌面会拒非遥控开（remoteOpened=false）/运行中的 tab，错误码按契约表展示。
     */
    fun closeRemoteTab(onDone: (Boolean) -> Unit) {
        val tabId = _uiState.value.tabEntry?.tabId ?: return onDone(false)
        if (_uiState.value.remoteClosing) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(remoteClosing = true)
            repository.closeTab(profile, tabId).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(remoteClosing = false)
                    onDone(true)
                },
                onFailure = { e ->
                    val msg = e.message ?: ""
                    val friendly = when {
                        msg.contains("403") || msg.contains("not_remote_opened") -> "该 tab 不是遥控打开的，无法远程关闭"
                        msg.contains("409") || msg.contains("turn_running") -> "tab 有回合在跑，请先停止再关闭"
                        msg.contains("404") -> "tab 已不存在，请刷新列表"
                        else -> "关闭失败：$msg"
                    }
                    _uiState.value = _uiState.value.copy(remoteClosing = false, actionNotice = friendly)
                    onDone(false)
                },
            )
        }
    }

    /** 流式消息固化进列表 */
    private fun finalizeStreaming() {
        val s = _uiState.value.streaming ?: return
        if (s.isEmpty) return
        val msg = RemoteMessage(
            id = "assistant-${System.currentTimeMillis()}",
            role = Role.ASSISTANT,
            content = s.text,
            reasoning = s.reasoning.takeIf { it.isNotEmpty() },
            toolCalls = s.tools.map {
                ToolCall(
                    id = it.id,
                    name = it.name,
                    arguments = it.args,
                    status = it.status,
                )
            },
        )
        _uiState.value = _uiState.value.copy(
            messages = _uiState.value.messages + msg,
            streaming = null,
        )
    }

    fun clearRestoreInput() {
        _uiState.value = _uiState.value.copy(restoreInput = null)
    }

    /** GC-22：上传图片拿 @ref（base64 由 UI 层读流编码后传入）。
     *  上传中 attachmentUploading=true——send() 据此 fail-closed 禁发。 */
    fun attachImage(base64Data: String, mime: String) {
        if (_uiState.value.attachmentUploading) return
        _uiState.value = _uiState.value.copy(attachmentUploading = true, attachmentError = null)
        syncDraftAttachment()
        viewModelScope.launch {
            repository.uploadImage(profile, base64Data, mime).fold(
                onSuccess = { ref ->
                    _uiState.value = _uiState.value.copy(
                        attachmentUploading = false,
                        attachmentRef = ref,
                        statusText = "图片已就绪，随下条消息发送",
                    )
                    syncDraftAttachment() // tl2330：附件状态隔离存储
                },
                onFailure = { e ->
                    _uiState.value = _uiState.value.copy(
                        attachmentUploading = false,
                        attachmentError = "图片上传失败：${e.message ?: "网络错误"}",
                    )
                    syncDraftAttachment()
                },
            )
        }
    }

    /** UI 消费完附件提示后清空（避免重复弹） */
    fun clearAttachmentNotice() {
        if (_uiState.value.attachmentError != null) {
            _uiState.value = _uiState.value.copy(attachmentError = null)
        }
    }

    /**
     * 发送消息（T5 乐观插入：立即显示用户消息；失败移除并恢复输入框文本）。
     *
     * 返回 true = 已受理（请求已发出），调用方据此清空输入框；false = 被前置检查拦下，
     * 消息没发出去，输入框的内容应原样保留（见 [sendPreflight]）。原先 UI 层在调用本函数
     * 之前就无条件清空输入框，「附件上传中点发送」那一支的文字因此被静默丢弃。
     */
    fun send(text: String): Boolean {
        // tl2222 代理模式：走 inbox 通道（POST /p/<id>/inbox/items），不需要 heldBy 所有权门
        if (_uiState.value.desktopProxyMode) {
            return sendProxy(text)
        }
        val raw = text.trim()
        // 前置检查集中在 sendPreflight（纯函数，有验收矩阵测试）：
        // 空文本 → 静默拦截；未持有所有权 → 拦截并提示（零网络请求，任务 36：接管只走显式按钮）；
        // 附件上传中 → 拦截并提示稍候（GC-22 fail-closed）。
        // 「是否持有」用实时状态（heldLocally），不是进页面时的快照——刚在本页接管成功后要能立刻发。
        val heldNow = if (heldLocally()) HeldBy.ME else session?.heldBy
        when (val pre = sendPreflight(raw, heldNow, _uiState.value.attachmentUploading)) {
            is SendPreflight.Allowed -> Unit
            is SendPreflight.Blocked -> {
                if (!pre.silent) {
                    // 走可见的操作反馈通道，而不是 error——error 只在没有任何消息时才显示，
                    // 有历史的会话里写进去用户根本看不到。
                    _uiState.value = _uiState.value.copy(
                        actionNotice = pre.reason,
                        restoreInput = if (pre.keepInput) raw else null,
                    )
                }
                return false
            }
        }
        viewModelScope.launch {
            val st = _uiState.value
            // 任务 36 Phase 0：send() 不再隐式接管——接管只发生在显式按钮
            // 路径（takeover() / takeoverThenSend()），本函数直发，serve
            // 端的占用判定照常给出明确错误。
            // 联网注入：tl2375 移除联网开关（用户 20261219 判断实际不需要）——恒不注入
            // GC-22：有已物化附件时 input 头部嵌 @ref（serve @ref 解析+多模态管线）
            val withRef = st.attachmentRef?.let { "@$it $raw" } ?: raw
            val input = withRef
            // 思考档位：非 auto 时先发 /effort 斜杠命令（serve 端拦截，204 后无消息记录）
            val effort = st.effortLevel
            if (effort != "auto") {
                val code = repository.effortCommand(profile, effort)
                if (code != null && code >= 200 && code < 300) {
                    // 命令生效
                } else if (code != null) {
                    // 500：忙碌或模型不支持；标记不支持（文案含 not configurable）并提示
                    _uiState.value = _uiState.value.copy(
                        statusText = "思考档位切换失败（HTTP $code）：任务进行中或服务不支持",
                    )
                    if (code == 500 && repository.lastEffortError?.contains("not configurable") == true) {
                        _uiState.value = _uiState.value.copy(effortUnsupported = true)
                    }
                }
            }
            val userMsg = RemoteMessage(
                id = "user-${System.currentTimeMillis()}",
                role = Role.USER,
                content = withRef,
                timestamp = System.currentTimeMillis(),
            )
            _uiState.value = _uiState.value.copy(
                messages = _uiState.value.messages + userMsg,
                error = null,
            )
            // 发送结果 → 状态流转集中在 sendOutcome（纯函数，有测试钉住「失败必须进失败分支」）。
            // 原先是 runCatching { repository.submit(...) }.onSuccess{}.onFailure{}：submit 返回的是 Result，
            // 失败时「返回一个失败的 Result」而不抛异常，外层 runCatching 永远成功——服务端回 500/409
            // 也被当成发送成功，onFailure 里的失败处理全是死代码。
            // 20261127 实测：代理回 500，界面显示消息已发出并转圈「排队中」。
            val outcome = sendOutcome(
                result = repository.submit(profile, input),
                state = _uiState.value,
                optimisticMessageId = userMsg.id,
                rawInput = raw,
            )
            _uiState.value = outcome.state
            if (outcome.accepted) {
                consumeDraft() // tl2330：发送成功消费草稿（正文+附件已发出）
                // 排队提示（§1.3）：4s 内无任何 SSE 事件 → 显示「排队中（服务正忙）…」
                viewModelScope.launch {
                    kotlinx.coroutines.delay(4000)
                    if (_uiState.value.running && _uiState.value.streaming?.isEmpty == true &&
                        _uiState.value.statusText != "开始处理…"
                    ) {
                        _uiState.value = _uiState.value.copy(
                            statusText = "排队中（服务正忙）…",
                            queued = true,
                        )
                    }
                }
            }
        }
        return true
    }

    /** UI 消费完操作反馈后清空（避免重复显示） */
    fun clearActionNotice() {
        val cur = _uiState.value
        if (cur.actionNotice != null || cur.forceTakeoverOffered) {
            _uiState.value = cur.copy(actionNotice = null, forceTakeoverOffered = false)
        }
    }

    /**
     * tl2340：连接配置在配置页被改后即时生效——断开此前的会话连接，按新配置重连。
     *
     * 触发点：MainScreen 监听 ConnectionStore.profiles，发现当前会话持有的 profile 有
     * 生效性变更（[ConnectionProfile.isEffectivelyDifferentFrom]）时调用本方法。
     * 行为：置「配置已修改，正在重新连接…」状态条 → 取消在飞 SSE → 释放旧租约 →
     * 按新 profile 重建事件流并重载正文。不重建 ViewModel（保留消息列表，避免整页闪白）。
     */
    fun reconnectOnProfileChange(newProfile: ConnectionProfile) {
        if (!profile.isEffectivelyDifferentFrom(newProfile)) return
        _uiState.value = _uiState.value.copy(
            statusText = CONFIG_RECONNECTING_NOTICE,
            running = false,
        )
        viewModelScope.launch {
            // 断开此前的会话连接：取消 SSE 协程 + 释放旧配置下的租约（失败静默，serve 90s 过期兜底）
            sseJob?.cancel()
            runCatching { repository.releaseDeviceLease(profile, profile.projectId, session?.id) }
            // 重连：切换到新 profile 后重建 SSE + 重载正文（load 保留 acquiredHere 等页面内状态）
            profile = newProfile
            sseClient = SseClient.forProfile(newProfile)
            _uiState.value = _uiState.value.copy(desktopProxyMode = newProfile.desktopProxyMode)
            load()
            startEventStream(newProfile.desktopProxyMode)
        }
    }

    /** 联网开关切换（§2.2，DataStore 持久化跨会话保留） */
    fun setWebSearch(enabled: Boolean) {
        viewModelScope.launch { prefs.setWebSearch(enabled) }
        _uiState.value = _uiState.value.copy(webSearchEnabled = enabled)
    }

    /**
     * 右上角「新建对话」（对标 rikkahub New Message）：POST /new 创建空会话。
     * serve 忙碌时 500 → 提示 + 轮询 status 至空闲后自动重试（§1.3）。
     */
    fun newSession(onDone: () -> Unit) {
        // tl2373 扩：代理模式走 openTab（在当前会话所在项目新建桌面 tab），直连走 POST /new
        if (true /* tl2372: 恒代理 */) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(newSessionBusy = true, actionNotice = null)
                // 在当前会话的项目下新建（scope=project, projectId=当前会话 projectId）
                val projectId = profile.projectId?.takeIf { it.isNotBlank() } ?: "global"
                repository.openTab(
                    profile,
                    scope = if (projectId == "global") "global" else "project",
                    projectId = if (projectId == "global") null else projectId,
                    workspaceRoot = null, topicId = null, sessionPath = null,
                ).fold(
                    onSuccess = {
                        _uiState.value = _uiState.value.copy(newSessionBusy = false)
                        onDone()
                    },
                    onFailure = { e ->
                        // tl2373：失败用 actionNotice（可见反馈），statusText 可能被覆盖看不到
                        _uiState.value = _uiState.value.copy(
                            newSessionBusy = false,
                            actionNotice = "新建对话失败：${e.message ?: "未知错误"}",
                        )
                    },
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(newSessionBusy = true)
            val result = repository.newSession(profile)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(newSessionBusy = false)
                onDone()
                return@launch
            }
            // 失败：忙碌（500）→ 提示 + 轮询重试（最多 3 次，间隔 2s）
            _uiState.value = _uiState.value.copy(
                newSessionBusy = false,
                statusText = "当前服务正在处理其他任务，等待重试…",
            )
            repeat(3) {
                kotlinx.coroutines.delay(2000)
                val status = repository.getStatus(profile).getOrNull()
                if (status?.running == false) {
                    val retry = repository.newSession(profile)
                    if (retry.isSuccess) {
                        _uiState.value = _uiState.value.copy(statusText = "")
                        onDone()
                        return@launch
                    }
                }
            }
            _uiState.value = _uiState.value.copy(
                statusText = "新建会话失败：服务持续繁忙，请稍后再试",
            )
        }
    }

    /** 思考档位切换（§3.2，DataStore 持久化；发送时经 /effort 命令生效） */
    fun setEffort(level: String) {
        viewModelScope.launch { prefs.setEffortLevel(level) }
        _uiState.value = _uiState.value.copy(effortLevel = level, effortUnsupported = false)
    }

    /**
     * 「派生会话」（任务 540）：POST /spawn-child-session 从当前会话派生子会话。
     * 成功后重拉会话列表找到子会话并回调 onSpawned（导航切过去）；
     * 列表尚未刷新找不到时也回调 null 提示文案（会话保留在列表，可手动进入）。
     * 派生源是回合运行中时 serve 回 409，与 /new 的忙碌语义一致。
     */
    fun spawnChildSession(onSpawned: (RemoteSession?) -> Unit) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(spawnChildBusy = true)
            val result = repository.spawnChildSession(profile)
            _uiState.value = _uiState.value.copy(spawnChildBusy = false)
            result.fold(
                onSuccess = { child ->
                    // 重拉列表取子会话的标题/turns 等（serve 已落盘，列表立即可见）
                    val created = repository.listSessions(profile).getOrNull()
                        ?.firstOrNull { it.path == child.path }
                    if (created != null) {
                        onSpawned(created)
                    } else {
                        onSpawned(null)
                    }
                },
                onFailure = { e ->
                    val msg = e.message ?: "未知错误"
                    _uiState.value = _uiState.value.copy(
                        statusText = when {
                            msg.contains("409") || msg.contains("running") -> "当前回合运行中，结束后再派生"
                            else -> "派生失败：$msg"
                        },
                    )
                },
            )
        }
    }

    /**
     * 审批回复（allow/session/persist 语义对应 serve /approve）。
     *
     * tl2334：审批卡片保留到收到成功回执才移除——原先在发请求前就清 pendingApproval，
     * 失败后卡片消失、用户无法判断决定是否生效、也无法重试。现在：
     *  1. 请求发出后置 submitting 态（原卡保留、按钮禁用防重复点击）
     *  2. 成功 → 清卡（权威回执确认终结）
     *  3. 失败 → 恢复 pending 态 + retryable=true（原卡保留，允许重试）
     *  4. 迟到的旧回执不能清掉新卡：核对 approval.id 匹配才应用结果
     */
    fun approve(approval: ApprovalEventDto, allow: Boolean, sessionScope: Boolean = false, persist: Boolean = false) {
        viewModelScope.launch {
            // tl2334：置 submitting 态（原卡保留、按钮禁用）
            _uiState.value = _uiState.value.copy(approvalSubmitting = true, approvalRetryable = false)
            // 对 Result 直接做 fold（不要再用 runCatching 包一层——approve 返回的是 Result，失败不抛异常，
            // 包一层后失败会被吞掉：服务端没收到/拒绝时界面也当作已处理，审批卡片却已经消失了。
            // 用户点了「拒绝」却没拒成功，原先不会有任何提示。同机制的 submit() 见 sendOutcome。）
            repository.approve(
                profile,
                buildJsonObject {
                    put("id", JsonPrimitive(approval.id))
                    put("allow", JsonPrimitive(allow))
                    if (sessionScope) put("session", JsonPrimitive(true))
                    if (persist) put("persist", JsonPrimitive(true))
                },
            ).fold(
                onSuccess = {
                    // tl2334：成功回执确认终结 → 清卡（核对 id 匹配才清，防迟到旧回执清新卡）
                    if (_uiState.value.pendingApproval?.id == approval.id) {
                        _uiState.value = _uiState.value.copy(
                            pendingApproval = null,
                            approvalSubmitting = false,
                            approvalRetryable = false,
                        )
                    }
                },
                onFailure = {
                    // tl2334：失败保留原卡 + 允许重试（pending 态、retryable=true）
                    _uiState.value = _uiState.value.copy(
                        approvalSubmitting = false,
                        approvalRetryable = true,
                        actionNotice = if (allow) "允许没有提交成功，请重试" else "拒绝没有提交成功——这一步可能仍然在等待你的决定，请重试",
                    )
                },
            )
        }
    }

    /** 中止当前回合（POST /cancel；代理模式走 POST /tabs/<id>/cancel） */
    fun cancel() {
        if (_uiState.value.desktopProxyMode) {
            cancelProxy()
            return
        }
        viewModelScope.launch {
            // 原先 runCatching { repository.cancel(profile) } 的结果没被使用：停止失败时没有任何反馈。
            repository.cancel(profile).fold(
                onSuccess = { },
                onFailure = {
                    _uiState.value = _uiState.value.copy(actionNotice = "停止没有成功，请重试")
                },
            )
        }
    }
}
