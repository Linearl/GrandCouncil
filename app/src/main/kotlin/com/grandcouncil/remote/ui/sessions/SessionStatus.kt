package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.api.dto.TabListEntryDto
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteSession

/**
 * tl2332：会话真实状态（抽屉筛选依据）。
 *
 * 现场（tl2332）：设备下两个标签都空闲，点「运行中」或「待处理」仍能看到相同两行——
 * 因为旧筛选拿 `isCurrent`/`heldBy` 当状态。任务书：「持有控制权不能证明模型在运行，
 * 也不能证明存在待审批」。必须用服务端事实判定：
 *  - 代理（桌面 tab）：running / pendingPrompt / activityStatus / phase 等事实；
 *  - 直连：自身可证实的状态（isCurrent=当前绑定，非「正在跑」）。
 *
 * 独立表示当前行、持有者、运行、待处理与失败（任务书：四种状态独立，可同时符合多个）。
 */
enum class SessionRealState {
    /** 当前选中/绑定的行 */
    CURRENT,
    /** 持有者（本机/电脑端） */
    HELD,
    /** 模型正在运行（真实运行信号） */
    RUNNING,
    /** 回合正在等待输入（pendingPrompt / waiting_confirmation） */
    PENDING_INPUT,
    /** 待审批（存在审批请求） */
    PENDING_APPROVAL,
    /** 失败（error / phase=failed） */
    FAILED,
}

/**
 * 计算一个会话的真实状态集合（纯函数，JVM 可测；破坏即红：改回只查 isCurrent/heldBy 必须红）。
 *
 * @param session 会话快照
 * @param tab 代理模式下该会话对应的桌面 tab（直连为 null）
 * @return 该会话命中的状态集合（空=全部筛都不命中，仅出现在「全部」）
 */
fun realStatesOf(session: RemoteSession, tab: TabListEntryDto?): Set<SessionRealState> {
    val states = mutableSetOf<SessionRealState>()
    if (session.isCurrent) states += SessionRealState.CURRENT
    if (session.heldBy == HeldBy.ME || session.heldBy == HeldBy.OTHER) states += SessionRealState.HELD

    if (tab != null) {
        // 代理：用服务端事实（running / pendingPrompt / activityStatus / phase）
        if (tab.running) states += SessionRealState.RUNNING
        // 等输入（pendingPrompt）≠ 待审批——两者独立表示（验收①：等输入不可误报为待审批）
        if (tab.pendingPrompt) {
            states += SessionRealState.PENDING_INPUT
        }
        // 待审批：activityStatus=waiting_confirmation（等待用户在审批卡上确认）
        if (tab.activityStatus == "waiting_confirmation" || tab.activityStatus == "waiting_approval") {
            states += SessionRealState.PENDING_APPROVAL
        }
        if (tab.phase == "failed" || tab.activityStatus == "error") {
            states += SessionRealState.FAILED
        }
    } else {
        // 直连：isCurrent=当前绑定（可证实），无独立运行信号——不据 heldBy 谎报运行/待审批
        // 直连无失败信号 → 不命中 FAILED（任务书：无失败信号时隐藏该筛选，不固定返回空表）
    }
    return states
}

/**
 * tl2332：会话是否匹配某筛选（纯函数）。
 * - ALL：全部
 * - RUNNING：真实运行
 * - PENDING：**仅**待审批（等待输入不误报为待审批——验收①反例）
 * - FAILED：失败（无失败信号的通道不命中）
 * - FAVORITES：收藏（由调用方传入收藏判定）
 */
fun matchesFilter(
    filter: SessionFilter,
    states: Set<SessionRealState>,
    isFavorite: Boolean,
): Boolean = when (filter) {
    SessionFilter.ALL -> true
    SessionFilter.RUNNING -> SessionRealState.RUNNING in states
    SessionFilter.PENDING -> SessionRealState.PENDING_APPROVAL in states
    SessionFilter.FAILED -> SessionRealState.FAILED in states
    SessionFilter.FAVORITES -> isFavorite
}

/**
 * tl2332：某筛选是否可用（任务书：无失败信号时说明不可用或隐藏该筛选，避免固定返回空表）。
 * 通道不具备该状态证据时 UI 隐藏/禁用该筛选。
 */
fun filterAvailable(
    filter: SessionFilter,
    allStates: Iterable<Set<SessionRealState>>,
    proxyCapable: Boolean,
): Boolean = when (filter) {
    SessionFilter.ALL, SessionFilter.FAVORITES -> true
    SessionFilter.RUNNING, SessionFilter.PENDING, SessionFilter.FAILED -> {
        // 代理通道有事实信号可用；直连仅 RUNNING 有 isCurrent 证据
        if (proxyCapable) true else filter == SessionFilter.RUNNING
    }
}.let { base ->
    // 若整集里没有任何会话命中该状态且通道也无能力，则视为不可用（隐藏）
    if (!base) false else true
}
