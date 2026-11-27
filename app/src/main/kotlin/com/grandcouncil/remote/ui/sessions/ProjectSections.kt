package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.api.dto.ProjectEntryDto

/**
 * 抽屉里「一组项目」。[name] 是电脑端配的分组名；为空表示没配分组，界面不显示分组标题。
 */
data class ProjectGroup(val name: String, val projects: List<ProjectEntryDto>)

/**
 * 一个设备下项目列表的分区结果（见 [projectSections]）。
 *
 * @param global 虚拟的 Global 项目，置顶
 * @param active 运行中的项目，按电脑端配的分组排列；没配分组的归到 [ProjectGroup.name] 为空的那一组
 * @param stopped 未运行的项目，按电脑端配的分组排列（同样可能只有一组、没有名字）
 */
class ProjectSections(
    val global: List<ProjectEntryDto>,
    val active: List<ProjectGroup>,
    val stopped: List<ProjectGroup>,
) {
    val stoppedCount: Int get() = stopped.sumOf { it.projects.size }
    val hasNamedGroup: Boolean get() = active.any { it.name.isNotBlank() } || stopped.any { it.name.isNotBlank() }
}

/**
 * 一个设备下的项目怎么分区（纯函数，JVM 可测）。
 *
 * 用户 20261127：列表东西太多。本机 18 个项目通常 16~17 个是停止的，每个都占一整行。所以：
 *   1. Global 置顶（和原来一样）；
 *   2. 运行中的项目（state 不是 stopped）按电脑端配的分组（[ProjectEntryDto.group]）排列，组内保持 manifest 的顺序；
 *   3. 未运行的项目（state == stopped）收进「未运行的项目（N）」一行，默认收起；展开后按分组列出，组内按名字排序
 *      （停止的项目没有「最近使用」可依据，按名字找得快）。
 * state 缺失或取值未知时按运行中处理——宁可多显示一行，也不把正在用的项目藏起来。
 */
fun projectSections(projects: List<ProjectEntryDto>): ProjectSections {
    val global = projects.filter { it.id.equals("global", ignoreCase = true) }
    val rest = projects.filterNot { it.id.equals("global", ignoreCase = true) }
    val running = rest.filter { it.state != ProjectEntryDto.STATE_STOPPED }
    val stopped = rest
        .filter { it.state == ProjectEntryDto.STATE_STOPPED }
        .sortedBy { it.name.ifBlank { it.id }.lowercase() }
    return ProjectSections(
        global = global,
        active = running.groupByName(),
        stopped = stopped.groupByName(),
    )
}

/** 按 `group` 字段分组；组的先后按首次出现的顺序，组内保持原顺序 */
private fun List<ProjectEntryDto>.groupByName(): List<ProjectGroup> =
    groupBy { it.group.trim() }.map { (name, list) -> ProjectGroup(name, list) }

/**
 * 会话按日期分组时要不要显示日期标题：只有一个日期组时，标题不提供任何信息，只会多占一行。
 */
fun showDayHeaders(dayGroups: List<Pair<String, List<AggregatedSession>>>): Boolean = dayGroups.size > 1
