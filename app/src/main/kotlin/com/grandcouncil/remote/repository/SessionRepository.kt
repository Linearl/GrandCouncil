package com.grandcouncil.remote.repository

import com.grandcouncil.remote.agent.AgentAdapterFactory
import com.grandcouncil.remote.api.HttpClientFactory
import com.grandcouncil.remote.api.dto.ChildSessionDto
import com.grandcouncil.remote.api.dto.CapabilitiesDto
import com.grandcouncil.remote.api.dto.ModelEntryDto
import com.grandcouncil.remote.api.dto.ProjectEntryDto
import com.grandcouncil.remote.api.dto.StatusDto
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.RemoteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.grandcouncil.remote.DeviceIdentity
import kotlinx.serialization.json.buildJsonObject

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
    suspend fun listSessionsForProject(profile: ConnectionProfile, projectId: String): Result<List<RemoteSession>> =
        runCatching {
            AgentAdapterFactory.create(profile.copy(projectId = projectId, timeoutMs = 45_000L)).listSessions()
                .filter { s -> !s.path.contains("-recovery-") }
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

    /** POST /heartbeat release — onStop 立即释放整个设备租约（不等 90s 过期；任务 36 Phase 2）。
     *  任务 538：这是唯一的释放路径（设备级）——会话级 /release-session 已删除，
     *  serve 端 freeLeaseIfDeviceHeld 会据此释放锁并通知桌面端恢复可写。 */
    suspend fun releaseDeviceLease(profile: ConnectionProfile, projectId: String?): Result<Unit> =
        runCatching {
            HttpClientFactory.createApi(profile.copy(projectId = projectId)).heartbeat(
                buildJsonObject {
                    put("device_id", JsonPrimitive(DeviceIdentity.id()))
                    put("release", JsonPrimitive(true))
                },
            )
        }

    /** 显式获取所有权（任务 538：唯一的 acquire 入口，设备级语义——桌面弹窗确认后
     *  serve 代持锁，from=device_id 驱动桌面端只读切换；保留 /takeover-session 端点）
     *
     *  用专属超时（[LeasePolicy.takeoverTimeoutMs]）：这个请求要等电脑前的用户在弹窗里确认，
     *  桌面端最多等 30 秒；沿用连接配置的 10~20 秒会比它先放弃，见 LeasePolicy 的说明。 */
    suspend fun takeoverSession(profile: ConnectionProfile, projectId: String?, session: RemoteSession): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                HttpClientFactory.createApi(
                    profile.copy(
                        projectId = projectId,
                        timeoutMs = LeasePolicy.takeoverTimeoutMs(profile.timeoutMs),
                    ),
                ).takeoverSession(
                    buildJsonObject {
                        put("name", JsonPrimitive(session.id))
                        // 任务 36：from = 本设备 id —— serve 接管成功后据此
                        // 通知桌面端切换运行时只读（设备维度）。
                        put("from", JsonPrimitive(DeviceIdentity.id()))
                    },
                )
            }.map { }
        }

    /** 只读加载会话历史（内部切换 serve 当前会话） */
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

    /** 模型列表（GET /models） */
    suspend fun models(profile: ConnectionProfile): Result<List<ModelEntryDto>> =
        withContext(Dispatchers.IO) {
            runCatching { HttpClientFactory.createApi(profile).models() }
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
}
