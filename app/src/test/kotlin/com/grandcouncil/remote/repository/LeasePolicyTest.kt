package com.grandcouncil.remote.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 任务 702 A②：设备租约心跳策略单测（纯 JVM）。
 * 锁定「锁屏/切后台接管链不断」依赖的时序不变式——调参前先看这里会不会红。
 */
class LeasePolicyTest {

    @Test
    fun `默认心跳间隔为30秒且对serve90秒TTL安全`() {
        assertEquals(30_000L, LeasePolicy.HEARTBEAT_INTERVAL_MS) // 拍板 A（dbe3abe 20261214）
        assertEquals(90_000L, LeasePolicy.SERVE_LEASE_TTL_MS)
        assertTrue(LeasePolicy.isIntervalSafe())
    }

    @Test
    fun `心跳间隔超过TTL三分之一判为不安全（连续丢拍会误释放）`() {
        assertFalse(LeasePolicy.isIntervalSafe(intervalMs = 40_000L)) // 超过 90s/3=30s
        assertFalse(LeasePolicy.isIntervalSafe(intervalMs = 90_000L))
        assertFalse(LeasePolicy.isIntervalSafe(intervalMs = 0L))
        assertFalse(LeasePolicy.isIntervalSafe(intervalMs = -1L))
    }

    @Test
    fun `TTL内最多容忍3拍丢失`() {
        assertEquals(3, LeasePolicy.maxMissedBeats())
        assertEquals(3, LeasePolicy.maxMissedBeats(intervalMs = 30_000L))
        assertEquals(0, LeasePolicy.maxMissedBeats(intervalMs = 0L))
    }

    @Test
    fun `后台监听重连退避为5秒乘尝试次数`() {
        assertEquals(5_000L, LeasePolicy.reconnectBackoffMs(1))
        assertEquals(10_000L, LeasePolicy.reconnectBackoffMs(2))
        assertEquals(15_000L, LeasePolicy.reconnectBackoffMs(3))
    }

    @Test
    fun `重连退避对越界输入收敛到合法区间`() {
        assertEquals(5_000L, LeasePolicy.reconnectBackoffMs(0)) // 防御：0 次失败不该出现，按 1 处理
        assertEquals(15_000L, LeasePolicy.reconnectBackoffMs(10)) // 超上限封顶
    }

    @Test
    fun `最大重连尝试为3次（与后台监听既有行为一致）`() {
        assertEquals(3, LeasePolicy.MAX_RECONNECT_ATTEMPTS)
    }

    // ---- 接管请求超时 vs 桌面端确认窗口（20261127 实测的跨端不匹配）----
    // 桌面端收到接管请求后弹窗请用户确认，等 30 秒；连接配置的超时只有 10~20 秒，
    // GC 会先放弃——用户永远等不到电脑上的「允许」。这里钉死：接管超时必须盖过确认窗口。

    @Test
    fun `桌面端否决窗口为10秒（tl1854 R3：超时=自动允许）`() {
        assertEquals(10_000L, LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS)
    }

    @Test
    fun `接管请求超时覆盖桌面端确认窗口并留余量`() {
        assertTrue(LeasePolicy.isTakeoverTimeoutSafe())
        assertTrue("至少留 5 秒网络余量", LeasePolicy.TAKEOVER_MIN_TIMEOUT_MS >= LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS + 5_000L)
    }

    @Test
    fun `接管超时短于否决窗口加余量判为不安全（10s 窗口）`() {
        // 否决窗口 10s + 5s 余量 = 15s 为安全下限；低于它手机会比桌面先放弃
        assertFalse(LeasePolicy.isTakeoverTimeoutSafe(timeoutMs = 10_000L))
        assertFalse(LeasePolicy.isTakeoverTimeoutSafe(timeoutMs = 14_000L))
        assertFalse(LeasePolicy.isTakeoverTimeoutSafe(timeoutMs = 14_999L))
    }

    @Test
    fun `接管有效超时取连接配置与专属下限的较大者`() {
        // 连接默认 10 秒（编辑器）/ 20 秒（向导）→ 抬到下限
        assertEquals(LeasePolicy.TAKEOVER_MIN_TIMEOUT_MS, LeasePolicy.takeoverTimeoutMs(10_000L))
        assertEquals(LeasePolicy.TAKEOVER_MIN_TIMEOUT_MS, LeasePolicy.takeoverTimeoutMs(20_000L))
        // 用户自己配得更长 → 尊重用户配置，不缩短
        assertEquals(60_000L, LeasePolicy.takeoverTimeoutMs(60_000L))
        // 非法值（0 / 负数）→ 也抬到下限，不产生非法超时
        assertEquals(LeasePolicy.TAKEOVER_MIN_TIMEOUT_MS, LeasePolicy.takeoverTimeoutMs(0L))
        assertEquals(LeasePolicy.TAKEOVER_MIN_TIMEOUT_MS, LeasePolicy.takeoverTimeoutMs(-5L))
    }
}
