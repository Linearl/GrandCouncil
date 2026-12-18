package com.grandcouncil.remote.api

import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * tl2327：根级端点 URL 必须用网关**根** base。
 *
 * 根因：tabsEventsUrl 原先用 normalizedBaseUrl()（带 /p/<projectId>/ 前缀），
 * 拼出 GET /p/<projectId>/tabs/events，网关不代理该路径返 501（15s 重连循环）。
 * /tabs、/tabs/open、/tabs/events、/tabs/<id>/<action> 都挂在网关根上，必须用根 base。
 *
 * 破坏即红对偶：本文件用例在旧 tabsEventsUrl（用 normalizedBaseUrl）下必红——
 * projectId 非空时会产出带 /p/<projectId>/ 前缀的 URL。
 */
class SseClientUrlTest {

    private fun profile(
        baseUrl: String,
        projectId: String? = null,
        authMode: AuthMode = AuthMode.NONE,
        token: String = "",
    ) = ConnectionProfile(
        id = ConnectionProfile.newId(),
        name = "test",
        baseUrl = baseUrl,
        projectId = projectId,
        authMode = authMode,
        token = token,
    )

    // ---- tl2327：/tabs/events 用根 base，不带 /p/<projectId>/ 前缀 ----

    @Test
    fun `tabsEventsUrl——无 projectId 用根 base`() {
        val url = SseClient.tabsEventsUrl(profile("http://10.0.2.2:18789"))
        assertEquals("http://10.0.2.2:18789/tabs/events", url)
    }

    @Test
    fun `tabsEventsUrl——有 projectId 仍用根 base 去掉 p 前缀`() {
        // 破坏即红：旧实现产出 http://host/p/global/tabs/events（→501）
        val url = SseClient.tabsEventsUrl(profile("http://10.0.2.2:18789", projectId = "global"))
        assertEquals("http://10.0.2.2:18789/tabs/events", url)
        assertEquals(false, url.contains("/p/global/"))
    }

    @Test
    fun `tabsEventsUrl——token 模式附加 ?token=`() {
        val url = SseClient.tabsEventsUrl(
            profile("http://10.0.2.2:18789", projectId = "global", authMode = AuthMode.TOKEN, token = "abc"),
        )
        assertEquals("http://10.0.2.2:18789/tabs/events?token=abc", url)
    }

    // ---- 对照：项目级 eventsUrl 仍用项目 base（/events 不属于本件范围，但对照锚定边界）----

    @Test
    fun `eventsUrl——projectId 非空时保留 p 前缀（项目级端点）`() {
        val url = SseClient.eventsUrl(profile("http://10.0.2.2:18789", projectId = "proj-1"))
        assertEquals("http://10.0.2.2:18789/p/proj-1/events", url)
    }
}
