package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteSession
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 按会话发请求时用哪个连接配置（[scopedProfile]）。
 *
 * 背景（20261127 模拟器实测）：网关模式下从会话栏删除会话，请求打到了网关根
 * （`POST /delete-session`），被 404 拒绝——删除时直接用了连接本身的配置，没带项目 id。
 */
class ScopedProfileTest {

    private fun session(projectId: String?) = AggregatedSession(
        session = RemoteSession(
            id = "s1", title = "s1", turns = 0, isCurrent = false,
            heldBy = HeldBy.FREE, agent = AgentType.REASONIX, path = "/virtual/s1.jsonl",
        ),
        profile = ConnectionProfile(id = "c1", name = "c1", baseUrl = "http://10.0.2.2:18998"),
        projectId = projectId,
    )

    @Test
    fun `带项目 id 的会话——请求地址补上项目前缀`() {
        val url = session("zcode-fake-project").scopedProfile().normalizedBaseUrl()
        assertEquals("http://10.0.2.2:18998/p/zcode-fake-project/", url)
    }

    @Test
    fun `没有项目 id 的会话——地址就是连接本身`() {
        val plain = session(null).scopedProfile().normalizedBaseUrl()
        assertEquals("http://10.0.2.2:18998/", plain)
        val blank = session("  ").scopedProfile().normalizedBaseUrl()
        assertEquals("http://10.0.2.2:18998/", blank)
    }

    @Test
    fun `只改副本，不动连接本身`() {
        val item = session("zcode-fake-project")
        item.scopedProfile()
        assertEquals(null, item.profile.projectId)
    }
}
