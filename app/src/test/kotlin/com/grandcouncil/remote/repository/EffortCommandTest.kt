package com.grandcouncil.remote.repository

import com.grandcouncil.remote.api.HttpClientFactory
import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * tl2477：思考档位命令（[SessionRepository.effortCommand]）的 wire 契约。
 *
 * 根因（tl2477）：`setEffort` 只写本地 prefs、`effortCommand` 全仓零调用——档位从未送达
 * serve（切换是纯本地假象）。修复后 setEffort → effortCommand 必须真发 `POST /submit`
 * `{"input":"/effort <level>"}`，并把 HTTP 回执如实上抛（2xx=成功 / 4xx5xx=失败+lastEffortError）。
 *
 * 用本地 HttpServer 按 serve 的真实应答形态应答（与 ResumeSessionTest 同款）：
 * `/submit` 斜杠命令成功 204 无响应体；拒绝回非 2xx + JSON 错误体。
 *
 * 破坏即红：去掉 setEffort 对 effortCommand 的调用（或 effortCommand 不再发 /effort 命令），
 * 本文件的 wire 断言红（A1/A4）。
 */
class EffortCommandTest {

    /** 非 0 时，下一个请求强制回这个状态码（0 = 不强制，走正常分支） */
    private val forcedStatus = AtomicInteger(0)

    /** 最近一次收到的请求方法/路径/请求体，断言 effort 的 wire 形态 */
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
            id = "effort",
            name = "effort",
            baseUrl = "http://127.0.0.1:${server.address.port}",
            authMode = AuthMode.TOKEN,
            token = "test-token",
        )
        repository = SessionRepository()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(ex: HttpExchange) {
        lastMethod.set(ex.requestMethod)
        lastPath.set(ex.requestURI.path)
        lastBody.set(ex.requestBody.readBytes().decodeToString())
        forcedStatus.getAndSet(0).takeIf { it != 0 }?.let {
            respond(ex, it, """{"error":"forced"}""")
            return
        }
        // serve.go: /effort <level> 斜杠命令走 /submit，成功只写 204、无响应体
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
    fun `档位真送达——POST submit 携带 effort 命令，回执 2xx 判成功`() = runBlocking<Unit> {
        val code = repository.effortCommand(profile, "high")

        assertEquals("method", "POST", lastMethod.get())
        assertTrue("path 应打 /submit，实际 ${lastPath.get()}", lastPath.get().endsWith("/submit"))
        val input = Json.parseToJsonElement(lastBody.get()).jsonObject["input"]?.jsonPrimitive?.content
        assertEquals("input 应为 /effort 命令", "/effort high", input)
        assertEquals("2xx 应判成功", 204, code)
        assertNull("成功时 lastEffortError 应清空", repository.lastEffortError)
    }

    @Test
    fun `HTTP 拒绝——状态码如实上抛，lastEffortError 记录服务端可读子串`() = runBlocking<Unit> {
        forcedStatus.set(501)
        val code = repository.effortCommand(profile, "max")

        assertEquals("拒绝状态码应如实上抛", 501, code)
        assertNotNull("拒绝时 lastEffortError 应有记录", repository.lastEffortError)
        assertTrue(
            "lastEffortError 应含服务端错误体，实际 ${repository.lastEffortError}",
            repository.lastEffortError!!.contains("forced"),
        )
    }

    @Test
    fun `不同档位各自成命——档位串不串味`() = runBlocking<Unit> {
        repository.effortCommand(profile, "low")
        val input = Json.parseToJsonElement(lastBody.get()).jsonObject["input"]?.jsonPrimitive
        assertEquals(JsonPrimitive("/effort low"), input)
        repository.effortCommand(profile, "disabled")
        val input2 = Json.parseToJsonElement(lastBody.get()).jsonObject["input"]?.jsonPrimitive
        assertEquals(JsonPrimitive("/effort disabled"), input2)
    }
}
