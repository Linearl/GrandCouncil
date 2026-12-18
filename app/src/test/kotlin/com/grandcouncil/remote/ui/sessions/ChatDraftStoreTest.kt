package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * tl2330 切换会话输入草稿按身份隔离（A 的输入/附件/发送目标必须留在 A）。
 *
 * 身份 = 连接标识 + 项目作用域 + 稳定会话标识；未创建草稿独立区分。
 * 验收①：同设备跨项目同名、两设备同名、两个新草稿、系统分享各测一次。
 * 反例（验收④）：只按会话名或无键输入即失败。
 */
class ChatDraftStoreTest {

    private fun profile(
        id: String = "p1",
        baseUrl: String = "http://10.0.0.1:8788",
        projectId: String? = null,
    ) = ConnectionProfile(
        id = id,
        name = "pc",
        baseUrl = baseUrl,
        authMode = AuthMode.TOKEN,
        token = "t",
        projectId = projectId,
    )

    private fun session(id: String = "s1", path: String = "/w/$id.jsonl") = RemoteSession(
        id = id,
        title = "同名会话",
        turns = 0,
        isCurrent = false,
        heldBy = HeldBy.FREE,
        agent = AgentType.REASONIX,
        path = path,
    )

    @Test
    fun `两设备同名会话草稿隔离`() {
        val a = ChatDraftStore.keyFor(profile(id = "dev1", baseUrl = "http://10.0.0.1:8788"), session())
        val b = ChatDraftStore.keyFor(profile(id = "dev2", baseUrl = "http://10.0.0.2:8788"), session())
        assertNotEquals(a, b)
    }

    @Test
    fun `同设备跨项目同名会话草稿隔离`() {
        val a = ChatDraftStore.keyFor(profile(projectId = "projA"), session())
        val b = ChatDraftStore.keyFor(profile(projectId = "projB"), session())
        assertNotEquals(a, b)
    }

    @Test
    fun `同设备同项目同会话草稿一致`() {
        val a = ChatDraftStore.keyFor(profile(), session())
        val b = ChatDraftStore.keyFor(profile(), session())
        assertEquals(a, b)
    }

    @Test
    fun `两个新草稿各自独立`() {
        val a = ChatDraftStore.keyFor(profile(), session = null, draftTag = "draft1")
        val b = ChatDraftStore.keyFor(profile(), session = null, draftTag = "draft2")
        assertNotEquals(a, b)
    }

    @Test
    fun `新草稿与已建会话隔离`() {
        val draft = ChatDraftStore.keyFor(profile(), session = null, draftTag = "d")
        val sess = ChatDraftStore.keyFor(profile(), session())
        assertNotEquals(draft, sess)
    }

    @Test
    fun `反例-只按会话名必串台`() {
        // 反例：若 key 只用 session.id，两设备同名会话会串台——此处断言身份键必须区分
        val a = ChatDraftStore.keyFor(profile(id = "dev1", baseUrl = "http://10.0.0.1:1"), session(id = "same"))
        val b = ChatDraftStore.keyFor(profile(id = "dev2", baseUrl = "http://10.0.0.2:1"), session(id = "same"))
        assertNotEquals(
            "身份键不得只按会话名（反例：改回 name-only 必须红）",
            a,
            b,
        )
    }

    @Test
    fun `草稿存取与清空`() {
        ChatDraftStore.reset()
        val key = ChatDraftStore.keyFor(profile(), session())
        ChatDraftStore.save(key, ChatDraftStore.Draft(text = "draftA", attachmentRef = "@r1"))
        val loaded = ChatDraftStore.load(key)
        assertEquals("draftA", loaded.text)
        assertEquals("@r1", loaded.attachmentRef)
        ChatDraftStore.clear(key)
        assertEquals("", ChatDraftStore.load(key).text)
    }
}
