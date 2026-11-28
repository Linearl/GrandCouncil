package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 接管失败文案（takeoverFailureMessage）的验收矩阵。
 *
 * 背景：20261127 实测，点「获取所有权」后请求超时，界面毫无反应——失败原因写进了
 * 只有「没有任何消息」时才显示的 error。现在失败走可见通道，并且文案要回答
 * 「为什么失败 + 我接下来能做什么」，不能只把异常堆给用户。
 *
 * 分流依据是异常类型 / 消息里的线索（Retrofit 的 HttpException 在 JVM 测试里不便构造，
 * 这里用带状态码的消息模拟，与现有 sendFailureMessage 的做法一致）。
 */
class TakeoverFailureMessageTest {

    // ---- 409：别人正在用（最常见，也最该说清楚）----

    @Test
    fun `409 提示电脑端正在使用`() {
        val msg = takeoverFailureMessage(RuntimeException("HTTP 409 Conflict"))
        assertTrue(msg.contains("电脑"))
    }

    @Test
    fun `409 文案给出能做的动作`() {
        val msg = takeoverFailureMessage(RuntimeException("HTTP 409 Conflict"))
        assertTrue("应告诉用户怎么办: $msg", msg.contains("关闭") || msg.contains("稍后"))
    }

    @Test
    fun `409 文案不出现内部词 serve`() {
        val msg = takeoverFailureMessage(RuntimeException("HTTP 409 Conflict"))
        assertFalse("不该出现内部叫法: $msg", msg.contains("serve"))
    }

    // ---- 409 必须是独立的状态码，不能被子串误判 ----
    // 判例：本仓曾出过 contains("429") 把无关数字当成 429 的事故（tl1716）。

    @Test
    fun `端口号 4090 不是 409`() {
        val msg = takeoverFailureMessage(IOException("Failed to connect to localhost/127.0.0.1:4090"))
        assertTrue("4090 不该被当成被占用: $msg", !msg.contains("正在使用"))
        assertTrue(msg.contains("连不上"))
    }

    @Test
    fun `独立的 409 仍按被占用处理`() {
        val msg = takeoverFailureMessage(RuntimeException("HTTP 409"))
        assertTrue(msg.contains("正在使用"))
    }

    // ---- 超时：服务没响应（实测遇到的就是这种）----

    @Test
    fun `SocketTimeoutException 提示没有响应`() {
        val msg = takeoverFailureMessage(SocketTimeoutException("timeout"))
        assertTrue(msg.contains("没有响应"))
    }

    @Test
    fun `消息里含 timeout 也按超时处理`() {
        val msg = takeoverFailureMessage(RuntimeException("timeout"))
        assertTrue(msg.contains("没有响应"))
    }

    @Test
    fun `超时文案给出下一步`() {
        val msg = takeoverFailureMessage(SocketTimeoutException())
        assertTrue("应给出可操作建议: $msg", msg.contains("重试") || msg.contains("检查"))
    }

    // ---- 网络不通 ----

    @Test
    fun `UnknownHostException 提示网络或地址`() {
        val msg = takeoverFailureMessage(UnknownHostException("example.invalid"))
        assertTrue(msg.contains("网络") || msg.contains("地址"))
    }

    @Test
    fun `IOException 提示网络`() {
        val msg = takeoverFailureMessage(IOException("Connection refused"))
        assertTrue(msg.contains("网络"))
    }

    // ---- 兜底：未知错误也要有话可说，不能是空 ----

    @Test
    fun `空异常给兜底文案而非空串`() {
        val msg = takeoverFailureMessage(null)
        assertTrue(msg.isNotBlank())
        assertTrue(msg.contains("接管") || msg.contains("所有权"))
    }

    @Test
    fun `无消息的异常给兜底文案`() {
        val msg = takeoverFailureMessage(RuntimeException())
        assertTrue(msg.isNotBlank())
    }

    @Test
    fun `未知错误保留原始信息便于排查`() {
        val msg = takeoverFailureMessage(RuntimeException("HTTP 500 boom"))
        assertTrue(msg.contains("boom"))
    }

    // ---- 所有分支的共同性质 ----

