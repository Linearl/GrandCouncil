package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 接管超时后的「仍然接管」（[shouldOfferForceTakeover]）与「只能在手机上查看的项目」的文案。
 *
 * 背景（用户 20261127）：用远程还要求人在电脑前点同意，不合理——电脑前没人的时候，手机永远接管不了。
 * 桌面端闸门「超时按拒绝处理」是 reasonix 侧的设计缺口，已写交接文档；在那之前 GC 先做过渡：
 * 电脑端 30 秒内没人确认时，提供「仍然接管」——走协议里已有的强制通道（请求带 force），
 * 不弹确认框直接接管，代价是会中断电脑端正在跑的回合，所以要用户明确点一下、并说明后果。
 * 电脑端明确点了拒绝的不提供：那是一个明确的决定，手机不该绕过它。
 */
class ForceTakeoverTest {

    private val noAnswer = RuntimeException("HTTP 409 Conflict") to
        "takeover request timed out (no desktop response within 30s); the session stays under local control"
    private val rejected = RuntimeException("HTTP 409 Conflict") to
        "takeover rejected by the desktop user; this device keeps local control"

    @Test
    fun `电脑端没人确认——提供仍然接管`() {
        assertTrue(shouldOfferForceTakeover(noAnswer.first, noAnswer.second))
        assertTrue(shouldOfferForceTakeover(RuntimeException("prompt timed out"), null))
    }

    @Test
    fun `电脑端明确拒绝——不提供仍然接管`() {
        assertFalse(shouldOfferForceTakeover(rejected.first, rejected.second))
    }

    @Test
    fun `被占用、网络错误、没有异常——都不提供`() {
        assertFalse(shouldOfferForceTakeover(RuntimeException("HTTP 409 Conflict"), null))
        assertFalse(shouldOfferForceTakeover(RuntimeException("HTTP 409 Conflict"), "{\"error\":\"conflict\"}"))
        assertFalse(shouldOfferForceTakeover(SocketTimeoutException("timeout"), null))
        assertFalse(shouldOfferForceTakeover(UnknownHostException("host"), null))
        assertFalse(shouldOfferForceTakeover(IOException("connect refused"), null))
        assertFalse(shouldOfferForceTakeover(null, null))
    }

    @Test
    fun `没人确认的文案指向仍然接管并说明后果`() {
        val msg = takeoverFailureMessage(noAnswer.first, noAnswer.second)
        assertTrue("应提到仍然接管: $msg", msg.contains(FORCE_TAKEOVER_ACTION))
        assertTrue("应说明会中断电脑端的任务: $msg", msg.contains("中断"))
        assertFalse("没人在电脑前时不必再指引去点允许: $msg", msg.contains("点「允许」"))
    }

    @Test
    fun `被拒绝的文案仍指引去电脑上点允许、不提仍然接管`() {
        val msg = takeoverFailureMessage(rejected.first, rejected.second)
        assertTrue("应指引去电脑上点允许: $msg", msg.contains("允许"))
        assertFalse("被明确拒绝时不该提供绕过: $msg", msg.contains(FORCE_TAKEOVER_ACTION))
    }

    @Test
    fun `通知条上的动作文字`() {
        assertEquals("仍然接管", FORCE_TAKEOVER_ACTION)
    }

    @Test
    fun `强制接管期间的按钮文字不提等待电脑确认`() {
        val t = forceTakeoverInProgressText()
        assertTrue(t.contains("接管"))
        assertFalse("强制通道不等确认: $t", t.contains("确认") || t.contains("允许"))
    }

    @Test
    fun `只能在手机上查看的项目——接管时说明不能接管和发送`() {
        val msg = takeoverFailureMessage(
            RuntimeException("HTTP 501 Not Implemented"),
            errorBody = "{\"error\":\"virtual project supports GET /sessions, POST /resume, GET /history only\"}",
        )
        assertEquals(VIRTUAL_PROJECT_VIEW_ONLY_TEXT, msg)
        assertFalse(shouldOfferForceTakeover(RuntimeException("HTTP 501 Not Implemented"), "virtual project"))
    }

    @Test
    fun `只能在手机上查看的项目——发送时说明不能发送`() {
        val msg = sendFailureMessage(
            RuntimeException("HTTP 501: {\"error\":\"virtual project supports GET /sessions, POST /resume, GET /history only\"}"),
        )
        assertEquals("发送失败：这个项目目前只能在手机上查看，还不能在手机上发送", msg)
    }
}
