package com.grandcouncil.remote.repository

import com.grandcouncil.remote.DeviceIdentity
import com.grandcouncil.remote.agent.AgentAdapterFactory
import com.grandcouncil.remote.agent.HistoryCursorStore
import com.grandcouncil.remote.agent.parseCursor
import com.grandcouncil.remote.api.HttpClientFactory
import com.grandcouncil.remote.api.ReasonixApi
import com.grandcouncil.remote.api.dto.ChildSessionDto
import com.grandcouncil.remote.api.dto.CapabilitiesDto
import com.grandcouncil.remote.api.dto.ModelEntryDto
import com.grandcouncil.remote.api.dto.ProjectEntryDto
import com.grandcouncil.remote.api.dto.StatusDto
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.RemoteSession
import com.grandcouncil.remote.model.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException

/**
 * 会话仓库：会话列表/只读历史/服务器状态，经 AgentAdapter——
 * 仓库与 UI 不感知具体 agent 协议，协议差异在 adapter 内隔离。
 */
class SessionRepository {

    /** 列出指定远端连接的会话（M1 核心链路；过滤 -recovery- 恢复副本，serve 端未过滤的兜底） */
    suspend fun listSessions(profile: ConnectionProfile): Result<List<RemoteSession>> =
        runCatching {
            AgentAdapterFactory.create(profile).listSessions()
                .filter { s -> !s.path.contains("-recovery-") }
        }

    /** 列出 serve pool 网关的项目列表（GET /manifest），供设备→项目分层展示 */
    // /manifest 通常很小（项目名/颜色），但节点小宝 2Mbps 下也需容忍；用专属 45s
    suspend fun listProjects(profile: ConnectionProfile): Result<List<ProjectEntryDto>> =
        runCatching {
            HttpClientFactory.createApi(profile.copy(timeoutMs = 45_000L)).manifest()
        }

    /** 懒加载某项目的会话列表（经 /p/<projectId>/sessions，只读取不复用/不接管） */
    // 项目会话列表承载会话标题/时间/状态，慢速链路（节点小宝 2Mbps）下数据量最大，最容易超时。
    // 用专属 45s，且不依赖用户保存的 timeoutMs（旧连接可能是 10s/20s）。
    // 20261214 件B：stopped 项目首次展开要冷启动 serve（实测 ~28s 才回 200），spawn 期间
    // 网关对并发请求秒回 503 "project serve not ready"（gateway.go Port==0 竞态）——
    // 503 自动等 3s 重试一次覆盖竞态窗口（重试时 serve 多半已 ready）。
    suspend fun listSessionsForProject(profile: ConnectionProfile, projectId: String): Result<List<RemoteSession>> {
        val attempt = runCatching {
            AgentAdapterFactory.create(profile.copy(projectId = projectId, timeoutMs = 45_000L)).listSessions()
        }
        val sessions = attempt.getOrNull()
        if (sessions != null) {
            return Result.success(sessions.filter { s -> !s.path.contains("-recovery-") })
        }
        val is503 = attempt.exceptionOrNull() is retrofit2.HttpException &&
            (attempt.exceptionOrNull() as retrofit2.HttpException).code() == 503
        if (!is503) return attempt
        delay(3_000L)
        return runCatching {
            AgentAdapterFactory.create(profile.copy(projectId = projectId, timeoutMs = 45_000L)).listSessions()
                .filter { s -> !s.path.contains("-recovery-") }
        }
    }

    /** 显式接管会话（用户点「接管」按钮才触发；POST /p/<projectId>/takeover-session，body {"name","from"}） */
    /** POST /heartbeat — 设备租约心跳（任务 36 Phase 2：按 deviceID 分组，serve 端 90s 无心跳自动释放整个设备租约） */
    suspend fun heartbeat(profile: ConnectionProfile, projectId: String?, sessionName: String): Result<Unit> =
        runCatching {
            HttpClientFactory.createApi(profile.copy(projectId = projectId)).heartbeat(
                buildJsonObject {
                    put("name", JsonPrimitive(sessionName))
                    put("device_id", JsonPrimitive(DeviceIdentity.id()))
                },
            )
        }

