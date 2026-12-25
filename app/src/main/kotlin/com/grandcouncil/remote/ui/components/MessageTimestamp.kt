package com.grandcouncil.remote.ui.components

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * tl2478：消息时间戳三档分层格式化（对齐桌面 `lib/messageTimestamp.ts` 规则）。
 *
 * 数据源已有：`RemoteMessage.timestamp: Long?`（serve 下发；SessionExporter 导出、
 * SessionDetailViewModel 合并去重都在消费）——GC 渲染缺口（本件）：消息气泡/分组头/
 * 会话列表全未渲染时间。
 *
 * 三档规则（桌面 messageTimestamp.ts 同款，GC 侧 Kotlin 复刻，勿另造口径）：
 * - 同日：`HH:mm`
 * - 跨天：`MM-DD HH:mm`
 * - 跨年：`YYYY-MM-DD HH:mm`
 *
 * null 时间：不显示（而非显示 1970/空串）——[messageTimestamp] 返回 null，UI 不渲染。
 * 纯函数，JVM 可测（破坏即红：三档规则回归/null 兜底回归即红）。
 */

private val TIME_ONLY: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
// 注意：Java DateTimeFormatter 中 DD=day-of-year、dd=day-of-month——此处必须 dd（对齐桌面 messageTimestamp.ts 的 MM-DD 语义=月-日）
private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val FULL_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 消息时间戳三档格式化。
 *
 * @param timestamp epoch 毫秒；null/0 返回 null（不渲染，不显示 1970）
 * @param nowEpochMillis 当前时间（默认系统时钟；测试可注入固定值）
 * @return 三档格式字符串，或 null（不渲染）
 */
fun messageTimestamp(
    timestamp: Long?,
    nowEpochMillis: Long = System.currentTimeMillis(),
): String? {
    // null/0（未下发或哨兵值）→ 不渲染，不显示 1970（验收 A2 破坏即红）
    if (timestamp == null || timestamp == 0L) return null
    val zone = ZoneId.systemDefault()
    val msgDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    val nowDate = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
    val msgTime = Instant.ofEpochMilli(timestamp).atZone(zone)
    return when {
        msgDate == nowDate -> msgTime.format(TIME_ONLY)  // 同日：HH:mm
        msgDate.year == nowDate.year -> msgTime.format(DATE_TIME)  // 跨天同年：MM-DD HH:mm
        else -> msgTime.format(FULL_DATE_TIME)  // 跨年：YYYY-MM-DD HH:mm
    }
}

/**
 * 会话列表行「最后消息时间」三档格式化（同 [messageTimestamp] 规则）。
 * timestamp=null 返回 null（不渲染）。
 */
fun sessionListTimestamp(
    timestamp: Long?,
    nowEpochMillis: Long = System.currentTimeMillis(),
): String? = messageTimestamp(timestamp, nowEpochMillis)
