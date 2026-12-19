package com.grandcouncil.remote.ui.sessions

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.grandcouncil.remote.api.dto.ProjectEntryDto

/**
 * 抽屉里「一组项目」。[name] 是电脑端配的分组名；为空表示没配分组，界面不显示分组标题。
 */
data class ProjectGroup(val name: String, val projects: List<ProjectEntryDto>)

/**
 * 一个设备下项目列表的分区结果（见 [projectSections]）。
 *
 * tl2364（用户 20261219）：**扁平化**——不再区分 Global 置顶/未运行项目折叠区，
 * 所有项目按 group 分组平铺，组内保持 manifest 顺序（与 rx 端顺序对齐）。
 *
 * @param groups 按电脑端配的分组（[ProjectEntryDto.group]）平铺；没配分组的归到 [ProjectGroup.name] 为空的那一组
 */
class ProjectSections(
    val groups: List<ProjectGroup>,
) {
    val totalCount: Int get() = groups.sumOf { it.projects.size }
    val hasNamedGroup: Boolean get() = groups.any { it.name.isNotBlank() }
}

/**
 * 一个设备下的项目怎么分组（纯函数，JVM 可测）。
 *
 * tl2364（用户 20261219）：**扁平化 + 顺序对齐**。
 *   1. 不区分 Global 置顶 / 未运行项目折叠区（删除该分区）；
 *   2. 所有项目按电脑端配的分组（[ProjectEntryDto.group]）排列；
 *   3. **组内保持 manifest 返回顺序**（不重排 stopped，与 rx 端顺序对齐）。
 */
fun projectSections(projects: List<ProjectEntryDto>): ProjectSections {
    return ProjectSections(groups = projects.groupByName())
}

/** 按 `group` 字段分组；组的先后按首次出现的顺序，组内保持原顺序 */
private fun List<ProjectEntryDto>.groupByName(): List<ProjectGroup> =
    groupBy { it.group.trim() }.map { (name, list) -> ProjectGroup(name, list) }

/**
 * 会话按日期分组时要不要显示日期标题：只有一个日期组时，标题不提供任何信息，只会多占一行。
 */
fun showDayHeaders(dayGroups: List<Pair<String, List<AggregatedSession>>>): Boolean = dayGroups.size > 1

/**
 * 会话栏字号层级（tl2339，对齐 rx tl2020「3 档层级」口径）。
 *
 * 层级单调：项目分组 > 项目名/会话分组 = 中档 > 会话行；日期标题用小档（行内元信息，非层级节点）。
 * 字号只表 3 档，层级辨识靠 weight/颜色/缩进——不靠字号倒挂（tl2020 教训：双真相源会倒挂）。
 *
 * 映射来源（rx `desktop/frontend/src/styles.css` tl2020 注释）：
 *  大 = 项目分组标题（pgroup，`--project-tree-group-font` = 项目名 + 1px）
 *  中 = 项目名 + 会话分组标题（`--project-tree-project-font`）
 *  小 = 会话行（项目名 − 0.5px）
 */
enum class SessionListTier {
    /** 项目分组标题（Global、电脑端配的项目分组） */
    PROJECT_GROUP,

    /** 项目名（含设备行——设备是项目树顶层节点，同中档） */
    PROJECT,

    /** 会话分组标题（日期分组「今天/昨天/更早」——GC 侧栏的会话分组层） */
    SESSION_GROUP,

    /** 会话行 */
    SESSION,
}

/** 各档字号 sp（rx 14.5/13.5/13 的 3 档差序放大到移动端可辨；Compose 单位 sp） */
val SessionListTier.fontSizeSp: Float
    get() = when (this) {
        SessionListTier.PROJECT_GROUP -> 16f
        SessionListTier.PROJECT, SessionListTier.SESSION_GROUP -> 14f
        SessionListTier.SESSION -> 13f
    }

/**
 * 档位字重（层级辨识靠 weight/颜色/缩进，不靠字号倒挂——tl2020）。
 * 项目分组与会话分组标题偏粗；项目名/会话行常规。
 */
val SessionListTier.fontWeight: FontWeight
    get() = when (this) {
        SessionListTier.PROJECT_GROUP -> FontWeight.SemiBold
        SessionListTier.SESSION_GROUP -> FontWeight.SemiBold
        SessionListTier.PROJECT -> FontWeight.Normal
        SessionListTier.SESSION -> FontWeight.Normal
    }

/** 档位 → 文本样式（统一消费 [fontSizeSp]/[fontWeight]，消灭各调用点手写 typography 的双真相源） */
@Composable
fun SessionListTier.textStyle(): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(
        fontSize = fontSizeSp.sp,
        fontWeight = fontWeight,
    )