    /** POST /heartbeat release — 离开会话页/交还给电脑时立即释放租约（不等 90s 过期）。
     *  G2（tl1854 R5/S2 客户端配套，20261212）：[sessionName] 非空时只释放该会话（serve 端
     *  releaseDeviceSession：多会话并持时不连坐其他会话）；null/空 = 整设备释放（legacy 行为）。
     *  serve 端按 body 有无 name 分流，老 serve 忽略 name 字段走设备级——GC 不需要探测版本，
     *  新旧服务端都安全。 */
    suspend fun releaseDeviceLease(
        profile: ConnectionProfile,
        projectId: String?,
        sessionName: String? = null,
    ): Result<Unit> =
        runCatching {
            HttpClientFactory.createApi(profile.copy(projectId = projectId)).heartbeat(
                buildJsonObject {
                    put("device_id", JsonPrimitive(DeviceIdentity.id()))
                    put("release", JsonPrimitive(true))
                    if (!sessionName.isNullOrBlank()) {
                        put("name", JsonPrimitive(sessionName))
                    }
                },
            )
        }

    /** 显式获取所有权（任务 538：唯一的 acquire 入口，设备级语义——桌面弹窗确认后
     *  serve 代持锁，from=device_id 驱动桌面端只读切换；保留 /takeover-session 端点）
     *
     *  用专属超时（[LeasePolicy.takeoverTimeoutMs]）：这个请求要等电脑前的用户在弹窗里确认，
     *  桌面端最多等 30 秒；沿用连接配置的 10~20 秒会比它先放弃，见 LeasePolicy 的说明。
     *
     *  [force]：走协议里的强制通道（请求体带 force）。桌面端闸门对它不弹确认框、直接接管并显示一条通知，
     *  电脑端正在跑的回合会被中断。只在「电脑端没人确认」之后由用户明确点击才用（见 shouldOfferForceTakeover）；
     *  服务端注释写明这层确认放在 GC 侧。
     *
     *  应答有两种成功形态（见 [TakeoverPoll]）：204 = 已接管；202 = 电脑端已同意、正在等它把手上的回合让出，
     *  这时调一次 [onPending]（界面据此换提示语），然后轮询到终态。
     *  非 2xx 包成 [HttpException] 抛出，保住状态码和响应体——失败文案靠响应体区分「被拒绝」和「没人确认」。 */
    suspend fun takeoverSession(
        profile: ConnectionProfile,
        projectId: String?,
        session: RemoteSession,
        force: Boolean = false,
        onPending: () -> Unit = {},
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val api = HttpClientFactory.createApi(
                    profile.copy(
                        projectId = projectId,
                        timeoutMs = LeasePolicy.takeoverTimeoutMs(profile.timeoutMs),
                    ),
                )
                val resp = api.takeoverSessionRaw(
                    buildJsonObject {
                        put("name", JsonPrimitive(session.id))
                        // 任务 36：from = 本设备 id —— serve 接管成功后据此
                        // 通知桌面端切换运行时只读（设备维度）。
                        put("from", JsonPrimitive(DeviceIdentity.id()))
                        if (force) put("force", JsonPrimitive(true))
                    },
                )
                if (!resp.isSuccessful) throw HttpException(resp)
                if (resp.code() == 202) {
                    onPending()
                    val windowSeconds = runCatching {
                        Json.parseToJsonElement(resp.body()?.string().orEmpty())
                            .jsonObject["pollWindowSeconds"]?.jsonPrimitive?.intOrNull
                    }.getOrNull() ?: DEFAULT_TAKEOVER_POLL_WINDOW_SECONDS
                    awaitTakeover(api, session.id, windowSeconds)
                }
            }
        }

    /** 202 响应体里没给 pollWindowSeconds 时的等待窗口（服务端默认值是 agent.SessionTakeoverYieldWindow = 30 秒） */
    private val DEFAULT_TAKEOVER_POLL_WINDOW_SECONDS = 30

    /**
     * 接管 202 之后轮询 GET /status?session=<名字>，直到服务端完成接管（每次怎么判见 [takeoverPollDecision]）。
     * 单次轮询读不到有效 JSON 时按「还在等」处理，超过窗口再按失败——不把读不全的响应当成完成，
     * 也不因为一次网络抖动就放弃（抖动持续到超过窗口，最终按失败报告）。
     *
     * reasonix 当前构建在多数情况下不在 /status 里带轮询字段（见 [statusHasTakeoverFields] 的说明），
     * 这时改看会话列表里这个会话的持有状态（[takeoverCompletionFromHeldBy]）：「本服务持有」就是已经接管完成。
     * 20261127 真实流程实测：桌面端释放之后，会话列表里该会话变为 me，而 /status 里始终没有任何接管字段。
     */
    private suspend fun awaitTakeover(api: ReasonixApi, sessionName: String, windowSeconds: Int) {
        val started = System.currentTimeMillis()
        val windowMs = windowSeconds * 1000L + LeasePolicy.takeoverPollGraceMsForTest
        while (true) {
            delay(LeasePolicy.takeoverPollIntervalMsForTest)
            val elapsed = System.currentTimeMillis() - started
            val view = runCatching {
                Json.parseToJsonElement(api.takeoverStatus(sessionName).string()).jsonObject
            }.getOrNull()
            val decision = if (statusHasTakeoverFields(view)) {
                takeoverPollDecision(
                    takeoverPending = view?.get("takeoverPending")?.jsonPrimitive?.booleanOrNull,
                    failed = view?.get("takeoverStatus")?.jsonPrimitive?.contentOrNull == "failed",
                    elapsedMs = elapsed,
                    windowMs = windowMs,
                )
            } else {
                val heldBy = runCatching { api.listSessions().firstOrNull { it.name == sessionName }?.heldBy }.getOrNull()
                // 只有「本服务持有」才算完成；「电脑端持有」是还在等，「判断不了」（空闲、字段缺失）不能当成完成。
                // 两种情况都受等待上限约束——漏掉上限的话，电脑端一直不释放就会永远等下去
                val byHeldBy = takeoverCompletionFromHeldBy(heldBy)
                if (byHeldBy == TakeoverPoll.Done) {
                    TakeoverPoll.Done
                } else {
                    takeoverPollDecision(
                        takeoverPending = if (byHeldBy == null) null else true,
                        failed = false,
                        elapsedMs = elapsed,
                        windowMs = windowMs,
                    )
                }
            }
            when (decision) {
                TakeoverPoll.Done -> return
                TakeoverPoll.KeepWaiting -> Unit
                is TakeoverPoll.Failed -> throw TakeoverPendingException(decision.reason)
            }
        }
    }

    /** 只读加载会话历史（内部切换 serve 当前会话）——旧接口（完整列表），保留兼容 */
    suspend fun loadHistory(
        profile: ConnectionProfile,
        session: RemoteSession,
    ): Result<List<RemoteMessage>> = withContext(Dispatchers.IO) {
        runCatching {
            // 会话历史承载完整消息正文，慢速链路（节点小宝 2Mbps）下数据量最大，
            // 用专属 45s 覆盖首拉，避免 loading 卡住或误报超时。
            AgentAdapterFactory.create(profile.copy(timeoutMs = 45_000L)).loadSessionHistory(session)
        }
    }

    /**
     * tl2329：直连模式增量历史读取（合并语义，不覆盖旧消息）。
     * 与 [loadProjectHistoryMerged] 同一套合并逻辑（任务书要求「复用同一套解析与合并逻辑」）。
     * [existing]/[existingCursor] 为已展示前缀与游标（调用方传入）。
     */
    suspend fun loadHistoryMerged(
        profile: ConnectionProfile,
        session: RemoteSession,
        existing: List<com.grandcouncil.remote.api.dto.HistoryMessageDto>,
        existingCursor: com.grandcouncil.remote.agent.HistoryCursor?,
    ): HistoryLoadOutcome = withContext(Dispatchers.IO) {
        val adapter = AgentAdapterFactory.create(profile.copy(timeoutMs = 45_000L))
        if (adapter is com.grandcouncil.remote.agent.ReasonixAdapter) {
            adapter.loadSessionHistoryMerged(session, existing, existingCursor)
        } else {
            HistoryLoadOutcome.Failure(IllegalStateException("该 agent 不支持增量历史"))
        }
    }

    /** serve 状态（会话页服务器信息行） */
    suspend fun getStatus(profile: ConnectionProfile): Result<StatusDto> =
        runCatching {            HttpClientFactory.createApi(profile).getStatus()
        }

    /** T7 上下文用量：GET /context → (used, window) token 数 */
    suspend fun getContext(profile: ConnectionProfile): Result<Pair<Int, Int>> =
        runCatching {
            val json = HttpClientFactory.createApi(profile).context(null)
            val used = (json["used"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
            val window = (json["window"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
            used to window
        }

    /** 发送消息（state-changing，JSON Content-Type）。
     *  serve 成功时只回 202、不带响应体——接口层声明成 Response<Unit> 就是为了这个（见 ReasonixApi.submit）。
     *  tl538a：非 2xx 显式转 failure（原形态 409 静默当成功→排队中假象）——
     *  VM onFailure 链路（移除乐观消息+restoreInput+error banner）随之接通。 */
    suspend fun submit(profile: ConnectionProfile, input: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = HttpClientFactory.createApi(profile).submit(
                    buildJsonObject { put("input", JsonPrimitive(input)) },
                )
                if (!resp.isSuccessful) {
                    val body = runCatching { resp.errorBody()?.string() }.getOrNull()
                    error("HTTP ${resp.code()}${body?.take(160)?.let { ": $it" } ?: ""}")
                }
            }.map { }
        }

    /** GC-22：上传图片拿 @ref（POST /attachments，base64→ref，64MiB 上限）。
     *  内容物化在 PC 端（serve 存 workspace/.reasonix/attachments/），
     *  天然无手机本机路径外泄；失败返回错误供 UI 提示（fail-closed 前置）。 */
    suspend fun uploadImage(profile: ConnectionProfile, base64Data: String, mime: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = buildJsonObject {
                    put("data", JsonPrimitive(base64Data))
                    put("mime", JsonPrimitive(mime))
                }
                HttpClientFactory.createApi(profile).uploadAttachment(body).ref
            }
        }

    /** 思考档位命令：POST /submit {"input": "/effort <level>"}，返回 HTTP 状态码（null=网络异常） */
    @Volatile
    var lastEffortError: String? = null

    suspend fun effortCommand(profile: ConnectionProfile, level: String): Int? =
        withContext(Dispatchers.IO) {
            val resp = runCatching {
                HttpClientFactory.createApi(profile).submit(
                    buildJsonObject { put("input", JsonPrimitive("/effort $level")) },
                )
            }
            resp.fold(
                onSuccess = { r ->
                    lastEffortError = if (r.code() >= 400) {
                        runCatching { r.errorBody()?.string() }.getOrNull()
                    } else {
                        null
                    }
                    r.code()
                },
                onFailure = { null },
            )
        }

    /** 审批回复 */
    suspend fun approve(profile: ConnectionProfile, body: JsonObject): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching { HttpClientFactory.createApi(profile).approve(body) }.map { }
        }

    /** 取消当前回合 */
    suspend fun cancel(profile: ConnectionProfile): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching { HttpClientFactory.createApi(profile).cancel() }.map { }
        }

    /** 切换工具审批模式（ask/auto/yolo，对应 PC 端三档） */
    suspend fun setApprovalMode(profile: ConnectionProfile, mode: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile).toolApprovalMode(
                    buildJsonObject { put("mode", JsonPrimitive(mode)) },
                )
            }.map { }
        }

    /** tl2380：协作模式三轴合一（POST /composer-profile，rx composer_profile.go 契约）。
     *  body {collaborationMode(normal/plan/goal), toolApprovalMode, goal}；响应 {drainedApprovalIDs} */
    suspend fun setComposerProfile(
        profile: ConnectionProfile,
        collaborationMode: String,
        toolApprovalMode: String,
        goal: String = "",
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile).composerProfile(
                    buildJsonObject {
                        put("collaborationMode", JsonPrimitive(collaborationMode))
                        put("toolApprovalMode", JsonPrimitive(toolApprovalMode))
                        put("goal", JsonPrimitive(goal))
                    },
                )
            }.map { }
        }

    /** tl2353: 保存模型选择（持久化到本地） */
    suspend fun saveModelSelection(profile: ConnectionProfile, modelId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                // TODO: 持久化到 DataStore 或 SharedPreferences
                // 暂时只记录日志，实际持久化逻辑需要根据项目架构实现
                println("Model selection saved: $modelId for profile: ${profile.id}")
            }
        }

    /**
     * 新建会话（POST /new，204）。任务 540 路线 B：返回 Result<String?>，
     * 成功值为响应头 X-Reasonix-Session-Path（新会话文件绝对路径，serve 各旋转路径
     * 均回填；缺失时为 null，调用方按「已建但未定位」降级）。workspace 归属由
     * profile.projectId 路由决定——网关场景传 profile.copy(projectId = 选中项目)
     * 即在目标项目建会话（/p/<id>/ 全方法透传，无需 serve 新端点）。
     */
    suspend fun newSession(profile: ConnectionProfile): Result<String?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val response = HttpClientFactory.createApi(profile).newSession()
                response.headers()["X-Reasonix-Session-Path"]
            }
        }

    /** GET /capabilities — 能力宣告清单（任务 540：失败按空能力处理，入口静默隐藏） */
    suspend fun capabilities(profile: ConnectionProfile): Result<List<String>> =
        capabilitiesDetail(profile).map { it.capabilities }

    /**
     * GET /capabilities — 完整响应（任务 7 连接前探测：含 protocol/minProtocol，
     * 供连接测试层做协议兼容判定；能力清单语义同上）。
     * 失败原样上抛（404=旧 serve 无此路由），由调用方决定降级方式。
     */
    suspend fun capabilitiesDetail(profile: ConnectionProfile): Result<CapabilitiesDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile).capabilities()
            }
        }

    /**
     * POST /spawn-child-session — 从当前会话派生子会话（任务 540）。
     * serve 端实验开关关闭时路由不存在（404/405），Result 失败即入口不可用。
     */
    suspend fun spawnChildSession(profile: ConnectionProfile): Result<ChildSessionDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile).spawnChildSession()
            }
        }

    /** 删除会话（body: {"name": "<会话名不带 .jsonl>"}，源码确认） */
    suspend fun deleteSession(profile: ConnectionProfile, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile).deleteSession(
                    buildJsonObject { put("name", JsonPrimitive(name)) },
                )
            }.map { }
        }

    /** plan 模式开关（执行-规划双模型） */
    suspend fun setPlanMode(profile: ConnectionProfile, on: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile).plan(
                    buildJsonObject { put("on", JsonPrimitive(on)) },
                )
            }.map { }
        }

    /** 模型列表（GET /p/<projectId>/models，serve 项目级端点；网关代理透传）。
     *  tl2374：代理模式 baseUrl 是根（normalizedRootBaseUrl），需带 projectId 拼 /p/<id>/ 前缀；
     *  直连模式 baseUrl 已带前缀，copy(projectId) 不重复拼。 */
    suspend fun models(profile: ConnectionProfile, projectId: String? = null): Result<List<ModelEntryDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val p = if (projectId.isNullOrBlank()) profile else profile.copy(projectId = projectId)
                HttpClientFactory.createApi(p).models()
            }
        }

    /** 切换模型（serve 拦截 submit 的 /model <ref> 斜杠命令）。
     *  tl538a 同族：非 2xx 同样转 failure（原形态失败被吞）。 */
    suspend fun switchModel(profile: ConnectionProfile, ref: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = HttpClientFactory.createApi(profile).submit(
                    buildJsonObject { put("input", JsonPrimitive("/model $ref")) },
                )
                if (!resp.isSuccessful) error("HTTP ${resp.code()}")
            }.map { }
        }

    // ---- 桌面代理模式（tl2222：/tabs 系列）----

    /** GET /tabs — 列出桌面已开标签页（代理模式数据源）。
     *  tl2327：/tabs 是网关**根**级端点，必须用根 base——带 /p/<projectId>/ 前缀会 501。 */
    suspend fun listTabs(profile: ConnectionProfile): Result<List<com.grandcouncil.remote.api.dto.TabListEntryDto>> =
        withContext(Dispatchers.IO) {
            runCatching { HttpClientFactory.createApi(profile.copy(projectId = null)).listTabs() }
        }

    /**
     * POST /tabs/open — 遥控开新 tab（不抢焦点）。
     * 首读可能触发项目 serve 冷启动（~9-28s），调用方需给等待态（转圈+「桌面正在打开会话…」）。
     * [scope]："project"|"global"；[projectId] 非空时传给网关路由。
     * [sessionPath] 空=跟随最新或新建；非空=精确打开该会话。
     */
    suspend fun openTab(
        profile: ConnectionProfile,
        scope: String? = null,
        projectId: String? = null,
        workspaceRoot: String? = null,
        topicId: String? = null,
        sessionPath: String? = null,
    ): Result<com.grandcouncil.remote.api.dto.TabListEntryDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = buildJsonObject {
                    scope?.let { put("scope", JsonPrimitive(it)) }
                    projectId?.let { put("projectId", JsonPrimitive(it)) }
                    workspaceRoot?.let { put("workspaceRoot", JsonPrimitive(it)) }
                    topicId?.let { put("topicId", JsonPrimitive(it)) }
                    sessionPath?.let { put("sessionPath", JsonPrimitive(it)) }
                }
                // tl2327：/tabs/open 是网关**根**级端点，用根 base；projectId 走 body 路由，不进 URL 前缀
                HttpClientFactory.createApi(profile.copy(projectId = null)).openTab(body)
            }
        }

    /** POST /tabs/{id}/close — 遥控关 tab（仅 remoteOpened=true 的行可关）。
     *  tl2327：/tabs/<id>/close 是网关**根**级端点，用根 base。 */
    suspend fun closeTab(profile: ConnectionProfile, tabId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(profile.copy(projectId = null)).closeTab(tabId)
            }.map { }
        }

    /** POST /tabs/{id}/cancel — 取消当前回合（等效桌面终止按钮；stopLevel 1/2/3 三级升级）。
     *  tl2327：/tabs/<id>/cancel 是网关**根**级端点，用根 base。 */
    suspend fun cancelTab(profile: ConnectionProfile, tabId: String): Result<com.grandcouncil.remote.api.dto.TabCancelResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = HttpClientFactory.createApi(profile.copy(projectId = null)).cancelTab(tabId)
                com.grandcouncil.remote.api.dto.TabCancelResponseDto(
                    status = json["status"]?.jsonPrimitive?.contentOrNull ?: "",
                    stopLevel = json["stopLevel"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            }
        }

    /**
     * POST /p/{projectId}/inbox/items — 注入输入到 tab（代理模式发送通道）。
     * 2xx=排队了（disposition 区分 immediate/followup），4xx+code=被拒了。
     */
    suspend fun injectInboxItem(
        profile: ConnectionProfile,
        projectId: String,
        sessionName: String?,
        input: String,
    ): Result<com.grandcouncil.remote.api.dto.InboxReceiptDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = buildJsonObject {
                    sessionName?.let { put("session", JsonPrimitive(it)) }
                    put("input", JsonPrimitive(input))
                    put("source", JsonPrimitive("gateway-inbox:${com.grandcouncil.remote.DeviceIdentity.id()}"))
                }
                HttpClientFactory.createApi(profile.copy(projectId = projectId)).injectInboxItem(body)
            }
        }

    /**
     * POST /resume — 绑定指定会话（tl2222 代理模式读取前的必要前置）。
     *
     * 虚拟项目（global）的 GET /p/<id>/history 只返回「当前绑定会话」的历史，必须先用 /resume
     * 把目标会话绑上才能读到内容（否则对话一直加载不出来）。真实项目同样先绑定再读，行为一致。
     * body 形态与直连模式 ReasonixAdapter.loadSessionHistory 一致：{"path": "<会话文件绝对路径>"}。
     */
    suspend fun resumeSession(
        profile: ConnectionProfile,
        projectId: String,
        sessionPath: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val api = HttpClientFactory.createApi(profile.copy(projectId = projectId, timeoutMs = 45_000L))
            api.resume(JsonObject(mapOf("path" to JsonPrimitive(sessionPath))))
        }.map { }
    }

    /**
     * GET /p/{projectId}/history — 读取指定项目的会话历史（代理模式正文源，tl2163 增量 cursor）。
     * 返回 List<RemoteMessage>（与直连模式 loadHistory 同形态，UI 层无感知）。
     * [sessionName] 非空时读取指定会话；null 时读当前绑定会话。
     */
    suspend fun loadProjectHistory(
        profile: ConnectionProfile,
        projectId: String,
        sessionName: String?,
    ): Result<List<RemoteMessage>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = HttpClientFactory.createApi(profile.copy(projectId = projectId, timeoutMs = 45_000L))
            val cached = sessionName?.let { HistoryCursorStore.load(it) }
            val resp = if (cached != null && sessionName != null) {
                api.projectHistory(sessionName, since = cached.count, prefix = cached.digest)
            } else {
                api.projectHistory(sessionName)
            }
            val raw = resp.body()?.string().orEmpty()
            val cursorHeader = resp.headers()["X-History-Cursor"]
            val messages = parseHistoryResponseBody(raw)
            val list = messages
                .filter { it.role != "system" }
                .map { it.toRemoteMessage() }
            if (cursorHeader != null && sessionName != null) {
                HistoryCursorStore.save(sessionName, parseCursor(cursorHeader))
            }
            list
        }
    }

    /**
     * tl2329：代理模式增量历史读取（合并语义，不覆盖旧消息）。
     * 与 [loadHistoryMerged] 同一套合并逻辑（任务书要求「复用同一套解析与合并逻辑」）。
     * [existing]/[existingCursor] 为已展示前缀与游标（调用方传入）。
     */
    suspend fun loadProjectHistoryMerged(
        profile: ConnectionProfile,
        projectId: String,
        sessionName: String?,
        existing: List<com.grandcouncil.remote.api.dto.HistoryMessageDto>,
        existingCursor: com.grandcouncil.remote.agent.HistoryCursor?,
    ): HistoryLoadOutcome = withContext(Dispatchers.IO) {
        val api = HttpClientFactory.createApi(profile.copy(projectId = projectId, timeoutMs = 45_000L))
        val cached = existingCursor ?: sessionName?.let { HistoryCursorStore.load(it) }
        val resp = if (cached != null && sessionName != null) {
            api.projectHistory(sessionName, since = cached.count, prefix = cached.digest)
        } else {
            api.projectHistory(sessionName)
        }
        if (!resp.isSuccessful) {
            return@withContext HistoryLoadOutcome.Failure(IllegalStateException("HTTP ${resp.code()}"))
        }
        val raw = resp.body()?.string().orEmpty()
        val cursorHeader = resp.headers()["X-History-Cursor"]
        val outcome = HistoryLoader.apply(
            raw = raw,
            existingFull = existing,
            cursor = cached,
            responseCursorHeader = cursorHeader,
        )
        if (outcome is HistoryLoadOutcome.Success && outcome.newCursor != null && sessionName != null) {
            HistoryCursorStore.save(sessionName, outcome.newCursor)
        }
        outcome
    }

    /** 解析 /history 响应体：顶层数组（全量）或 envelope 对象（增量）。与 ReasonixAdapter 同款。 */
    private fun parseHistoryResponseBody(raw: String): List<com.grandcouncil.remote.api.dto.HistoryMessageDto> {
        if (raw.isBlank()) return emptyList()
        return try {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val element = json.parseToJsonElement(raw)
            when (element) {
                is kotlinx.serialization.json.JsonArray ->
                    json.decodeFromJsonElement(
                        kotlinx.serialization.builtins.ListSerializer(
                            com.grandcouncil.remote.api.dto.HistoryMessageDto.serializer(),
                        ),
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

// tl2329：HistoryMessageDto.toRemoteMessage 已统一到 HistoryLoader.kt（直连/代理共用），此处不再重复定义。
