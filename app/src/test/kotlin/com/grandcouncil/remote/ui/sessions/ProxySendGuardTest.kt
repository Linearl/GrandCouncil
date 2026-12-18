package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2333：代理模式发送前置校验（proxySendPreflight / proxyWireInput）。
 *
 * 验收硬点：
 * ① 附件上传中禁止丢弃附件只发文字（fail-closed）
 * ② 附件就绪时通过 @ref 前缀随消息发送
 * ③ 空文本且无附件静默拦截
 * ④ 失败保留可编辑草稿（restoreInput）
 */
class ProxySendGuardTest {

    // ---- 放行 ----

    @Test
    fun `纯文字无附件 放行`() {
        val r = proxySendPreflight("你好", attachmentUploading = false, attachmentRef = null)
        assertTrue(r is SendPreflight.Allowed)
    }

    @Test
    fun `附件就绪 放行`() {
        val r = proxySendPreflight("看这张图", attachmentUploading = false, attachmentRef = "img-123")
        assertTrue(r is SendPreflight.Allowed)
    }

    @Test
    fun `附件就绪空文本 放行（附件本身可发）`() {
        val r = proxySendPreflight("", attachmentUploading = false, attachmentRef = "img-123")
        assertTrue(r is SendPreflight.Allowed)
    }

    // ---- 拦截：空文本 ----

    @Test
    fun `空文本且无附件 静默拦截`() {
        val r = proxySendPreflight("", attachmentUploading = false, attachmentRef = null)
        assertTrue(r is SendPreflight.Blocked)
        val blocked = r as SendPreflight.Blocked
        assertTrue(blocked.silent)
        assertFalse(blocked.keepInput)
    }

    // ---- 拦截：附件上传中（fail-closed）----

    @Test
    fun `附件上传中 拦截并提示`() {
        val r = proxySendPreflight("你好", attachmentUploading = true, attachmentRef = null)
        assertTrue(r is SendPreflight.Blocked)
        val blocked = r as SendPreflight.Blocked
        assertFalse(blocked.silent)
        assertTrue(blocked.keepInput)
    }

    @Test
    fun `附件上传中且有文本 保留输入`() {
        val r = proxySendPreflight("看这张图", attachmentUploading = true, attachmentRef = null)
        assertTrue(r is SendPreflight.Blocked)
        val blocked = r as SendPreflight.Blocked
        assertTrue(blocked.keepInput)
    }

    // ---- wire 输入 ----

    @Test
    fun `无附件 wire 输入返回原文`() {
        assertEquals("你好", proxyWireInput("你好", null))
    }

    @Test
    fun `有附件 wire 输入嵌 @ref 前缀`() {
        assertEquals("@img-123 你好", proxyWireInput("你好", "img-123"))
    }

    @Test
    fun `附件就绪空文本 wire 输入只含 @ref`() {
        assertEquals("@img-123 ", proxyWireInput("", "img-123"))
    }
}
