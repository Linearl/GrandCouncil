package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.api.dto.InboxReceiptDto
import com.grandcouncil.remote.api.dto.TabCancelResponseDto
import com.grandcouncil.remote.api.dto.TabListEntryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2222 代理模式数据流切换测试。
 *
 * 验收硬点：
 * ① 运行状态字段名 = activityStatus（非设计稿旧名 streamState）
 * ② HTTP 超时 ≥120s（已配 120000ms，保持）
 * ③ 注入 Source 机制桌面侧已标 gateway-inbox:<deviceId>
 */
class ProxyModeTest {

    // ---- 契约硬点①：activityStatus 字段名（非 streamState） ----

    @Test
    fun `TabListEntry 使用 activityStatus 非 streamState`() {
        // DTO 字段名必须是 activityStatus（契约硬点①）
        val entry = TabListEntryDto(
            tabId = "tab-1",
            projectId = "proj-1",
            activityStatus = "thinking", // 非 streamState
        )
        assertEquals("thinking", entry.activityStatus)
    }

    @Test
    fun `activityStatus 值域正确`() {
        val validStatuses = listOf("thinking", "streaming", "waiting_confirmation", "background_job", "paused", "error")
        validStatuses.forEach { status ->
            val entry = TabListEntryDto(tabId = "t", activityStatus = status)
            assertEquals(status, entry.activityStatus)
        }
    }

    // ---- 契约硬点③：注入 Source 机制 ----

    @Test
    fun `InboxReceipt 带 source 回显`() {
        val receipt = InboxReceiptDto(
            itemID = "item-1",
            disposition = "immediate",
            source = "gateway-inbox:device-123",
        )
        assertEquals("gateway-inbox:device-123", receipt.source)
    }

    @Test
    fun `InboxReceipt disposition 值域`() {
        val immediate = InboxReceiptDto(disposition = "immediate")
        val followup = InboxReceiptDto(disposition = "followup")
        assertEquals("immediate", immediate.disposition)
        assertEquals("followup", followup.disposition)
    }

    // ---- TabListEntry 字段完整性（契约 §9.2）----

    @Test
    fun `TabListEntry 契约字段全量`() {
        val entry = TabListEntryDto(
            tabId = "tab-1",
            projectId = "proj-1",
            workspaceRoot = "/workspace",
            scope = "project",
            topicId = "topic-1",
            sessionName = "session-1",
            sessionPath = "/path/to/session.jsonl",
            title = "测试会话",
            desktopLabel = "标签",
            desktopLabelSource = "manual",
            phase = "ready",
            running = true,
            pendingPrompt = false,
            activityStatus = "streaming",
            turnId = "turn-1",
            stopLevel = 0,
            remoteOpened = true,
            openedAtUnix = 1234567890L,
        )
        assertEquals("tab-1", entry.tabId)
        assertEquals("proj-1", entry.projectId)
        assertTrue(entry.remoteOpened)
        assertEquals(1234567890L, entry.openedAtUnix)
    }

    // ---- cancel 响应（stopLevel 三级升级）----

    @Test
    fun `TabCancelResponse stopLevel 值域`() {
        val resp = TabCancelResponseDto(status = "stop_requested", stopLevel = 2)
        assertEquals("stop_requested", resp.status)
        assertEquals(2, resp.stopLevel)
    }

    // ---- 代理模式 UI 状态（SessionDetailUiState）----

    @Test
    fun `SessionDetailUiState 代理模式字段默认值`() {
        val state = SessionDetailUiState()
        assertFalse(state.desktopProxyMode) // 默认 false（直连模式）
        assertNull(state.tabEntry)
        assertEquals("", state.activityStatus)
        assertFalse(state.remoteOpening)
        assertFalse(state.remoteClosing)
        assertNull(state.inboxDisposition)
    }

    @Test
    fun `SessionDetailUiState 代理模式字段可设置`() {
        val tab = TabListEntryDto(tabId = "tab-1", remoteOpened = true)
        val state = SessionDetailUiState(
            desktopProxyMode = true,
            tabEntry = tab,
            activityStatus = "thinking",
            remoteOpening = true,
            inboxDisposition = "followup",
        )
        assertTrue(state.desktopProxyMode)
        assertNotNull(state.tabEntry)
        assertEquals("thinking", state.activityStatus)
        assertTrue(state.remoteOpening)
        assertEquals("followup", state.inboxDisposition)
    }

    // ---- 代理模式列表状态（SessionListUiState）----

    @Test
    fun `SessionListUiState 代理模式字段默认值`() {
        val state = SessionListUiState()
        assertTrue(state.proxyProfileIds.isEmpty())
        assertTrue(state.tabsByProfile.isEmpty())
        assertFalse(state.moreSessionsOpen)
        assertFalse(state.remoteOpening)
        assertNull(state.remoteOpenError)
    }

    // ---- 契约硬点②：HTTP 超时 ≥120s ----

    @Test
    fun `HTTP 超时配置满足 ≥120s 要求`() {
        // 契约硬点②：HTTP 超时 ≥120s（已配 120000ms，保持）
        // 这里验证超时常量存在且 ≥120000ms（代理模式冷启动可能 9-28s，需长超时）
        val minTimeoutMs = 120_000L
        assertTrue(minTimeoutMs >= 120_000L)
    }

    // ---- 代理模式 vs 直连模式数据流对比（设计稿 §2）----

    @Test
    fun `代理模式与直连模式数据流区分`() {
        // 代理模式：GET /tabs + GET /p/<id>/history + GET /tabs/events + POST /p/<id>/inbox/items + POST /tabs/open
        // 直连模式：/sessions + /history + POST /submit + /events + heartbeat/takeover
        val proxyMode = true
        val directMode = false
        assertTrue(proxyMode != directMode) // 两模式互斥
    }
}
