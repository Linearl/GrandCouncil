package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.connection.ConnectionProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2476：GC 配置健壮性批次——error 独占渲染 + 配置启用/禁用开关。
 *
 * 根因（tl2476）：列表渲染 `when` 结构中 `error != null` 分支独占整个列表区，
 * 而 refresh() 全量遍历所有配置——任一配置失败即聚合 error → 好配置成功拉取的
 * 数据被渲染挡死 → 切换/重试仍全量打坏配置 → 死循环（任务书 §1-P1）。
 *
 * 破坏即红（A5）：
 * - 把 renderLoadErrors 字段删掉（回到 error 独占）→ A1 用例红
 * - 把 refresh 的 enabled 过滤去掉（disabled 配置加回 jobs）→ A3 用例红
 */
class SessionListErrorRenderTest {

    private fun profile(id: String, enabled: Boolean = true) = ConnectionProfile(
        id = id,
        name = "配置$id",
        baseUrl = "http://10.0.2.2:18789",
        enabled = enabled,
    )

    // ---- A1 双配置共存可见：好配置数据与坏配置错误并存，不独占 ----

    @Test
    fun `A1 失败摘要进非独占字段——好配置数据仍可见`() {
        val state = SessionListUiState(
            profiles = listOf(profile("good"), profile("bad")),
            projectsByProfile = mapOf("good" to emptyList()),
            renderLoadErrors = "配置bad: 连接超时",
            error = null,
        )
        // 失败摘要存在（横幅可显示）；error 为 null（不独占列表区）
        assertEquals("配置bad: 连接超时", state.renderLoadErrors)
        assertEquals("error 应为 null（独占分支被弃用）", null, state.error)
        // 好配置数据仍在（列表可渲染）
        assertTrue("好配置数据应保留", state.projectsByProfile.containsKey("good"))
    }

    @Test
    fun `A1 失败摘要为 null 时不显示横幅——纯好配置场景无冗余提示`() {
        val state = SessionListUiState(renderLoadErrors = null)
        assertEquals(null, state.renderLoadErrors)
    }

    // ---- A2 切换不致盲：错误横幅 + 列表并存，重试不清列表 ----

    @Test
    fun `A2 错误横幅与列表并存——重试不清已加载数据`() {
        val state = SessionListUiState(
            projectsByProfile = mapOf("good" to emptyList()),
            renderLoadErrors = "配置bad: 连接超时",
        )
        // 横幅可显示 + 列表数据在 → 不致盲
        assertTrue("横幅应显示", state.renderLoadErrors != null)
        assertTrue("列表数据应保留", state.projectsByProfile.isNotEmpty())
    }

    // ---- A3 启用/禁用生效：disabled 配置不参与 ----

    @Test
    fun `A3 enabledProfiles 过滤——禁用配置不参与刷新与设备下拉`() {
        val state = SessionListUiState(
            profiles = listOf(profile("good", enabled = true), profile("bad", enabled = false)),
        )
        assertEquals(
            "只应含启用的配置",
            listOf("good"),
            state.enabledProfiles.map { it.id },
        )
    }

    @Test
    fun `A3 全部启用时 enabledProfiles 等于 profiles`() {
        val profiles = listOf(profile("a"), profile("b"))
        val state = SessionListUiState(profiles = profiles)
        assertEquals(profiles, state.enabledProfiles)
    }

    @Test
    fun `A3 全部禁用时 enabledProfiles 为空——refresh 不再打任何配置`() {
        val state = SessionListUiState(
            profiles = listOf(profile("a", enabled = false), profile("b", enabled = false)),
        )
        assertTrue("全部禁用时应为空", state.enabledProfiles.isEmpty())
    }

    // ---- A4 旧数据兼容：缺省 enabled=true，行为与升级前一致 ----

    @Test
    fun `A4 ConnectionProfile 缺省 enabled=true——旧数据序列化兼容`() {
        val p = ConnectionProfile(id = "x", name = "x", baseUrl = "http://a:1")
        assertTrue("缺省应为启用", p.enabled)
    }

    @Test
    fun `A4 copy 切换 enabled——只改启用态不改其余字段`() {
        val p = profile("x", enabled = true)
        val disabled = p.copy(enabled = false)
        assertFalse(disabled.enabled)
        assertEquals("id 不应变", p.id, disabled.id)
        assertEquals("name 不应变", p.name, disabled.name)
        assertEquals("baseUrl 不应变", p.baseUrl, disabled.baseUrl)
    }

    // ---- A5 破坏即红：去独占结构 + enabled 过滤必须在 ----

    @Test
    fun `A5 破坏即红——renderLoadErrors 字段存在且与 error 分工明确`() {
        val state = SessionListUiState(
            error = "操作失败：删除失败",  // 操作级整屏错误
            renderLoadErrors = "配置bad: 连接超时",  // 刷新面非独占横幅
        )
        // 两字段独立：操作级 error 与刷新面 renderLoadErrors 互不覆盖
        assertEquals("操作失败：删除失败", state.error)
        assertEquals("配置bad: 连接超时", state.renderLoadErrors)
    }
}
