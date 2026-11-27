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
 * 抽屉里项目怎么分区（[projectSections]）、会话的日期标题什么时候显示（[showDayHeaders]）。
 *
 * 用户 20261127：「这个列表东西太多了」，要求 GC 侧做项目分组和会话分组。
 */
class ProjectSectionsTest {

    private fun p(id: String, state: String = ProjectEntryDto.STATE_RUNNING, group: String = "", name: String = id) =
        ProjectEntryDto(id = id, name = name, state = state, group = group)

    @Test
    fun `Global 置顶，不混进运行中的分组`() {
        val s = projectSections(listOf(p("a"), p("global"), p("b")))
        assertEquals(listOf("global"), s.global.map { it.id })
        assertEquals(listOf("a", "b"), s.active.flatMap { it.projects.map { it.id } })
    }

    @Test
    fun `未运行的项目收起来，数一下有几个`() {
        val s = projectSections(listOf(p("a"), p("b", state = "stopped"), p("c", state = "stopped")))
        assertEquals(listOf("a"), s.active.flatMap { it.projects.map { it.id } })
        assertEquals(2, s.stoppedCount)
        assertTrue(s.stopped.flatMap { it.projects.map { it.id } }.containsAll(listOf("b", "c")))
    }

    @Test
    fun `未运行的项目按名字排序，运行中的保持原来的顺序`() {
        val s = projectSections(
            listOf(p("zeta"), p("alpha", state = "stopped"), p("mid"), p("beta", state = "stopped"), p("beta", name = "aaa")),
        )
        assertEquals(listOf("zeta", "mid", "aaa"), s.active.flatMap { it.projects.map { it.name } })
        assertEquals(listOf("alpha", "beta"), s.stopped.flatMap { it.projects.map { it.name } })
    }

    @Test
    fun `运行中的项目按电脑端配的分组排列，没配的归到没有名字的那一组`() {
        val s = projectSections(listOf(p("a", group = "工作"), p("b"), p("c", group = "工作"), p("d", group = "个人")))
        assertEquals(listOf("工作", "", "个人"), s.active.map { it.name })
        assertEquals(listOf("a", "c"), s.active.first { it.name == "工作" }.projects.map { it.id })
        assertEquals(listOf("b"), s.active.first { it.name.isEmpty() }.projects.map { it.id })
    }

    @Test
    fun `分组名两端的空白不算数`() {
        val s = projectSections(listOf(p("a", group = "  工作 "), p("b", group = "工作")))
        assertEquals(1, s.active.size)
        assertEquals("工作", s.active[0].name)
    }

    @Test
    fun `状态缺失或取值未知时按运行中处理，不把项目藏起来`() {
        val s = projectSections(listOf(p("a", state = ""), p("b", state = "degraded"), p("c", state = "something-new")))
        assertEquals(3, s.active.flatMap { it.projects }.size)
        assertEquals(0, s.stoppedCount)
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
        assertTrue(s.global.isEmpty())
        assertTrue(s.active.isEmpty())
        assertEquals(0, s.stoppedCount)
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
