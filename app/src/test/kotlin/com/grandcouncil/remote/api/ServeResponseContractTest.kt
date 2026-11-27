package com.grandcouncil.remote.api

import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.repository.SessionRepository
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * 接口声明与 serve 成功响应的契约测试。
 *
 * serve 的写接口在成功时**不写响应体**，只写状态码（`internal/serve/serve.go` 各处理函数的末尾）：
 * `/submit` 是 202，`/cancel` `/approve` `/answer` `/bypass` `/delete-session` `/resume` `/heartbeat`
 * `/tool-approval-mode` `/plan` `/new` 是 204，`/takeover-session` 等桌面确认时是 202 且带一段 JSON。
 *
 * 这里起一个本地 HTTP 服务，按 serve 的上述形态应答，断言仓库层在这些「成功响应」下必须判成功。
 * 成因见最后一个用例：接口若声明成「返回 JSON 对象」，成功响应也会被解析失败或拿到空值而变成失败。
 * 这类错误以前被上层「用 runCatching 包住 Result」的写法掩盖（失败被当成功），修掉吞错之后就会
 * 把每一次成功的发送 / 审批 / 停止都显示成失败——所以在这里钉死。
 */
class ServeResponseContractTest {

    /** 非 0 时，下一次请求强制回这个状态码（验证拒绝仍然判失败） */
    private val forcedStatus = AtomicInteger(0)

    private lateinit var server: HttpServer
    private lateinit var profile: ConnectionProfile
    private lateinit var api: ReasonixApi
    private lateinit var repository: SessionRepository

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
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(ex: HttpExchange) {
        val path = ex.requestURI.path
        forcedStatus.getAndSet(0).takeIf { it != 0 }?.let {
            respond(ex, it, """{"error":"forced"}""")
            return
        }
        when {
            // serve.go submit：普通消息被受理后只写状态码，后面没有别的输出
            path.endsWith("/submit") -> respond(ex, 202)
            // serve.go takeoverSession：需要桌面确认时带一段 JSON；直接拿到时是 204（下面一档）
            path.endsWith("/takeover-session") -> respond(
                ex, 202,
                """{"status":"pending","session":"s1","pollWindowSeconds":30}""",
            )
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
    fun `接管——serve 回 202 且带 JSON 响应体时也必须判成功`() = runBlocking<Unit> {
        api.takeoverSession(buildJsonObject { put("name", "d1"); put("from", "desktop") })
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
