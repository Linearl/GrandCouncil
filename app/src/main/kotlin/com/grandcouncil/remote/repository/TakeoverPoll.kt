package com.grandcouncil.remote.repository

/**
 * 接管 202（电脑端已同意、正在等它把手上的回合让出）之后，客户端怎么跟到终态。
 *
 * 服务端的约定（reasonix `internal/serve/session_takeover_pending.go`、`serve.go` `takeoverSession`）：
 * 桌面端同意让出、但它手上的回合还没跑完时，POST /takeover-session 立刻回 202，响应体
 * {"status":"pending","session":…,"pollWindowSeconds":30}；客户端轮询 GET /status?session=<名字>：
 * takeoverPending = true 还在等；takeoverStatus = "failed"（带 takeoverMessage）是失败；两者都没有就是已完成。
 *
 * GC 原先把接口声明成不关心响应，拿到 202 就当已经接管。桌面端确认改成「超时自动允许」之后，
 * 「同意、但要等手上的回合跑完」会是常态，所以必须按约定等到终态。
 */
sealed interface TakeoverPoll {
    /** 服务端已完成接管 */
    data object Done : TakeoverPoll

    /** 电脑端已同意，但手上的回合还没让出：继续等 */
    data object KeepWaiting : TakeoverPoll

    /** 没等到：服务端报告失败（serve-reported），或等过了整个窗口（window-elapsed） */
    data class Failed(val reason: String) : TakeoverPoll
}

/**
 * 一次轮询该怎么判（纯函数，JVM 可测）。
 *
 * [takeoverPending] 为 null（响应里没有这个字段，多半是没读全）时**不能当成完成**——界面会显示
 * 「已在手机上使用」而服务端其实还没接管；先按「还在等」处理，超过窗口再按失败。
 *
 * @param failed 服务端是否报告了终态失败（takeoverStatus = "failed"）
 * @param elapsedMs 从收到 202 起已经过了多久
 * @param windowMs 等待上限（服务端给的 pollWindowSeconds 加上宽限）
 */
fun takeoverPollDecision(takeoverPending: Boolean?, failed: Boolean, elapsedMs: Long, windowMs: Long): TakeoverPoll = when {
    failed -> TakeoverPoll.Failed("serve-reported")
    takeoverPending == false -> TakeoverPoll.Done
    elapsedMs >= windowMs -> TakeoverPoll.Failed("window-elapsed")
    else -> TakeoverPoll.KeepWaiting
}

/** 接管 202 之后没能等到电脑让出；[reason] 是内部标记（见 [TakeoverPoll.Failed]），不直接给用户看 */
class TakeoverPendingException(val reason: String) : RuntimeException("takeover pending: $reason")

/**
 * 状态响应里有没有轮询字段。没有的话（见下）要用别的信号判断。
 *
 * 20261127 真实流程实测：reasonix 当前构建的 GET /status?session=<名字> 在「目标会话是本项目实例自己绑定的会话」时
 * 提前返回，不带 takeoverPending 那组字段（`internal/serve/serve.go` 的 status：ownedRuntimeStatusView 那条分支）。
 * 而手机接管前必然先切换到目标会话，所以永远命中这条分支——客户端按约定轮询永远读不到结果。
 */
fun statusHasTakeoverFields(view: Map<String, Any?>?): Boolean =
    view != null && (view.containsKey("takeoverPending") || view.containsKey("takeoverStatus"))

/**
 * 轮询字段缺失时的替代信号：会话列表（GET /sessions）里这个会话的 heldBy。
 *   "me"    = 这个项目实例代远程设备持有 → 接管已完成（实测：桌面端释放后列表里该会话变为 me）
 *   "other" = 仍被电脑端持有 → 还在等
 *   其余    = 判断不了（返回 null，由调用方按「还在等」处理）
 */
fun takeoverCompletionFromHeldBy(heldBy: String?): TakeoverPoll? = when (heldBy) {
    "me" -> TakeoverPoll.Done
    "other" -> TakeoverPoll.KeepWaiting
    else -> null
}
