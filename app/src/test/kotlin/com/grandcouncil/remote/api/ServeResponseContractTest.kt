package com.grandcouncil.remote.api

import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteSession
import com.grandcouncil.remote.repository.LeasePolicy
import com.grandcouncil.remote.repository.SessionRepository
import com.grandcouncil.remote.repository.TakeoverPendingException
import com.grandcouncil.remote.ui.sessions.takeoverFailureMessage
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import java.net.InetSocketAddress
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 接口声明与 serve 成功响应的契约测试。
 *
 * serve 的写接口在成功时**不写响应体**，只写状态码（`internal/serve/serve.go` 各处理函数的末尾）：
 * `/submit` 是 202，`/cancel` `/approve` `/answer` `/bypass` `/delete-session` `/resume` `/heartbeat`
 * `/tool-approval-mode` `/plan` `/new` 是 204；`/takeover-session` 直接拿到时是 204，电脑端已同意但还在让出时是 202 且带一段 JSON。
 *
 * 这里起一个本地 HTTP 服务，按 serve 的上述形态应答，断言仓库层在这些「成功响应」下必须判成功。
 * 成因见最后一个用例：接口若声明成「返回 JSON 对象」，成功响应也会被解析失败或拿到空值而变成失败。
 * 这类错误以前被上层「用 runCatching 包住 Result」的写法掩盖（失败被当成功），修掉吞错之后就会
 * 把每一次成功的发送 / 审批 / 停止都显示成失败——所以在这里钉死。
 */
class ServeResponseContractTest {

    /** 非 0 时，下一次请求强制回这个状态码（验证拒绝仍然判失败） */
    private val forcedStatus = AtomicInteger(0)

    /** 接管应答："" = 204 直接拿到；"pending" = 202（电脑端已同意、等它让出）+ 轮询脚本 */
    private val takeoverMode = AtomicReference("")

    /** 202 之后每次 GET /status?session=… 的应答，按顺序取、最后一项重复：p = 还在等，d = 已完成，f = 失败 */
    private val statusScript = ArrayDeque<String>()
    private val statusPolls = AtomicInteger(0)

    /**
     * 「状态接口不带轮询字段」模式下，每次 GET /sessions 里目标会话的 heldBy，按顺序取、最后一项重复。
     * 这是 reasonix 当前构建的真实形态（20261127 实测）：/status 里没有 takeoverPending，只能看会话列表的持有状态。
     */
    private val heldByScript = ArrayDeque<String>()
    private val sessionPolls = AtomicInteger(0)

    private lateinit var server: HttpServer
    private lateinit var profile: ConnectionProfile
    private lateinit var api: ReasonixApi
    private lateinit var repository: SessionRepository

