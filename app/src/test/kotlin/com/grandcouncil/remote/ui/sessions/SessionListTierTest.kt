package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2339：会话栏字号层级（对齐 rx tl2020「3 档层级」口径）。
 *
 * 验收硬点：高层级字号大（项目分组 > 项目名/会话分组 > 会话行），层级单调不倒挂；
 * 同档（项目名 / 会话分组）字号相等——不因主题/双真相源产生 tl2020 那种倒挂。
 * 破坏即红：任何一档字号被改动打破单调/相等断言即红。
 */
class SessionListTierTest {

    @Test
    fun `高层级字号大——项目分组大于项目名大于会话行`() {
        val group = SessionListTier.PROJECT_GROUP.fontSizeSp
        val project = SessionListTier.PROJECT.fontSizeSp
        val session = SessionListTier.SESSION.fontSizeSp
        assertTrue("项目分组应大于项目名", group > project)
        assertTrue("项目名应大于会话行", project > session)
    }

    @Test
    fun `项目名与会话分组同档——字号相等`() {
        assertEquals(
            SessionListTier.PROJECT.fontSizeSp,
            SessionListTier.SESSION_GROUP.fontSizeSp,
            0.0f,
        )
    }

    @Test
    fun `会话分组标题字号大于会话行`() {
        assertTrue(SessionListTier.SESSION_GROUP.fontSizeSp > SessionListTier.SESSION.fontSizeSp)
    }

    @Test
    fun `层级单调——四档从上到下不倒挂`() {
        val order = listOf(
            SessionListTier.PROJECT_GROUP,
            SessionListTier.PROJECT,
            SessionListTier.SESSION_GROUP,
            SessionListTier.SESSION,
        )
        // 大档 ≥ 中档 ≥ 小档（相邻非递增即倒挂）
        for (i in 0 until order.size - 1) {
            assertTrue(
                "${order[i]} 字号应 ≥ ${order[i + 1]}",
                order[i].fontSizeSp >= order[i + 1].fontSizeSp,
            )
        }
    }

    @Test
    fun `分组标题字重不轻于项目名——层级辨识不只靠字号`() {
        assertTrue(SessionListTier.PROJECT_GROUP.fontWeight.weight >= SessionListTier.PROJECT.fontWeight.weight)
        assertTrue(SessionListTier.SESSION_GROUP.fontWeight.weight >= SessionListTier.SESSION.fontWeight.weight)
    }
}
