package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发送结果 → 状态流转（sendOutcome）的验收矩阵。
 *
 * 背景（20261127 实测抓到的 bug）：发送请求返回后，原代码是
 *   runCatching { repository.submit(...) }.onSuccess { … }.onFailure { … }
 * repository.submit 返回的是 Result——失败时返回「失败的 Result」，不抛异常，所以外层
 * runCatching 永远成功。代理回 500 时界面照样把消息显示出来并转圈「排队中」。
 *
 * 这里用「失败的 Result」直接调用，钉死：失败必须进失败分支。
 */
class SendOutcomeTest {

    private val userMsg = RemoteMessage(id = "user-1", role = Role.USER, content = "你好", timestamp = 1L)
    private val history = RemoteMessage(id = "h-0", role = Role.ASSISTANT, content = "之前的历史")
    private val before = SessionDetailUiState(loading = false, messages = listOf(history, userMsg))

    // ---- 失败的 Result：必须进失败分支（核心场景）----

    @Test
    fun `仓库返回失败时不认为已发送`() {
        val r = sendOutcome(Result.failure(RuntimeException("HTTP 500 Internal Server Error")), before, "user-1", "你好")
        assertFalse("失败的 Result 不能被当成发送成功", r.accepted)
    }

    @Test
    fun `仓库返回失败时移除乐观插入的那条消息`() {
        val r = sendOutcome(Result.failure(RuntimeException("HTTP 500")), before, "user-1", "你好")
        assertEquals(listOf(history), r.state.messages)
    }

    @Test
    fun `仓库返回失败时把文字放回输入框`() {
        val r = sendOutcome(Result.failure(RuntimeException("HTTP 500")), before, "user-1", "你好")
        assertEquals("你好", r.state.restoreInput)
    }

    @Test
    fun `仓库返回失败时给出可见的失败原因`() {
        val r = sendOutcome(Result.failure(RuntimeException("boom")), before, "user-1", "你好")
        assertTrue(r.state.actionNotice != null)
        assertTrue("应含原因: ${r.state.actionNotice}", r.state.actionNotice!!.contains("boom"))
    }

    @Test
    fun `仓库返回失败时不进入运行态 也不留流式占位`() {
        val r = sendOutcome(Result.failure(RuntimeException("HTTP 500")), before, "user-1", "你好")
        assertFalse("失败后不该转圈", r.state.running)
        assertNull("失败后不该有 assistant 占位", r.state.streaming)
    }

    @Test
    fun `409 失败显示可读错误`() {
        // tl2372: 接管模式已移除——409 不再引导接管，只显示可读的发送失败
        val r = sendOutcome(
            Result.failure(RuntimeException("HTTP 409: write authority held by remote device")),
            before, "user-1", "你好",
        )
        assertFalse(r.accepted)
        assertTrue(r.state.actionNotice!!.contains("发送失败"))
    }

    // ---- 成功的 Result：才认为已发送 ----

    @Test
    fun `仓库返回成功时认为已发送`() {
        val r = sendOutcome(Result.success(Unit), before, "user-1", "你好")
        assertTrue(r.accepted)
    }

    @Test
    fun `仓库返回成功时立即出现 assistant 占位并进入运行态`() {
        val r = sendOutcome(Result.success(Unit), before, "user-1", "你好")
        assertTrue(r.state.running)
        assertTrue("应有流式占位", r.state.streaming != null)
    }

    @Test
    fun `仓库返回成功时保留用户消息 不回填输入框`() {
        val r = sendOutcome(Result.success(Unit), before, "user-1", "你好")
        assertEquals(listOf(history, userMsg), r.state.messages)
        assertNull(r.state.restoreInput)
        assertNull(r.state.actionNotice)
    }

    @Test
    fun `仓库返回成功时清掉已随消息发出的附件`() {
        val withAttachment = before.copy(attachmentRef = "att-123")
        val r = sendOutcome(Result.success(Unit), withAttachment, "user-1", "你好")
        assertNull(r.state.attachmentRef)
    }

    // ---- 对照：证明原写法为什么错（把 Result 再包一层 runCatching 永远成功）----

    @Test
    fun `反例 失败的 Result 再包一层 runCatching 会变成成功`() {
        val inner: Result<Unit> = Result.failure(RuntimeException("HTTP 500"))
        val wrapped = runCatching { inner }
        assertTrue("这正是原 bug：包了一层之后失败被吞", wrapped.isSuccess)
        // 而 sendOutcome 直接对 Result 做 fold，不会出现这个问题
        assertFalse(sendOutcome(inner, before, "user-1", "你好").accepted)
    }

    // ---- 不变量：只移除那一条乐观消息，别的消息不动 ----

    @Test
    fun `只移除本次乐观插入的消息`() {
        val other = RemoteMessage(id = "user-0", role = Role.USER, content = "更早的一条", timestamp = 0L)
        val state = before.copy(messages = listOf(history, other, userMsg))
        val r = sendOutcome(Result.failure(RuntimeException("x")), state, "user-1", "你好")
        assertEquals(listOf(history, other), r.state.messages)
    }
}