    @Test
    fun `任何分支都不出现内部术语`() {
        val cases = listOf(
            RuntimeException("HTTP 409 Conflict"), SocketTimeoutException("timeout"),
            UnknownHostException("x"), IOException("refused"), RuntimeException("HTTP 500 boom"), null,
        )
        for (e in cases) {
            val msg = takeoverFailureMessage(e)
            for (term in listOf("serve", "takeover-session", "HTTP 4", "HTTP 5", "Exception")) {
                assertFalse("不该出现『$term』: $msg", msg.contains(term))
            }
        }
    }

    @Test
    fun `InterruptedIOException 也归为超时`() {
        val msg = takeoverFailureMessage(InterruptedIOException("I/O interrupted"))
        assertTrue(msg.contains("没有响应"))
    }

    // ---- 桌面端确认的结果（依据 409 响应体里服务端给的明确说明）----
    // 桌面端收到接管请求会弹窗请用户确认（等 30 秒）。两种结局都以 409 回给手机，
    // 但含义完全不同：一种是被拒绝，一种是没人确认。不能都笼统说成「被占用」。

    @Test
    fun `桌面端用户拒绝 按拒绝解释并指引去电脑上允许`() {
        val msg = takeoverFailureMessage(
            RuntimeException("HTTP 409 Conflict"),
            errorBody = "takeover rejected by the desktop user; this device keeps local control",
        )
        assertTrue("应说明是被拒绝: $msg", msg.contains("拒绝"))
        assertTrue("应指引下一步: $msg", msg.contains("电脑"))
    }

    @Test
    fun `桌面端无人确认 按未确认解释而不是被占用`() {
        val msg = takeoverFailureMessage(
            RuntimeException("HTTP 409 Conflict"),
            errorBody = "takeover request timed out (no desktop response within 30s); the session stays under local control",
        )
        assertTrue("应说明是没确认: $msg", msg.contains("确认"))
        assertFalse("不该说成被占用或被拒绝: $msg", msg.contains("正在使用") || msg.contains("拒绝"))
        // 20261127 起：没人在电脑前时不再只指引「去电脑上点允许」，而是提供「仍然接管」（见 ForceTakeoverTest）
        assertTrue("应提供仍然接管: $msg", msg.contains("仍然接管"))
    }

    @Test
    fun `未确认提示带桌面端确认窗口的秒数`() {
        val msg = takeoverFailureMessage(
            RuntimeException("HTTP 409 Conflict"),
            errorBody = "takeover request timed out (no desktop response within 30s)",
        )
        val seconds = (com.grandcouncil.remote.repository.LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS / 1000).toString()
        assertTrue("应写明窗口秒数 $seconds: $msg", msg.contains(seconds))
    }

    @Test
    fun `带响应体时同样不泄漏内部英文说明`() {
        val bodies = listOf(
            "takeover rejected by the desktop user; this device keeps local control",
            "takeover request timed out (no desktop response within 30s); the session stays under local control",
        )
        for (b in bodies) {
            val msg = takeoverFailureMessage(RuntimeException("HTTP 409 Conflict"), errorBody = b)
            for (term in listOf("takeover", "desktop user", "timed out", "local control", "HTTP 4")) {
                assertFalse("不该出现『$term』: $msg", msg.contains(term))
            }
        }
    }

    @Test
    fun `响应体缺失或无关时 409 仍按被占用兜底`() {
        val noBody = takeoverFailureMessage(RuntimeException("HTTP 409 Conflict"), errorBody = null)
        assertTrue(noBody.contains("正在使用") || noBody.contains("占用"))
        val junk = takeoverFailureMessage(RuntimeException("HTTP 409 Conflict"), errorBody = "{\"error\":\"conflict\"}")
        assertTrue(junk.contains("正在使用") || junk.contains("占用"))
    }

    // ---- 等待桌面端确认期间的提示 ----

