package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2475：客户端缺陷批次——错误文案（Q1 传图 / Q2 断流 / Q6 待办降级）。
 *
 * 旧形态裸抛 HTTP 码/英文异常串（「图片上传失败: HTTP 501 Not Implemented」、
 * 「unexpected end of stream on http://…」）。修复=中文可读文案 + 下一步指引。
 *
 * 破坏即红（A4）：把文案改回裸码/英文串 → 本文件红。
 */
class ClientErrorTextTest {

    // ---- Q1 图片上传失败（A4）----

    @Test
    fun `Q1 501——给升级电脑端下一步，不裸抛 HTTP 码`() {
        val text = attachmentFailureText("HTTP 501 Not Implemented")
        assertTrue("应含升级指引：$text", text.contains("升级"))
        assertFalse("不应裸露 HTTP 码：$text", text.contains("501"))
        assertFalse("不应裸露英文异常：$text", text.contains("Not Implemented"))
    }

    @Test
    fun `Q1 网络错误——中文提示，不含英文异常串`() {
        val text = attachmentFailureText("unexpected end of stream on http://100.66.1.2:18789/")
        assertTrue("应中文提示：$text", text.contains("网络错误") || text.contains("上传失败"))
        assertFalse("不应裸露英文异常串：$text", text.contains("unexpected end of stream"))
    }

    @Test
    fun `Q1 null 错误——兜底中文，不崩`() {
        val text = attachmentFailureText(null)
        assertTrue("null 兜底：$text", text.contains("上传失败"))
    }

    // ---- Q2 断流（A4）----

    @Test
    fun `Q2 OkHttp 断流——换中文可读提示，不裸抛英文串`() {
        val text = streamDropText("unexpected end of stream on http://100.66.1.2:18789/")
        assertTrue("应含中文提示：$text", text.contains("连接") || text.contains("重连"))
        assertFalse("不应裸露英文串：$text", text.contains("unexpected end of stream"))
    }

    @Test
    fun `Q2 connection reset——中文提示`() {
        val text = streamDropText("connection reset by peer")
        assertTrue("应含中文提示：$text", text.contains("连接") || text.contains("重连"))
        assertFalse("不应裸露英文串：$text", text.contains("connection reset"))
    }

    @Test
    fun `Q2 null——兜底中文，不崩`() {
        val text = streamDropText(null)
        assertTrue("null 兜底：$text", text.contains("连接") || text.contains("重连"))
    }

    // ---- Q6 待办降级（A5 破坏即红）----

    @Test
    fun `Q6 404——版本不支持降级文案`() {
        val text = todosLoadErrorText("HTTP 404 Not Found")
        assertTrue("应含版本不支持：$text", text.contains("版本不支持"))
        assertFalse("不应裸露状态码：$text", text.contains("404"))
    }

    @Test
    fun `Q6 501——版本不支持降级文案`() {
        val text = todosLoadErrorText("HTTP 501 Not Implemented")
        assertTrue("应含版本不支持：$text", text.contains("版本不支持"))
    }

    @Test
    fun `Q6 其他错误——保留可读信息，不降级`() {
        val text = todosLoadErrorText("connection timeout")
        assertTrue("应含加载失败：$text", text.contains("加载失败"))
        assertFalse("非 404/501 不应降级：$text", text.contains("版本不支持"))
    }
}
