package com.grandcouncil.remote.api

import com.grandcouncil.remote.api.dto.CapabilitiesDto
import com.grandcouncil.remote.api.dto.ChildSessionDto
import com.grandcouncil.remote.api.dto.HistoryMessageDto
import com.grandcouncil.remote.api.dto.AttachmentRefDto
import com.grandcouncil.remote.api.dto.ProjectEntryDto
import com.grandcouncil.remote.api.dto.ProjectSessionsDto
import com.grandcouncil.remote.api.dto.ModelEntryDto
import com.grandcouncil.remote.api.dto.SessionEntryDto
import com.grandcouncil.remote.api.dto.StatusDto
import com.grandcouncil.remote.api.dto.TabListEntryDto
import com.grandcouncil.remote.api.dto.InboxReceiptDto
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * Reasonix serve REST 接口（附录 A：26 端点）。
 * M1 实现会话列表 + 状态握手；其余端点按 M2/M3 里程碑逐步启用，
 * 接口先声明以保证协议差异在 api 层内隔离。
 *
 * 认证：token 模式由 HttpClientFactory 拦截器注入 ?token=；
 * password 模式需先 POST /login 建立 session cookie（M2 细化）。
 */
interface ReasonixApi {

    // ---- 网关（单入口远程网关：servepool /manifest）----

    /** GET /manifest — 入口连接下的项目列表（网关 Bearer token 认证） */
    @GET("manifest")
    suspend fun manifest(): List<ProjectEntryDto>

    // ---- 会话管理 ----

    /** GET /sessions — 会话列表（M1 核心） */
    @GET("sessions")
    suspend fun listSessions(): List<SessionEntryDto>

    /** GET /projects — 所有项目的会话列表（单个 serve 浏览全部项目；#9440） */
    @GET("projects")
    suspend fun listProjects(): List<ProjectSessionsDto>

    /** POST /attachments — 上传图片返回 @ref（body: {"data":base64,"mime"}；#9441） */
    @POST("attachments")
    suspend fun uploadAttachment(@Body body: JsonObject): AttachmentRefDto

    /** GET /sessions/{id} — Web UI 页面（原生 App 用 /history，见下） */

    /**
     * POST /new — 新建会话（204 无 body；空 body 确保 application/json Content-Type，serve CSRF 守卫要求）。
     * 任务 540 路线 B：响应头 X-Reasonix-Session-Path 携带新会话文件路径，
     * 供创建后定位导航（走 Response 拿头，同 /submit 的 Response 模式）。
     */
    @POST("new")
    suspend fun newSession(@Body body: JsonObject = JsonObject(emptyMap())): retrofit2.Response<Unit>

    /** POST /delete-session — 删除会话（M2，需确认弹窗）。serve 成功时回 204，不带响应体 */
    @POST("delete-session")
    suspend fun deleteSession(@Body body: JsonObject): Unit

    // ---- 对话 ----

    /**
     * POST /submit — 发送消息（state-changing，JSON Content-Type）。
     *
     * 声明成 Response<Unit> 是契约的一部分，不要改回 JsonObject：serve 成功时只写状态码、不写响应体
     * （普通消息 202，/model /effort 等斜杠命令 204）。Retrofit 对 Unit 不经过 JSON 转换器；
     * 声明成 JsonObject 会把空响应体当 JSON 解析而抛异常——成功也变成失败（ServeResponseContractTest 有反例）。
     * tl538a：返回 Response 显式判非 2xx——409 等业务拒绝不得被当成功吞掉
     * （原 JsonObject 形态下 409 被静默，UI 排队中假象）。
     */
    @POST("submit")
    suspend fun submit(@Body body: JsonObject): retrofit2.Response<Unit>

    /** POST /cancel — 取消当前回合（serve 成功时回 204，不带响应体） */
    @POST("cancel")
    suspend fun cancel(@Body body: JsonObject = JsonObject(emptyMap())): Unit

