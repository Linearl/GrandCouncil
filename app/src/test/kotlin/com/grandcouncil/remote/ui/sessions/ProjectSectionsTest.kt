package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.api.dto.ProjectEntryDto
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.model.RemoteSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抽屉里项目怎么分组（[projectSections]）、会话的日期标题什么时候显示（[showDayHeaders]）。
 *
 * tl2364（用户 20261219）：**扁平化**——不区分 Global 置顶/未运行项目折叠区，
 * 所有项目按 group 分组平铺，组内保持 manifest 顺序（与 rx 端顺序对齐）。
 */
class ProjectSectionsTest {

    private fun p(id: String, state: String = ProjectEntryDto.STATE_RUNNING, group: String = "", name: String = id) =
        ProjectEntryDto(id = id, name = name, state = state, group = group)

    @Test
    fun `扁平化：Global 不再置顶，与其他项目同列`() {
        val s = projectSections(listOf(p("a"), p("global"), p("b")))
        val all = s.groups.flatMap { it.projects.map { it.id } }
        assertEquals(listOf("a", "global", "b"), all)  // manifest 顺序，global 不特殊
    }

    @Test
    fun `扁平化：未运行项目不再折叠，与运行中同列`() {
        val s = projectSections(listOf(p("a"), p("b", state = "stopped"), p("c", state = "stopped")))
        val all = s.groups.flatMap { it.projects.map { it.id } }
        assertEquals(listOf("a", "b", "c"), all)  // 全平铺，不区分 stopped
        assertEquals(3, s.totalCount)
    }

    @Test
    fun `顺序对齐：组内保持 manifest 顺序，stopped 不重排`() {
        val s = projectSections(
            listOf(p("zeta"), p("alpha", state = "stopped"), p("mid"), p("beta", state = "stopped"), p("beta", name = "aaa")),
        )
        // tl2364：stopped 不再按名字排序，保持 manifest 顺序
        assertEquals(listOf("zeta", "alpha", "mid", "beta", "aaa"), s.groups.flatMap { it.projects.map { it.name } })
    }

    @Test
    fun `项目按电脑端配的分组排列，没配的归到没有名字的那一组`() {
        val s = projectSections(listOf(p("a", group = "工作"), p("b"), p("c", group = "工作"), p("d", group = "个人")))
        assertEquals(listOf("工作", "", "个人"), s.groups.map { it.name })
        assertEquals(listOf("a", "c"), s.groups.first { it.name == "工作" }.projects.map { it.id })
        assertEquals(listOf("b"), s.groups.first { it.name.isEmpty() }.projects.map { it.id })
    }

    @Test
    fun `分组名两端的空白不算数`() {
        val s = projectSections(listOf(p("a", group = "  工作 "), p("b", group = "工作")))
        assertEquals(1, s.groups.size)
        assertEquals("工作", s.groups[0].name)
    }

    @Test
    fun `状态不影响分组（扁平化后 stopped 不再单独分区）`() {
        val s = projectSections(listOf(p("a", state = ""), p("b", state = "degraded"), p("c", state = "something-new"), p("d", state = "stopped")))
        assertEquals(4, s.groups.flatMap { it.projects }.size)  // 全在，无 stopped 分区
        assertEquals(4, s.totalCount)
    }

    @Test
    fun `有没有带名字的分组`() {
        assertFalse(projectSections(listOf(p("a"), p("b", state = "stopped"))).hasNamedGroup)
        assertTrue(projectSections(listOf(p("a", group = "工作"))).hasNamedGroup)
        assertTrue(projectSections(listOf(p("b", state = "stopped", group = "工作"))).hasNamedGroup)
    }

    @Test
    fun `空列表`() {
        val s = projectSections(emptyList())
        assertTrue(s.groups.isEmpty())
        assertEquals(0, s.totalCount)
    }

    // ---- 会话的日期标题

    private fun s(id: String) = AggregatedSession(
        session = RemoteSession(id = id, title = id, turns = 0, isCurrent = false, heldBy = HeldBy.FREE, agent = AgentType.REASONIX, path = "/x/$id.jsonl"),
        profile = com.grandcouncil.remote.connection.ConnectionProfile(id = "c", name = "c", baseUrl = "http://127.0.0.1:1"),
    )

    @Test
    fun `会话只有一个日期组时不显示日期标题`() {
        assertFalse(showDayHeaders(listOf("更早" to listOf(s("a"), s("b")))))
    }

    @Test
    fun `会话跨了多个日期时显示日期标题`() {
        assertTrue(showDayHeaders(listOf("今天" to listOf(s("a")), "更早" to listOf(s("b")))))
    }

    @Test
    fun `按会话名里的日期分到今天、昨天、更早`() {
        val today = java.time.LocalDate.now()
        val name = { d: java.time.LocalDate -> "%04d%02d%02d-010203.000000000-m".format(d.year, d.monthValue, d.dayOfMonth) }
        val g = groupByDay(listOf(s(name(today.minusDays(40))), s(name(today)), s(name(today.minusDays(1)))))
        assertEquals(listOf("更早", "今天", "昨天"), g.map { it.first })
    }
}