    @Test
    fun `等待提示写明否决窗口——点拒绝可阻止否则自动接管`() {
        val t = takeoverWaitingText()
        assertTrue("应提到电脑: $t", t.contains("电脑"))
        // tl1854 R3 后桌面超时=自动允许：指引从「去点允许」改为「拒绝可阻止」
        assertTrue("应说明拒绝可阻止: $t", t.contains("拒绝") && t.contains("阻止"))
        assertTrue("应说明无人操作会自动接管: $t", t.contains("自动接管"))
        val seconds = (com.grandcouncil.remote.repository.LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS / 1000).toString()
        assertTrue("应带窗口秒数 $seconds: $t", t.contains(seconds))
    }

    @Test
    fun `等待提示与超时文案用的是同一个窗口秒数`() {
        val timeoutMsg = takeoverFailureMessage(
            RuntimeException("HTTP 409 Conflict"),
            errorBody = "takeover request timed out (no desktop response within 30s)",
        )
        val seconds = (com.grandcouncil.remote.repository.LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS / 1000).toString()
        assertTrue(takeoverWaitingText().contains(seconds))
        assertTrue(timeoutMsg.contains(seconds))
    }
}

/**
 * 会话加载失败文案（loadFailureText）——20261127 实测，加载失败时界面直接显示
 * 「HTTP 400 Bad Request」原文。
 */
class LoadFailureTextTest {

    @Test
    fun `409 说明是电脑端正在使用并指引关闭后重试`() {
        val t = loadFailureText("HTTP 409 Conflict")
        assertTrue(t.contains("电脑"))
        assertTrue(t.contains("重试"))
    }

    @Test
    fun `非 409 一律说没加载出来并给出排查方向`() {
        for (raw in listOf("HTTP 400 Bad Request", "HTTP 500 Internal Server Error", "timeout", "connect refused", "")) {
            val t = loadFailureText(raw)
            assertTrue("应说明没加载出来: $t", t.contains("没有加载出来"))
            assertTrue("应给出排查方向: $t", t.contains("Reasonix") || t.contains("网络"))
            assertTrue("应有重试指引: $t", t.contains("重试"))
        }
    }

    @Test
    fun `不向用户透出状态码与英文原文`() {
        for (raw in listOf("HTTP 400 Bad Request", "HTTP 409 Conflict", "HTTP 500 Internal Server Error", "timeout")) {
            val t = loadFailureText(raw)
            assertFalse("不该出现 HTTP: $t", t.contains("HTTP"))
            assertFalse("不该出现英文原文: $t", t.contains("Bad Request") || t.contains("Conflict") || t.contains("timeout"))
        }
    }

    @Test
    fun `端口号 4090 不被当成 409`() {
        val t = loadFailureText("Failed to connect to /127.0.0.1:4090")
        assertFalse(t.contains("正在使用"))
    }
}

/** 点开一个电脑上还没运行的项目、请求失败时的说法（projectStartFailureText） */
class ProjectStartFailureTextTest {

    @Test
    fun `超时——说明是电脑上启动没能在 45 秒内完成，并指引再点开一次`() {
        for (raw in listOf("timeout", "java.net.SocketTimeoutException: timeout", "timed out")) {
            val t = projectStartFailureText(raw)
            assertTrue("应提到 45 秒: $t", t.contains("45"))
            assertTrue("应说明是在等电脑上启动: $t", t.contains("启动"))
            assertTrue("应指引再点开一次: $t", t.contains("再点开一次"))
        }
    }

    @Test
    fun `其它失败与空描述——按没启动起来处理并给出下一步`() {
        for (raw in listOf("HTTP 503 Service Unavailable", "Failed to connect to /127.0.0.1:18789", "", null)) {
            val t = projectStartFailureText(raw)
            assertTrue("应说明没启动起来: $t", t.contains("没有启动起来"))
            assertTrue("应给出下一步: $t", t.contains("再点开") && t.contains("Reasonix"))
        }
    }

    @Test
    fun `不向用户透出状态码与英文原文`() {
        for (raw in listOf("timeout", "HTTP 503 Service Unavailable", "Failed to connect to /127.0.0.1:18789")) {
            val t = projectStartFailureText(raw)
            assertFalse("不该出现 HTTP: $t", t.contains("HTTP"))
            assertFalse("不该出现英文原文: $t", Regex("[A-Za-z]{3,}").containsMatchIn(t.replace("Reasonix", "")))
        }
    }
}