    /**
     * GET /history — 当前绑定会话的对话历史（只读；切换会话用 /resume）。
     *
     * tl2163 增量机制（20261214 GC 接入）：响应头 `X-History-Cursor: v1:<count>:<digest>`
     * 标识客户端持有的前缀；带 `since=<count>&prefix=<digest>` 返回增量 envelope
     * `{head, reset, cursor, messages}`（reset=true 表示失配，messages 全量）。
     * 不带参数时返回全量数组（旧客户端兼容路径）。
     *
     * 返回 ResponseBody：响应形态二义（全量数组 / 增量 envelope），调用方按 JSON 顶层
     * 是数组还是对象解析（见 HistoryCursorStore 伴生解析函数）。
     */
    @GET("history")
    suspend fun history(
        @Query("since") since: Int? = null,
        @Query("prefix") prefix: String? = null,
    ): retrofit2.Response<okhttp3.ResponseBody>

    /** POST /resume — 切换到指定会话（body: {"path": "<会话文件绝对路径>"}，来自 /sessions 的 path；返回 204） */
    @POST("resume")
    suspend fun resume(@Body body: JsonObject): Unit

    /** POST /heartbeat — 远程持有会话的存活心跳（body: {"name"}；204；serve 端 90s 无心跳自动释放） */
    @POST("heartbeat")
    suspend fun heartbeat(@Body body: JsonObject): Unit

    /**
     * POST /takeover-session — 显式获取所有权（任务 538：GC 唯一 acquire 入口，设备级语义；
     * body: {"name","from"[,"force"]}）。
     *
     * 要拿到状态码，所以声明成带响应体的 Response（不要改回 Unit）：
     *   204 = 已接管（桌面端点了允许，或强制通道没弹框直接放行），不带响应体；
     *   202 = 桌面端已同意，但它手上的回合还没让出，响应体 {"status":"pending","session":…,"pollWindowSeconds":…}，
     *         客户端要轮询 [takeoverStatus] 到终态（SessionRepository.takeoverSession）；
     *   409 = 被拒绝 / 没人确认（原因在响应体里）。
     */
    @POST("takeover-session")
    suspend fun takeoverSessionRaw(@Body body: JsonObject): retrofit2.Response<okhttp3.ResponseBody>

    /** GET /status?session=<名字> — 接管 202 之后轮询用：takeoverPending / takeoverStatus / takeoverMessage */
    @GET("status")
    suspend fun takeoverStatus(@Query("session") session: String): okhttp3.ResponseBody

    /** GET /context — 上下文（M3） */
    @GET("context")
    suspend fun context(@Query("session") sessionId: String?): JsonObject

    // ---- 审批 ----

    // 下面三个接口 serve 成功时都回 204、不带响应体，所以声明成 Unit（同 /submit 的说明）。

    /** POST /approve — 审批通过（M2） */
    @POST("approve")
    suspend fun approve(@Body body: JsonObject): Unit

    /** POST /answer — 回答审批问题（M2） */
    @POST("answer")
    suspend fun answer(@Body body: JsonObject): Unit

    /** POST /bypass — 绕过审批（M2） */
    @POST("bypass")
    suspend fun bypass(@Body body: JsonObject): Unit

    // ---- 历史操作（M3：rewind/fork/compact/summarize/checkpoints/branches） ----
    // ---- Goal/Todo（M3：goal/todos） ----

    // ---- 系统 ----

    /** GET /status — serve 状态握手（M1 连接测试第三层） */
    @GET("status")
    suspend fun getStatus(): StatusDto

    /** GET /capabilities — 能力宣告（任务 540：含 "child-session" 时显示派生入口） */
    @GET("capabilities")
    suspend fun capabilities(): CapabilitiesDto

    /** POST /spawn-child-session — 从当前会话派生子会话（任务 540，serve 实验开关开才存在；返回 {path, source}） */
    @POST("spawn-child-session")
    suspend fun spawnChildSession(@Body body: JsonObject = JsonObject(emptyMap())): ChildSessionDto

    /** POST /tool-approval-mode — 切换工具审批模式：ask | auto | yolo（PC 端三档） */
    @POST("tool-approval-mode")
    suspend fun toolApprovalMode(@Body body: JsonObject): Unit

