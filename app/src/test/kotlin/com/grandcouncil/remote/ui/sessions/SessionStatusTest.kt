package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.api.dto.TabListEntryDto
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2332 会话抽屉按真实状态筛选（服务端事实，不再拿 isCurrent/heldBy 当状态）。
 *
 * 验收①：两个空闲标签全部=2，运行中=0，待处理=0；注入运行/等待输入/待审批后运行中=1、待审批=1；
 *         等输入不可误报为待审批；清除事件后回到 0。
 * 反例（验收④）：把筛选改回检查 isCurrent 或 heldBy 必须失败。
 */
class SessionStatusTest {

    private fun session(
        isCurrent: Boolean = false,
        heldBy: HeldBy = HeldBy.FREE,
    ) = RemoteSession(
        id = "s1",
        title = "t",
        turns = 0,
        isCurrent = isCurrent,
        heldBy = heldBy,
        agent = AgentType.REASONIX,
        path = "/p/s1.jsonl",
    )

    private fun tab(
        running: Boolean = false,
        pendingPrompt: Boolean = false,
        activityStatus: String = "",
        phase: String = "ready",
    ) = TabListEntryDto(
        tabId = "tab-1",
        sessionName = "s1",
        running = running,
        pendingPrompt = pendingPrompt,
        activityStatus = activityStatus,
        phase = phase,
    )

    @Test
    fun `空闲标签运行中与待处理均为 0`() {
        val s = session(isCurrent = true, heldBy = HeldBy.ME) // 当前且本人持有
        val t = tab() // 空闲
        val states = realStatesOf(s, t)
        assertFalse(matchesFilter(SessionFilter.RUNNING, states, false))
        assertFalse(matchesFilter(SessionFilter.PENDING, states, false))
        assertTrue(matchesFilter(SessionFilter.ALL, states, false))
    }

    @Test
    fun `注入运行后运行中为 1`() {
        val states = realStatesOf(session(), tab(running = true))
        assertTrue(matchesFilter(SessionFilter.RUNNING, states, false))
    }

    @Test
    fun `注入待审批后待审批为 1`() {
        val states = realStatesOf(session(), tab(activityStatus = "waiting_confirmation"))
        assertTrue(matchesFilter(SessionFilter.PENDING, states, false))
    }

    @Test
    fun `等输入不误报为待审批`() {
        // pendingPrompt=真（等待输入）→ 只命中 PENDING_INPUT，不命中 PENDING_APPROVAL
        val states = realStatesOf(session(), tab(pendingPrompt = true))
        assertFalse(matchesFilter(SessionFilter.PENDING, states, false))
        assertTrue(SessionRealState.PENDING_INPUT in states)
        assertFalse(SessionRealState.PENDING_APPROVAL in states)
    }

    @Test
    fun `失败状态命中失败筛选`() {
        val states = realStatesOf(session(), tab(phase = "failed"))
        assertTrue(matchesFilter(SessionFilter.FAILED, states, false))
    }

    @Test
    fun `反例-仅按 isCurrent 判运行必失败`() {
        // isCurrent=true 但标签空闲（不运行）→ 不得命中 RUNNING
        val states = realStatesOf(session(isCurrent = true), tab())
        assertFalse(
            "运行中筛选不得退化成 isCurrent（反例：改回 isCurrent 必须红）",
            matchesFilter(SessionFilter.RUNNING, states, false),
        )
    }

    @Test
    fun `反例-仅按 heldBy 判待处理必失败`() {
        // heldBy=ME 但标签空闲（无待审批）→ 不得命中 PENDING
        val states = realStatesOf(session(heldBy = HeldBy.ME), tab())
        assertFalse(
            "待审批筛选不得退化成 heldBy（反例：改回 heldBy 必须红）",
            matchesFilter(SessionFilter.PENDING, states, false),
        )
    }

    @Test
    fun `收藏筛选独立于状态`() {
        assertTrue(matchesFilter(SessionFilter.FAVORITES, emptySet(), isFavorite = true))
        assertFalse(matchesFilter(SessionFilter.FAVORITES, emptySet(), isFavorite = false))
    }

    @Test
    fun `同一行可同时符合多个状态`() {
        val states = realStatesOf(session(), tab(running = true, activityStatus = "waiting_confirmation"))
        assertTrue(matchesFilter(SessionFilter.RUNNING, states, false))
        assertTrue(matchesFilter(SessionFilter.PENDING, states, false))
    }
}
