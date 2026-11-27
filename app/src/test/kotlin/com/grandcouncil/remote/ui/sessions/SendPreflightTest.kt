package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.model.HeldBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发送前置检查（sendPreflight）的验收矩阵。
 *
 * 背景：send() 原先在函数体内有四个「提前 return」的分支（空文本 / 未持有所有权 /
 * 附件上传中 / 放行），而 UI 层在调用 send() 之前就无条件清空了输入框。结果是
 * 「附件上传中点发送」这一支的文字被静默丢弃——既没发出去，也没留在输入框。
 *
 * 把判断抽成纯函数后，每一支都显式声明输入该怎么处理（keepInput），
 * UI 据此决定是否清空输入框。本文件逐支钉死，防止回归。
 *
 * 口径：非持有态拦截时零网络请求（任务书「非持有趣谓零行为」）。
 */
class SendPreflightTest {

    // ---- 放行 ----

    @Test
    fun `持有者且有内容 放行`() {
        val r = sendPreflight("你好", HeldBy.ME, attachmentUploading = false)
        assertTrue(r is SendPreflight.Allowed)
    }

    @Test
    fun `放行时输入应被清空（已交给发送流程）`() {
        val r = sendPreflight("你好", HeldBy.ME, attachmentUploading = false)
        assertFalse(r.keepInput)
    }

    @Test
    fun `前后空白不影响放行判断`() {
        val r = sendPreflight("  你好 \n ", HeldBy.ME, attachmentUploading = false)
        assertTrue(r is SendPreflight.Allowed)
    }

    // ---- 拦截：空文本 ----

    @Test
    fun `空字符串拦截`() {
        val r = sendPreflight("", HeldBy.ME, attachmentUploading = false)
        assertTrue(r is SendPreflight.Blocked)
    }

    @Test
    fun `纯空白拦截`() {
        assertTrue(sendPreflight("   \n\t ", HeldBy.ME, attachmentUploading = false) is SendPreflight.Blocked)
    }

    @Test
    fun `空文本属于无需操作 静默拦截不给提示`() {
        val r = sendPreflight("", HeldBy.ME, attachmentUploading = false) as SendPreflight.Blocked
        assertTrue(r.silent)
    }

    // ---- 拦截：未持有所有权（三态逐一钉，防漏组合）----

    @Test
    fun `未持有 OTHER 拦截并保留输入`() {
        val r = sendPreflight("你好", HeldBy.OTHER, attachmentUploading = false) as SendPreflight.Blocked
        assertTrue(r.keepInput)
        assertFalse(r.silent)
        assertTrue(r.reason.contains("接管"))
    }

    @Test
    fun `空闲 FREE 拦截并保留输入`() {
        val r = sendPreflight("你好", HeldBy.FREE, attachmentUploading = false) as SendPreflight.Blocked
        assertTrue(r.keepInput)
        assertFalse(r.silent)
    }

    @Test
    fun `未知 null 拦截并保留输入`() {
        val r = sendPreflight("你好", null, attachmentUploading = false) as SendPreflight.Blocked
        assertTrue(r.keepInput)
    }

    // ---- 拦截：附件上传中 ----

    @Test
    fun `附件上传中拦截并保留输入`() {
        val r = sendPreflight("你好", HeldBy.ME, attachmentUploading = true) as SendPreflight.Blocked
        assertTrue("上传中被拦截时文字必须留在输入框", r.keepInput)
        assertFalse(r.silent)
        assertTrue("提示要让用户知道是在等上传", r.reason.contains("上传"))
    }

    // ---- 组合态：两个拦截条件同时成立时，所有权优先 ----
    // 理由：先解决所有权；上传是自己会结束的临时状态。

    @Test
    fun `未持有且上传中 所有权提示优先`() {
        val r = sendPreflight("你好", HeldBy.FREE, attachmentUploading = true) as SendPreflight.Blocked
        assertTrue(r.reason.contains("接管"))
    }

    @Test
    fun `未持有且上传中 同样保留输入`() {
        val r = sendPreflight("你好", HeldBy.FREE, attachmentUploading = true) as SendPreflight.Blocked
        assertTrue(r.keepInput)
    }

    // ---- 拦截的共同性质：一律保留输入 ----

    @Test
    fun `除空文本外 任何拦截都保留输入`() {
        val cases = listOf(
            HeldBy.OTHER to false, HeldBy.FREE to false, null to false,
            HeldBy.ME to true, HeldBy.OTHER to true,
        )
        for ((held, uploading) in cases) {
            val r = sendPreflight("你好", held, uploading)
            assertTrue("held=$held uploading=$uploading 应拦截", r is SendPreflight.Blocked)
            assertTrue("held=$held uploading=$uploading 应保留输入", r.keepInput)
        }
    }
}

/**
 * 「当前是否持有」的判定（isHeldLocally）——20261127 实测的接管缺陷的修复点。
 *
 * 实测：接管请求返回 204（电脑前的人点了允许）后，手机界面毫无变化，输入框仍禁用。
 * 原因是界面和发送检查读的都是进页面那一刻的会话快照。这里钉死：页面内成功获取后即视为持有。
 */
class HeldLocallyTest {

    // ---- 没操作过：看快照 ----

    @Test
    fun `没操作过 快照为 ME 则持有`() {
        assertTrue(isHeldLocally(HeldBy.ME, acquiredHere = false, releasedHere = false))
    }

    @Test
    fun `没操作过 快照为 FREE 则不持有`() {
        assertFalse(isHeldLocally(HeldBy.FREE, acquiredHere = false, releasedHere = false))
    }

    @Test
    fun `没操作过 快照为 OTHER 则不持有`() {
        assertFalse(isHeldLocally(HeldBy.OTHER, acquiredHere = false, releasedHere = false))
    }

    @Test
    fun `没操作过 快照为 null（草稿）则不持有`() {
        assertFalse(isHeldLocally(null, acquiredHere = false, releasedHere = false))
    }

    // ---- 页面内成功获取：持有（核心场景）----

    @Test
    fun `空闲会话 页面内获取成功后 持有`() {
        assertTrue(isHeldLocally(HeldBy.FREE, acquiredHere = true, releasedHere = false))
    }

    @Test
    fun `桌面占用的会话 页面内获取成功后 持有`() {
        assertTrue(isHeldLocally(HeldBy.OTHER, acquiredHere = true, releasedHere = false))
    }

    // ---- 页面内成功释放：不持有 ----

    @Test
    fun `快照为 ME 页面内释放后 不持有`() {
        assertFalse(isHeldLocally(HeldBy.ME, acquiredHere = false, releasedHere = true))
    }

    @Test
    fun `先获取后又释放 以释放为准`() {
        assertFalse(isHeldLocally(HeldBy.FREE, acquiredHere = true, releasedHere = true))
    }

    // ---- 与发送门的衔接：持有则放行 ----

    @Test
    fun `页面内获取成功后 发送不再被所有权拦截`() {
        val held = isHeldLocally(HeldBy.FREE, acquiredHere = true, releasedHere = false)
        assertTrue(canSendBySnapshot(if (held) HeldBy.ME else HeldBy.FREE))
    }
}
