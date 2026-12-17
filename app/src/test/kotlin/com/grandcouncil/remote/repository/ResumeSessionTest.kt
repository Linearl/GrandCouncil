package com.grandcouncil.remote.repository

import com.grandcouncil.remote.api.HttpClientFactory
import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * tl2222 代理模式：POST /resume 绑定会话（[SessionRepository.resumeSession]）的验收矩阵。
 *
 * 根因（tl2222）：虚拟项目（global）的 GET /p/<id>/history 只返回「当前绑定会话」的历史，
 * GC 代理模式此前没做 /resume 绑定，导致对话内容一直加载不出来。resumeSession 是
 * loadProxyHistory 的前置一步——这里钉死它的请求形态与成败判定。
 *
 * 用本地 HttpServer 按 serve 的真实应答形态应答（与 ServeResponseContractTest 同款）：
 * 成功只写状态码 204、不写响应体；失败回非 2xx。仓库层必须据此判成败。
 */
class ResumeSessionTest {

    /** 强制下一个请求回这个状态码（0 = 不强制，走正常分支） */
    private val forcedStatus = AtomicInteger(0)

    /** 最近一次收到的请求方法/路径/请求体，断言 resume 的 wire 形态 */
    private val lastMethod = AtomicReference("")
    private val lastPath = AtomicReference("")
    private val lastBody = AtomicReference("")

    private lateinit var server: HttpServer
    private lateinit var profile: ConnectionProfile
    private lateinit var repository: SessionRepository

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex -> handle(ex) }
        server.start()
        profile = ConnectionProfile(
            id = "resume",
            name = "resume",
            baseUrl = "http://127.0.0.1:${server.address.port}",
            authMode = AuthMode.TOKEN,
            token = "test-token",
        )
        repository = SessionRepository()
        forcedStatus.set(0)
        lastMethod.set("")
        lastPath.set("")
        lastBody.set("")
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(ex: HttpExchange) {
        lastMethod.set(ex.requestMethod)
        lastPath.set(ex.requestURI.path)
        lastBody.set(ex.requestBody.readBytes().toString(Charsets.UTF_8))
        val forced = forcedStatus.getAndSet(0)
        if (forced != 0) {
            respond(ex, forced, """{"error":"forced"}""")
            return
        }
        // serve.go /resume：成功只写 204、不带响应体（与 /cancel /new 等一致）
        respond(ex, 204)
    }

    private fun respond(ex: HttpExchange, status: Int, body: String = "") {
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
        if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
        ex.close()
    }

    @Test
    fun `resume 成功——serve 回 204 无响应体，仓库层必须判成功`() = runBlocking<Unit> {
        val result = repository.resumeSession(profile, "global", "/virtual/global/s1.jsonl")
        assertTrue("失败：${result.exceptionOrNull()}", result.isSuccess)
    }

    @Test
    fun `resume 请求形态——POST 到项目路由下的 resume、body 带 path`() = runBlocking<Unit> {
        repository.resumeSession(profile, "global", "/virtual/global/s1.jsonl")
        assertEquals("POST", lastMethod.get())
        assertTrue("路径应落在项目路由下：${lastPath.get()}", lastPath.get().endsWith("/p/global/resume"))
        assertTrue("body 应带会话路径：${lastBody.get()}", lastBody.get().contains("/virtual/global/s1.jsonl"))
    }

    @Test
    fun `resume 失败——非 2xx 必须判失败（不静默吞掉）`() = runBlocking<Unit> {
        forcedStatus.set(409)
        val result = repository.resumeSession(profile, "global", "/virtual/global/s1.jsonl")
        assertTrue("非 2xx 必须判失败", result.isFailure)
    }

    @Test
    fun `resume 失败——404 也判失败（会话不存在、路由缺失）`() = runBlocking<Unit> {
        forcedStatus.set(404)
        val result = repository.resumeSession(profile, "global", "/virtual/global/missing.jsonl")
        assertTrue(result.isFailure)
    }

    @Test
    fun `resume 传入 projectId 被路由到对应项目下的 resume（真实项目不受影响）`() = runBlocking<Unit> {
        repository.resumeSession(profile, "Obsidian-Valut", "/w/Obsidian-Valut/s2.jsonl")
        assertTrue("路径应按传入 projectId 路由：${lastPath.get()}", lastPath.get().endsWith("/p/Obsidian-Valut/resume"))
    }

    @Test
    fun `resume 失败不返回成功 Result——反例 兜住非 2xx`() = runBlocking<Unit> {
        forcedStatus.set(500)
        val result = repository.resumeSession(profile, "global", "/virtual/global/s1.jsonl")
        assertFalse("500 不该判成功", result.isSuccess)
    }
}
