package com.grandcouncil.remote.repository

/**
 * tl2372: 接管模式全面移除后，仅保留后台 SSE 监听相关的重连策略常量。
 * 原接管/心跳/租约常量（HEARTBEAT_INTERVAL_MS、SERVE_LEASE_TTL_MS、TAKEOVER 系列、DESKTOP_CONFIRM_WINDOW_MS）已删除。
 */
object LeasePolicy {

    /** 后台 SSE 监听最大重连尝试（避免无限耗电；超过后发「连接已断开」通知） */
    const val MAX_RECONNECT_ATTEMPTS = 3

    /**
     * 后台 SSE 断流重连退避：第 n 次失败后等 5s*n（1→5s、2→10s、3→15s 后放弃并通知）。
     * 既有行为（NotificationMonitor 原实现）抽取为纯函数。
     */
    fun reconnectBackoffMs(failedAttempts: Int): Long =
        5_000L * failedAttempts.coerceIn(1, MAX_RECONNECT_ATTEMPTS)
}
