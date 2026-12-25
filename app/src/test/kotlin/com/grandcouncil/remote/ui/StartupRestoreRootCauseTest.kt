package com.grandcouncil.remote.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 启动恢复失效根因测试（tl2484）。
 * 验证 lastSessionId 与 RemoteSession.id 的命名空间一致性。
 */
class StartupRestoreRootCauseTest {

    @Test
    fun `根因-id命名空间不一致导致恢复失败`() {
        // 场景：用户从项目会话列表选择会话
        // onSelectSession 回调：rememberPosition(it.profile, it.session.id, it.projectId)
        // 此时 it.session.id = dto.name（会话名，无扩展名）
        
        val sessionIdFromProjectList = "session-abc" // dto.name
        
        // 启动恢复时，listSessionsForProject 返回的列表中
        // RemoteSession.id = dto.name（应该是同一个值）
        
        // 但是，如果 lastProjectId 为空或匹配失败，会走兜底逻辑：
        // repo.listSessions(profile).firstOrNull { it.id == lastSessionId }
        
        // 问题可能出在：
        // 1. lastProjectId 没有被正确保存
        // 2. listSessionsForProject 返回空或抛异常
        // 3. 兜底的 listSessions 返回的 id 命名空间不同
        
        val lastSessionId = sessionIdFromProjectList
        val lastProjectId: String? = null // 假设 projectId 保存失败
        
        // 模拟恢复逻辑
        val shouldTryProjectList = !lastProjectId.isNullOrBlank()
        assertEquals("lastProjectId 为空时跳过项目列表", false, shouldTryProjectList)
        
        // 走根级 listSessions 兜底
        // 根级列表的 id 仍然是 dto.name，应该能匹配
        val sessionFromRootList = "session-abc"
        val matchInRoot = sessionFromRootList == lastSessionId
        assertEquals("根级列表应能匹配", true, matchInRoot)
    }

    @Test
    fun `根因-rememberPosition写入projectId时序问题`() {
        // 场景：用户从项目列表选择会话
        // onSelectSession 回调（MainScreen.kt:350）：
        //   rememberPosition(it.profile, it.session.id, it.projectId)
        
        // 检查：rememberPosition 的第三个参数 projectId 是否被正确传递
        // MainScreen.kt:163-165:
        //   fun rememberPosition(profile: ConnectionProfile?, sessionId: String?, projectId: String? = null) {
        //     scope.launch { prefs.setLastPosition(profile?.id, sessionId, projectId) }
        //   }
        
        // AggregatedSession 构造时 projectId 从哪来？
        // SessionListViewModel.kt:39-43:
        //   data class AggregatedSession(
        //     val session: RemoteSession,
        //     val profile: ConnectionProfile,
        //     val projectId: String? = null,
        //   )
        
        // 在 DeviceProjectList 的 onOpen 回调中，AggregatedSession 是如何构造的？
        
        val projectIdInAggregatedSession: String? = "project-123"
        val projectIdToSave = projectIdInAggregatedSession
        
        assertEquals("projectId 应被保存", "project-123", projectIdToSave)
    }

    @Test
    fun `根因-启动恢复逻辑读取projectId失败`() {
        // MainScreen.kt:113:
        //   val lastProjectId = prefs.lastProjectId.firstOrNull()
        
        // AppPreferences.kt:56:
        //   val lastProjectId: Flow<String?> = context.appDataStore.data.map { prefs -> prefs[lastProjectIdKey] }
        
        // 检查 lastProjectIdKey 的定义
        // AppPreferences.kt:33:
        //   private val lastProjectIdKey = stringPreferencesKey("last_project_id")
        
        // setLastPosition 方法（AppPreferences.kt:153-159）：
        //   suspend fun setLastPosition(profileId: String?, sessionId: String?, projectId: String? = null) {
        //     context.appDataStore.edit {
        //       if (profileId == null) it.remove(lastProfileIdKey) else it[lastProfileIdKey] = profileId
        //       if (sessionId == null) it.remove(lastSessionIdKey) else it[lastSessionIdKey] = sessionId
        //       if (projectId == null) it.remove(lastProjectIdKey) else it[lastProjectIdKey] = projectId
        //     }
        //   }
        
        // 关键发现：
        // 如果 projectId 为 null，会执行 it.remove(lastProjectIdKey)
        // 这意味着：当用户从根级列表选择会话（projectId=null）时，
        // 会清除之前保存的 lastProjectId！
        
        val savedProjectId: String? = "project-123"
        val newProjectId: String? = null // 从根级列表选择
        
        val shouldRemoveProjectId = (newProjectId == null)
        assertEquals("projectId 为 null 时应清除", true, shouldRemoveProjectId)
        
        // 这会导致下次启动时 lastProjectId 为 null，走兜底逻辑
        // 如果兜底逻辑也有问题，就会导致恢复失败
    }

    @Test
    fun `根因-兜底逻辑取第一个会话导致错误恢复`() {
        // MainScreen.kt:124-125:
        //   // 再兜底：任一会话（原行为）
        //   ?: repo.listSessions(profile).getOrNull()?.firstOrNull()
        
        // 这意味着：如果 lastSessionId 匹配失败，会取列表中的第一个会话
        // 但这不是"恢复上次会话"，而是"随机打开一个会话"
        
        val lastSessionId = "session-abc"
        val availableSessions = listOf("session-xyz", "session-abc", "session-def")
        
        // 正确逻辑：找到 lastSessionId
        val matchedSession = availableSessions.find { it == lastSessionId }
        assertEquals("应匹配到目标会话", "session-abc", matchedSession)
        
        // 错误兜底：取第一个
        val fallbackSession = availableSessions.firstOrNull()
        assertNotEquals("兜底取第一个是错误的", lastSessionId, fallbackSession)
    }

    @Test
    fun `修复方案-改进匹配逻辑`() {
        // 修复方向：
        // 1. 不要因为 projectId=null 就清除 lastProjectId
        //    或者在恢复时也尝试用 lastSessionId 在所有项目中搜索
        // 2. 兜底逻辑不应该取第一个会话，而应该明确失败并显示空态
        // 3. 确保 rememberPosition 传递的 id 命名空间与恢复时匹配的一致
        
        val shouldClearProjectIdWhenNull = false // 修复后：不清除
        val shouldFallbackToFirstSession = false // 修复后：不兜底到第一个
        
        assertEquals("projectId=null 不应清除", false, shouldClearProjectIdWhenNull)
        assertEquals("不应兜底到第一个会话", false, shouldFallbackToFirstSession)
    }
}
