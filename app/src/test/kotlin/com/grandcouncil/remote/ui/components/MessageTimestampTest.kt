package com.grandcouncil.remote.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * tl2478：消息时间戳三档格式化（[messageTimestamp]）。
 *
 * 数据源已有 RemoteMessage.timestamp(Long?) 下发，GC 渲染缺口——气泡/分组/会话列表
 * 全未渲染。对齐桌面 `lib/messageTimestamp.ts` 三档规则：同日 HH:mm / 跨天 MM-DD HH:mm /
 * 跨年 YYYY-MM-DD HH:mm。
 *
 * 破坏即红（A2）：null 时间渲染成 1970/空串 → 本文件红；三档规则回归 → 本文件红。
 */
class MessageTimestampTest {

    private val zone = ZoneId.systemDefault()

    /** 固定「今天」= 2026-12-25 10:30:00 本地时间 */
    private fun todayAt(hour: Int, minute: Int): Long =
        LocalDate.of(2026, 12, 25).atTime(hour, minute)
            .atZone(zone).toInstant().toEpochMilli()

    private val now = todayAt(10, 30)

    // ---- A1 气泡带三档时间（同日/跨天/跨年三组 fixture）----

    @Test
    fun `A1 同日——HH mm 格式`() {
        val ts = todayAt(9, 15)
        assertEquals("09:15", messageTimestamp(ts, now))
    }

    @Test
    fun `A1 跨天同年——MM-DD HH mm 格式`() {
        val ts = LocalDate.of(2026, 12, 20).atTime(14, 30)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals("12-20 14:30", messageTimestamp(ts, now))
    }

    @Test
    fun `A1 跨年——YYYY-MM-DD HH mm 格式`() {
        val ts = LocalDate.of(2025, 6, 15).atTime(8, 5)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals("2025-06-15 08:05", messageTimestamp(ts, now))
    }

    // ---- A2 null 时间不渲染不崩（破坏即红）----

    @Test
    fun `A2 null 时间——返回 null 不渲染（不显示 1970 空串）`() {
        assertNull("null 时间应不渲染", messageTimestamp(null, now))
    }

    @Test
    fun `A2 0 哨兵值——返回 null 不渲染`() {
        assertNull("0 应不渲染", messageTimestamp(0L, now))
    }

    // ---- A3 会话列表最后消息时间在位（同三档规则）----

    @Test
    fun `A3 会话列表时间——同三档规则`() {
        assertEquals("09:15", sessionListTimestamp(todayAt(9, 15), now))
        assertNull("null 不渲染", sessionListTimestamp(null, now))
    }

    // ---- A4 与桌面分档规则一致性（对照 messageTimestamp.ts 注释）----

    @Test
    fun `A4 边界——昨天跨天走 MM-DD HH mm（非 HH mm）`() {
        val ts = LocalDate.of(2026, 12, 24).atTime(23, 59)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals("12-24 23:59", messageTimestamp(ts, now))
    }

    @Test
    fun `A4 边界——跨年 1 月 1 日走 YYYY-MM-DD（非 MM-DD）`() {
        val ts = LocalDate.of(2025, 1, 1).atTime(0, 0)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals("2025-01-01 00:00", messageTimestamp(ts, now))
    }

    @Test
    fun `A4 边界——同年 12 月 31 日对次年 1 月 1 日视作跨年`() {
        val newYear = LocalDate.of(2027, 1, 1).atTime(0, 0)
            .atZone(zone).toInstant().toEpochMilli()
        val ts = LocalDate.of(2026, 12, 31).atTime(23, 0)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals("2026-12-31 23:00", messageTimestamp(ts, newYear))
    }
}
