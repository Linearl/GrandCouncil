package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2477：思考档位切换结果判定（[effortSwitchOutcome]）。
 *
 * 根因（tl2477）：`setEffort` 只写本地 prefs，`effortCommand` 零调用——档位从未送达 serve。
 * 修复后档位必须真送达且回执 2xx 才算切换成功；失败回滚 + 可见提示。
 *
 * 破坏即红：把「失败回滚+提示」改回「静默保留新档」或把成功判成失败，任一用例红。
 */
class EffortSwitchOutcomeTest {

    @Test
    fun `回执 2xx——接受新档，零提示`() {
        val outcome = effortSwitchOutcome(code = 204, transportFailed = false)
        assertTrue("2xx 应接受新档", outcome.accept)
        assertNull("2xx 不应有失败提示：${outcome.notice}", outcome.notice)
        assertTrue(effortSwitchOutcome(code = 200, transportFailed = false).accept)
    }

    @Test
    fun `HTTP 拒绝（4xx 5xx）——回滚原档 + 可见提示，带服务端可读子串`() {
        val outcome = effortSwitchOutcome(code = 501, transportFailed = false, detail = "effort not supported")
        assertFalse("HTTP 拒绝必须回滚", outcome.accept)
        assertNotNull("HTTP 拒绝必须有提示", outcome.notice)
        assertTrue("提示应含回滚语义：${outcome.notice}", outcome.notice!!.contains("已恢复"))
        assertTrue("提示应透出服务端可读子串：${outcome.notice}", outcome.notice!!.contains("effort not supported"))
    }

    @Test
    fun `网络异常（null 回执）——回滚原档 + 可见提示，不伪装成功`() {
        val outcome = effortSwitchOutcome(code = null, transportFailed = true)
        assertFalse("网络异常必须回滚", outcome.accept)
        assertNotNull("网络异常必须有提示", outcome.notice)
        assertTrue("提示应含回滚语义：${outcome.notice}", outcome.notice!!.contains("已恢复"))
    }

    @Test
    fun `提示文案是固定口径——与 setApprovalMode 回滚提示同族，不裸抛英文异常串`() {
        val outcome = effortSwitchOutcome(code = 500, transportFailed = false)
        assertEquals("思考档位切换失败，已恢复为原来的设置", outcome.notice)
    }
}
