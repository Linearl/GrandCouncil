package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.repository.TakeoverPendingException
import com.grandcouncil.remote.repository.TakeoverPoll
import com.grandcouncil.remote.repository.statusHasTakeoverFields
import com.grandcouncil.remote.repository.takeoverCompletionFromHeldBy
import com.grandcouncil.remote.repository.takeoverPollDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 接管 202（电脑端已同意、正在等它让出）之后，一次轮询该怎么判（[takeoverPollDecision]）。
 *
 * 服务端的约定（internal/serve/session_takeover_pending.go）：GET /status?session=<名字> 里
 * takeoverPending=true 表示还在等；takeoverStatus="failed"（带 takeoverMessage）表示失败；
 * 两者都没有就是已完成。GC 原先拿到 202 就当已经接管——桌面端改成「超时自动允许」之后，
 * 「同意但要等手上的回合跑完」会是常态，所以这里必须按约定等到终态。
 */
class TakeoverPollTest {

    private val window = 30_000L

    @Test
    fun `还在等——继续轮询`() {
        assertEquals(TakeoverPoll.KeepWaiting, takeoverPollDecision(takeoverPending = true, failed = false, elapsedMs = 5_000, windowMs = window))
    }

    @Test
    fun `不再等待且没有失败——已完成`() {
        assertEquals(TakeoverPoll.Done, takeoverPollDecision(takeoverPending = false, failed = false, elapsedMs = 5_000, windowMs = window))
    }

    @Test
    fun `服务端报告失败——失败，原因标记为服务端报告`() {
        val d = takeoverPollDecision(takeoverPending = false, failed = true, elapsedMs = 5_000, windowMs = window)
        assertTrue(d is TakeoverPoll.Failed)
        assertEquals("serve-reported", (d as TakeoverPoll.Failed).reason)
    }

    @Test
    fun `等过了整个窗口还在等——失败而不是无限等`() {
        val d = takeoverPollDecision(takeoverPending = true, failed = false, elapsedMs = window, windowMs = window)
        assertEquals("window-elapsed", (d as TakeoverPoll.Failed).reason)
    }

    @Test
    fun `响应里没有 takeoverPending 字段——不能当成完成，先继续等，到窗口为止`() {
        // 字段缺失多半是响应没读全。当成完成会让界面显示「已在手机上使用」而服务端其实还没接管
        assertEquals(TakeoverPoll.KeepWaiting, takeoverPollDecision(takeoverPending = null, failed = false, elapsedMs = 1_000, windowMs = window))
        val d = takeoverPollDecision(takeoverPending = null, failed = false, elapsedMs = window + 1, windowMs = window)
        assertEquals("window-elapsed", (d as TakeoverPoll.Failed).reason)
    }

    @Test
    fun `两种失败的文案都说接管没有成功并给出下一步，不透出内部说明`() {
        for (reason in listOf("serve-reported", "window-elapsed")) {
            val t = takeoverFailureMessage(TakeoverPendingException(reason))
            assertTrue("应说明接管没有成功: $t", t.contains("接管没有成功"))
            assertTrue("应说明是在等电脑让出: $t", t.contains("电脑"))
            assertFalse("不该出现内部标记: $t", t.contains(reason))
        }
    }

    @Test
    fun `等电脑让出期间的提示不说还要去电脑上点允许`() {
        val t = takeoverPendingText()
        assertTrue("应说明电脑端已同意: $t", t.contains("已同意"))
        assertFalse("这一步不需要人操作: $t", t.contains("点「允许」"))
    }

    // ---- 状态接口不带轮询字段时的替代信号（20261127 真实流程实测：当前 reasonix 构建就是不带）

    @Test
    fun `状态响应里有没有轮询字段`() {
        assertFalse(statusHasTakeoverFields(null))
        assertFalse(statusHasTakeoverFields(emptyMap()))
        // 真实接口的形态：有 running 等字段，没有 takeoverPending
        assertFalse(statusHasTakeoverFields(mapOf("label" to "x", "running" to false, "used" to 0)))
        assertTrue(statusHasTakeoverFields(mapOf("takeoverPending" to true)))
        assertTrue(statusHasTakeoverFields(mapOf("takeoverPending" to false)))
        assertTrue(statusHasTakeoverFields(mapOf("takeoverStatus" to "failed")))
    }

    @Test
    fun `没有轮询字段时——会话列表显示本服务持有就是已完成`() {
        assertEquals(TakeoverPoll.Done, takeoverCompletionFromHeldBy("me"))
    }

    @Test
    fun `没有轮询字段时——会话列表显示电脑端持有就是还在等`() {
        assertEquals(TakeoverPoll.KeepWaiting, takeoverCompletionFromHeldBy("other"))
    }

    @Test
    fun `没有轮询字段时——空闲或缺失判断不了，不能当成完成`() {
        assertEquals(null, takeoverCompletionFromHeldBy(""))
        assertEquals(null, takeoverCompletionFromHeldBy("free"))
        assertEquals(null, takeoverCompletionFromHeldBy(null))
    }
}
