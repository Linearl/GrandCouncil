package com.grandcouncil.remote.repository

/**
 * 任务 702 A②：设备租约（接管链）心跳策略——客户端侧全部时序常量与推导集中此处，
 * 可 JVM 单测。serve 端语义（task 36 Phase 2）：按 device_id 分组，
 * 90s 无心跳自动释放整个设备租约；客户端 onStop→onCleared 主动 release 提前让位。
 *
 * 「锁屏/切后台接管链不断」的行为矩阵（详见交付报告）：
 * - 切后台（进程存活）：ViewModel 未销毁 → 15s 心跳协程继续 → 接管链不断（受 Doze 影响可能延迟，90s TTL 内容忍）
 * - 切后台（进程被 ROM 杀）：心跳停止 → serve 端 90s 后自动释放 → 桌面端恢复可写（降级路径，非断链事故）
 * - 离开会话详情页 / App 退出：onCleared → releaseOwnership + releaseDeviceLease → 桌面端立即恢复可写
 */
object LeasePolicy {

    /**
     * 心跳间隔：30s（20261214 用户拍板优化——serve 端 90s TTL 容 3 次丢失，
     * 30s 绰绰有余；请求减半）。原 15s（task 36 Phase 2 从 30s 收紧）。
     */
    const val HEARTBEAT_INTERVAL_MS = 30_000L

    /** serve 端租约 TTL：90s 无心跳即释放整个设备租约（客户端只读此值做推导，不修改 serve 行为） */
    const val SERVE_LEASE_TTL_MS = 90_000L

    /** 后台 SSE 监听最大重连尝试（避免无限耗电；超过后发「连接已断开」通知） */
    const val MAX_RECONNECT_ATTEMPTS = 3

    /**
     * 桌面端的接管提示否决窗口（tl1854 R3）：桌面上弹的是「通知 + 拒绝按钮」，无人应答
     * 超时后**自动允许**接管（不再回 409）——窗口只是给电脑前的人一个阻止的机会。
     * 数值对齐 reasonix 的 agent.SessionTakeoverVetoWindow（10s）——桌面端改了这里要跟。
     * 实测依据（20261128，包121 交接文档）：否决窗口独立常量、超时分支走允许。
     */
    const val DESKTOP_CONFIRM_WINDOW_MS = 10_000L

    /**
     * 接管请求的最小超时。
     *
     * 原先接管请求直接用连接配置的 timeoutMs（编辑器默认 10s、向导创建的 20s，20261216 起
     * 编辑器默认值统一为 20s），比桌面端的
     * 30 秒确认窗口短——电脑前的人还没来得及点「允许」，手机这边已经超时放弃了。
     * 接管是「等另一个人做决定」的请求，必须给足窗口再加网络余量。
     */
    const val TAKEOVER_MIN_TIMEOUT_MS = 40_000L

    /** 接管请求实际使用的超时：连接配置与 [TAKEOVER_MIN_TIMEOUT_MS] 取较大者（用户配得更长时不缩短） */
    fun takeoverTimeoutMs(connectionTimeoutMs: Long): Long =
        maxOf(connectionTimeoutMs, TAKEOVER_MIN_TIMEOUT_MS)

    /**
     * 接管 202（电脑端已同意、正在等它把手上的回合让出）之后轮询的节奏与宽限。
     * 服务端在响应头里建议 Retry-After: 5，这里取 2 秒让界面更跟手；
     * 等待上限 = 服务端在 202 响应体里给的 pollWindowSeconds + [TAKEOVER_POLL_GRACE_MS]，超过就按失败处理，不无限等。
     */
    const val TAKEOVER_POLL_INTERVAL_MS = 2_000L
    const val TAKEOVER_POLL_GRACE_MS = 10_000L

    /** 测试用：把轮询间隔和宽限调短，免得单测为了等几次轮询睡好几秒。生产代码不要改它们 */
    @JvmField
    internal var takeoverPollIntervalMsForTest: Long = TAKEOVER_POLL_INTERVAL_MS

    @JvmField
    internal var takeoverPollGraceMsForTest: Long = TAKEOVER_POLL_GRACE_MS

    /**
     * 不变式：接管超时必须盖过桌面端确认窗口并至少留 5 秒余量，否则手机永远等不到「允许」。
     * 违反即返回 false（单测锁定，防止后续调参把接管链调坏）。
     */
    fun isTakeoverTimeoutSafe(
        timeoutMs: Long = TAKEOVER_MIN_TIMEOUT_MS,
        windowMs: Long = DESKTOP_CONFIRM_WINDOW_MS,
    ): Boolean = timeoutMs >= windowMs + 5_000L

    /**
     * 不变式：心跳间隔必须 ≤ TTL 的 1/3——
     * 拍板 A（20261214，tl2227 优化点 3）：90s TTL 容 3 次丢失，30s 绰绰有余。
     * 超过 1/3（如 40s）则连续丢拍会在 TTL 内误触发 serve 端释放。
     * 违反即返回 false（单测锁定，防止后续调参调坏接管链）。
     */
    fun isIntervalSafe(intervalMs: Long = HEARTBEAT_INTERVAL_MS, ttlMs: Long = SERVE_LEASE_TTL_MS): Boolean =
        intervalMs in 1..(ttlMs / 3)

    /** TTL 内最多容忍的丢拍数（推导值：90s / 30s = 3 拍，拍板 A） */
    fun maxMissedBeats(intervalMs: Long = HEARTBEAT_INTERVAL_MS, ttlMs: Long = SERVE_LEASE_TTL_MS): Int =
        if (intervalMs <= 0) 0 else (ttlMs / intervalMs).toInt()

    /**
     * 后台 SSE 断流重连退避：第 n 次失败后等 5s*n（1→5s、2→10s、3→15s 后放弃并通知）。
     * 既有行为（NotificationMonitor 原实现）抽取为纯函数。
     */
    fun reconnectBackoffMs(failedAttempts: Int): Long =
        5_000L * failedAttempts.coerceIn(1, MAX_RECONNECT_ATTEMPTS)
}