    /** 接管的目标会话（服务端按名字回报轮询状态） */
    private val session = RemoteSession(
        id = "s1", title = "s1", turns = 0, isCurrent = false,
        heldBy = HeldBy.FREE, agent = AgentType.REASONIX, path = "/virtual/s1.jsonl",
    )

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex -> handle(ex) }
        server.start()
        profile = ConnectionProfile(
            id = "contract",
            name = "contract",
            baseUrl = "http://127.0.0.1:${server.address.port}",
            authMode = AuthMode.TOKEN,
            token = "test-token",
        )
        api = HttpClientFactory.createApi(profile)
        repository = SessionRepository()
        takeoverMode.set("")
        statusScript.clear()
        statusPolls.set(0)
        heldByScript.clear()
        sessionPolls.set(0)
        // 轮询间隔和宽限调短：202 响应体里给的窗口是 1 秒，整条用例几百毫秒内跑完
        LeasePolicy.takeoverPollIntervalMsForTest = 20
        LeasePolicy.takeoverPollGraceMsForTest = 200
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(ex: HttpExchange) {
        val path = ex.requestURI.path
        val query = ex.requestURI.rawQuery.orEmpty()
        forcedStatus.getAndSet(0).takeIf { it != 0 }?.let {
            respond(ex, it, """{"error":"forced"}""")
            return
        }
        when {
            // serve.go submit：普通消息被受理后只写状态码，后面没有别的输出
            path.endsWith("/submit") -> respond(ex, 202)
            // serve.go takeoverSession：直接拿到是 204、不带响应体
            path.endsWith("/takeover-session") && takeoverMode.get().isEmpty() -> respond(ex, 204)
            // serve.go takeoverSession：桌面端已同意但手上的回合没让出 → 202 + JSON，让客户端轮询
            path.endsWith("/takeover-session") -> respond(
                ex, 202,
                """{"status":"pending","session":"s1","pollWindowSeconds":1}""",
            )
            // session_takeover_pending.go decorateTakeoverStatus：/status?session=<名字> 带 takeoverPending 等字段
            path.endsWith("/status") && "session=" in query && takeoverMode.get() == "pending" -> {
                statusPolls.incrementAndGet()
                val step = synchronized(statusScript) { if (statusScript.size <= 1) statusScript.peekFirst() ?: "d" else statusScript.pollFirst() }
                respond(
                    ex, 200,
                    when (step) {
                        "p" -> """{"label":"x","running":true,"takeoverPending":true}"""
                        "f" -> """{"label":"x","takeoverPending":false,"takeoverStatus":"failed","takeoverMessage":"holder did not yield"}"""
                        else -> """{"label":"x","running":false,"takeoverPending":false}"""
                    },
                )
            }
            // reasonix 当前构建的真实形态（20261127 实测）：目标会话是实例自己绑定的会话时，/status 提前返回、不带接管字段
            path.endsWith("/status") && "session=" in query && takeoverMode.get() == "pending-nofields" ->
                respond(ex, 200, """{"label":"x","running":false,"pendingPrompt":false,"used":0,"window":0}""")
            // 这时唯一的信号是会话列表里目标会话的 heldBy（me = 实例已代远程设备持有）
            path.endsWith("/sessions") && takeoverMode.get() == "pending-nofields" -> {
                sessionPolls.incrementAndGet()
                val held = synchronized(heldByScript) { if (heldByScript.size <= 1) heldByScript.peekFirst() ?: "other" else heldByScript.pollFirst() }
                respond(ex, 200, """[{"name":"s1","path":"/virtual/s1.jsonl","title":"s1","turns":0,"current":false,"heldBy":"$held"}]""")
            }
            path.endsWith("/new") -> respond(
                ex, 204, headers = mapOf("X-Reasonix-Session-Path" to "/virtual/new.jsonl"),
            )
            else -> respond(ex, 204)
        }
    }

    /** responseLength 传 -1 = 不带响应体（与 serve 只写状态码的形态一致） */
    private fun respond(ex: HttpExchange, status: Int, body: String = "", headers: Map<String, String> = emptyMap()) {
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
        ex.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
        if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
        ex.close()
    }

    @Test
    fun `发送消息——serve 回 202 无响应体，仓库层必须判成功`() = runBlocking<Unit> {
        val result = repository.submit(profile, "hello")
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
    }

    @Test
    fun `停止——serve 回 204 无响应体，仓库层必须判成功`() = runBlocking<Unit> {
        val result = repository.cancel(profile)
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
    }

    @Test
    fun `审批——serve 回 204 无响应体，仓库层必须判成功`() = runBlocking<Unit> {
        val result = repository.approve(profile, buildJsonObject { put("id", "a1"); put("allow", false) })
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
    }

    @Test
    fun `删除会话——serve 回 204 无响应体，仓库层必须判成功`() = runBlocking<Unit> {
        val result = repository.deleteSession(profile, "s1")
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
    }

    @Test
    fun `回答与绕过——serve 回 204 无响应体，接口层必须判成功`() = runBlocking<Unit> {
        api.answer(buildJsonObject { put("id", "q1") })
        api.bypass(buildJsonObject { put("id", "a1") })
    }

    @Test
    fun `切换审批模式与规划模式——serve 回 204 无响应体，仓库层必须判成功`() = runBlocking<Unit> {
        val mode = repository.setApprovalMode(profile, "auto")
        assertTrue("失败：${mode.exceptionOrNull()}", mode.isSuccess)
        val plan = repository.setPlanMode(profile, true)
        assertTrue("失败：${plan.exceptionOrNull()}", plan.isSuccess)
    }

    @Test
    fun `接管——204 直接拿到，不轮询`() = runBlocking<Unit> {
        val result = repository.takeoverSession(profile, null, session)
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("204 之后不该再去轮询", 0, statusPolls.get())
    }

    @Test
    fun `接管——202 等电脑让出，轮询到完成后才判成功，并回调过一次等待`() = runBlocking<Unit> {
        takeoverMode.set("pending")
        statusScript.addAll(listOf("p", "p", "d"))
        var pendingCallbacks = 0
        val result = repository.takeoverSession(profile, null, session, onPending = { pendingCallbacks++ })
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
        assertTrue("应轮询到完成：${statusPolls.get()}", statusPolls.get() >= 3)
        assertEquals(1, pendingCallbacks)
    }

    @Test
    fun `接管——轮询到服务端报告的失败时判失败，文案不透出内部说明`() = runBlocking<Unit> {
        takeoverMode.set("pending")
        statusScript.addAll(listOf("p", "f"))
        val result = repository.takeoverSession(profile, null, session)
        val e = result.exceptionOrNull()
        assertTrue("应判失败，实际成功", e is TakeoverPendingException)
        val text = takeoverFailureMessage(e)
        assertTrue("应说明接管没有成功: $text", text.contains("接管没有成功"))
        assertFalse("不该透出服务端的内部说明: $text", text.contains("yield") || text.contains("failed"))
    }

    @Test
    fun `接管——一直等不到让出，超过窗口判失败而不是无限等`() = runBlocking<Unit> {
        takeoverMode.set("pending")
        statusScript.add("p")   // 最后一项重复：一直在等
        val started = System.currentTimeMillis()
        val result = repository.takeoverSession(profile, null, session)
        val e = result.exceptionOrNull()
        assertTrue("应判失败，实际成功", e is TakeoverPendingException)
        assertEquals("window-elapsed", (e as TakeoverPendingException).reason)
        assertTrue("应在窗口（1 秒 + 200 毫秒宽限）附近结束，实际 ${System.currentTimeMillis() - started} 毫秒",
            System.currentTimeMillis() - started < 3_000)
    }

    @Test
    fun `接管——状态接口不带轮询字段（reasonix 当前构建），以会话列表的持有状态为准`() = runBlocking<Unit> {
        takeoverMode.set("pending-nofields")
        heldByScript.addAll(listOf("other", "other", "me"))   // 电脑端前两次还持有，第三次释放
        val result = repository.takeoverSession(profile, null, session)
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
        assertTrue("应读过会话列表来判断：${sessionPolls.get()}", sessionPolls.get() >= 3)
    }

    @Test
    fun `接管——状态接口不带轮询字段、会话一直被电脑端持有，超过窗口判失败而不是当成完成`() = runBlocking<Unit> {
        takeoverMode.set("pending-nofields")
        heldByScript.add("other")
        val result = repository.takeoverSession(profile, null, session)
        val e = result.exceptionOrNull()
        assertTrue("应判失败，实际成功", e is TakeoverPendingException)
        assertEquals("window-elapsed", (e as TakeoverPendingException).reason)
    }

    @Test
    fun `接管——状态接口不带轮询字段、会话空闲（没人持有），也不能当成完成`() = runBlocking<Unit> {
        takeoverMode.set("pending-nofields")
        heldByScript.add("")
        val result = repository.takeoverSession(profile, null, session)
        val e = result.exceptionOrNull()
        assertTrue("空闲不等于已接管，应判失败，实际成功", e is TakeoverPendingException)
    }

    @Test
    fun `新建会话——204 加响应头，新会话路径要读得到`() = runBlocking<Unit> {
        val result = repository.newSession(profile)
        assertEquals("/virtual/new.jsonl", result.getOrNull())
    }

    @Test
    fun `非 2xx 仍然必须判失败——改声明不能把拒绝也当成成功`() = runBlocking<Unit> {
        forcedStatus.set(409)
        val sent = repository.submit(profile, "hello")
        assertFalse("发送：serve 拒绝了却判成功", sent.isSuccess)
        assertTrue(
            "发送失败文案应带状态码，实际：${sent.exceptionOrNull()?.message}",
            sent.exceptionOrNull()?.message.orEmpty().contains("HTTP 409"),
        )
        forcedStatus.set(409)
        assertFalse("停止：serve 拒绝了却判成功", repository.cancel(profile).isSuccess)
        forcedStatus.set(409)
        assertFalse(
            "审批：serve 拒绝了却判成功",
            repository.approve(profile, buildJsonObject { put("id", "a1") }).isSuccess,
        )
    }

    @Test
    fun `反例——把无响应体的接口声明成 JSON 对象，成功响应也会变成失败`() = runBlocking<Unit> {
        // 说明这一类问题的成因，不要照这个写法声明接口。
        val wrong = Retrofit.Builder()
            .baseUrl(profile.normalizedBaseUrl())
            .client(HttpClientFactory.createOkHttp(profile))
            .addConverterFactory(
                Json { ignoreUnknownKeys = true; isLenient = true }
                    .asConverterFactory("application/json".toMediaType()),
            )
            .build()
            .create(WrongDeclaration::class.java)

        val cancelled = runCatching { wrong.cancel() }
        assertTrue("204 + 非空的 JsonObject 声明，预期失败，实际成功", cancelled.isFailure)
        val submitted = runCatching { wrong.submit(buildJsonObject { put("input", "x") }) }
        assertTrue("202 无响应体 + Response<JsonObject> 声明，预期失败，实际成功", submitted.isFailure)
    }

    /** 错误示范：serve 成功时不写响应体，这里却按 JSON 对象去要 */
    private interface WrongDeclaration {
        @POST("cancel")
        suspend fun cancel(): JsonObject

        @POST("submit")
        suspend fun submit(@Body body: JsonObject): retrofit2.Response<JsonObject>
    }
}