    /** POST /composer-profile — 协作模式三轴合一（tl2380：normal/plan/goal + toolApprovalMode + goal）。
     *  rx composer_profile.go 契约：body {collaborationMode, toolApprovalMode, goal}；
     *  collaborationMode 只收 normal/plan/goal（autopilot 不在此端点）；响应 {drainedApprovalIDs} */
    @POST("composer-profile")
    suspend fun composerProfile(@Body body: JsonObject): Unit

    /** POST /plan — plan 模式开关（执行-规划双模型；body: {"on": bool}） */
    @POST("plan")
    suspend fun plan(@Body body: JsonObject): Unit

    /** GET /models — 模型列表（ref/kind/active/default） */
    @GET("models")
    suspend fun models(): List<ModelEntryDto>

    // ---- 桌面代理模式（tl2222：/tabs 系列，网关根级端点）----

    /** GET /tabs — 列出桌面已开标签页（TabListEntry 数组） */
    @GET("tabs")
    suspend fun listTabs(): List<TabListEntryDto>

    /** POST /tabs/open — 遥控开新 tab（不抢焦点）。返回 200 TabListEntry（与 list 对齐） */
    @POST("tabs/open")
    suspend fun openTab(@Body body: JsonObject): TabListEntryDto

    /** POST /tabs/{id}/close — 遥控关 tab（仅 remoteOpened=true 的行可关）。返回 {"status":"ok"} */
    @POST("tabs/{id}/close")
    suspend fun closeTab(@retrofit2.http.Path("id") tabId: String): JsonObject

    /** POST /tabs/{id}/cancel — 取消当前回合（等效桌面终止按钮）。返回 {"status":"stop_requested","stopLevel":1|2|3} */
    @POST("tabs/{id}/cancel")
    suspend fun cancelTab(@retrofit2.http.Path("id") tabId: String): JsonObject

    // ---- 注入通道（POST /p/<id>/inbox/items，tl2222 增强）----

    /**
     * POST /p/{projectId}/inbox/items — 注入输入到 tab（代理模式发送通道）。
     * 请求体：{"session":"<会话名>","input":"<文本>","source":"gateway-inbox:<deviceId>"}。
     * 成功 202 + InboxReceipt（itemID/disposition/position/paused/idempotent/source）。
     * disposition："immediate"（立即派发）/"followup"（回合结束发送）。
     *
     * 路径写成裸 `inbox/items`（非 `p/{projectId}/inbox/items`）——与 `resume`/`sessions` 同款：
     * baseUrl 由 `createApi(profile.copy(projectId = projectId))` 携带 `/p/<projectId>/` 前缀，
     * 路径再带一次会双前缀（`/p/x/p/x/inbox/items`）→ 501。projectId 不进 @Path（已由 baseUrl 承载）。
     */
    @POST("inbox/items")
    suspend fun injectInboxItem(
        @Body body: JsonObject,
    ): InboxReceiptDto

    // ---- 历史读取（GET /p/<id>/history，代理模式正文源）----

    /**
     * GET /p/{projectId}/history — 读取指定项目的会话历史（代理模式正文源，tl2163 增量 cursor）。
     * [sessionName] 非空时读取指定会话（/resume + history 组合的项目路由版本）。
     * 用 Response<ResponseBody> 拿 X-History-Cursor 响应头（与直连模式 ReasonixAdapter 同款）。
     *
     * 路径写成裸 `history`（非 `p/{projectId}/history`）——与 `resume`/`sessions` 同款：
     * baseUrl 已携带 `/p/<projectId>/` 前缀，路径再带一次会双前缀（`/p/x/p/x/history`）→ 501。
     * projectId 不进 @Path（已由 baseUrl 承载）。
     */
    @GET("history")
    suspend fun projectHistory(
        @Query("session") sessionName: String? = null,
        @Query("since") since: Int? = null,
        @Query("prefix") prefix: String? = null,
    ): retrofit2.Response<okhttp3.ResponseBody>
}
