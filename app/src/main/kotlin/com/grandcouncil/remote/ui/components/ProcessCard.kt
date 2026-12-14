package com.grandcouncil.remote.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grandcouncil.remote.model.ToolCallStatus
import com.grandcouncil.remote.ui.theme.ReasonixColors

/** 过程卡片底色——步骤行的图标列用它遮住背后的时间线（对标 rikkahub ChainOfThought 的 LocalCardColor） */
private val LocalProcessCardColor = staticCompositionLocalOf { Color.Unspecified }

/**
 * 过程步骤（推理/工具调用/阶段说明共用，对标 rikkahub ChainOfThought 的步骤模型）。
 */
sealed interface ProcessStep {
    val label: String
    val isError: Boolean
    val isRunning: Boolean
}

/** 工具调用步骤 */
data class ToolProcessStep(
    val id: String,
    val name: String,
    val args: String,
    val output: String,
    val error: String,
    val durationMs: Long,
    val status: ToolCallStatus,
) : ProcessStep {
    override val label get() = name
    override val isError get() = error.isNotEmpty()
    override val isRunning get() = status == ToolCallStatus.RUNNING
}

/** 推理步骤 */
data class ReasoningProcessStep(val text: String) : ProcessStep {
    override val label get() = "推理过程"
    override val isError get() = false
    override val isRunning get() = false
}

/** 阶段说明步骤：工具调用之间 agent 边做边说的文字（历史聚合保留，此前只留最后一条） */
data class TextProcessStep(val text: String) : ProcessStep {
    override val label get() = "阶段说明"
    override val isError get() = false
    override val isRunning get() = false
}

/**
 * 过程聚合容器：多步工具/推理过程**整体默认折叠**（不显示任何步骤），
 * 只保留控制条一行 + 最终输出（用户要求：只看结论，不看过程）；
 * 控制条点击展开/收起全部（对标 rikkahub ChainOfThought）。控制条在**顶部**：
 * 展开后不必滚过全部步骤才能收起。展开后步骤按传入顺序排成时间线
 * （左侧竖线 + 图标列），每一步可单独展开详情（见 [ProcessStepRow]）。
 *
 * 折叠态高度预算：控制条（≈32dp）；工作中控制条显示「⚙ 执行中（N 步）」，
 * 完成显示「展开全部 N 步」；失败步骤在控制条右侧显示「⚠ N 个失败」。
 */
@Composable
fun ProcessCard(
    steps: List<ProcessStep>,
    collapsedVisibleCount: Int = 0,
    modifier: Modifier = Modifier,
    stepContent: @Composable (ProcessStep) -> Unit,
) {
    if (steps.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val total = steps.size
    val showToggle = total > collapsedVisibleCount
    val visible = if (expanded) steps else emptyList()
    val failCount = steps.count { it.isError }
    val running = steps.any { it.isRunning }
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val lineColor = MaterialTheme.colorScheme.outlineVariant

    CompositionLocalProvider(LocalProcessCardColor provides containerColor) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            color = containerColor,
        ) {
            Column(
                Modifier
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .animateContentSize(),
            ) {
                if (showToggle) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { expanded = !expanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 箭头占位与步骤图标列同宽（24dp），和步骤标题左对齐
                        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                            Text(
                                if (expanded) "▴" else "▾",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            when {
                                running -> "⚙ 执行中（${total} 步）"
                                expanded -> "收起"
                                else -> "展开全部 ${total} 步"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (failCount > 0) {
                            Text(
                                "⚠ $failCount 个失败",
                                style = MaterialTheme.typography.labelSmall,
                                color = ReasonixColors.err,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
                if (visible.isNotEmpty()) {
                    Box(
                        Modifier.drawBehind {
                            // 时间线竖线穿过图标列中心；图标列的底色块遮线，形成节点串
                            val x = 12.dp.toPx()
                            val inset = 18.dp.toPx()
                            drawLine(
                                color = lineColor,
                                start = Offset(x, inset),
                                end = Offset(x, size.height - inset),
                                strokeWidth = 1.dp.toPx(),
                            )
                        },
                    ) {
                        Column {
                            visible.forEach { step ->
                                stepContent(step)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 过程单步行（对标 rikkahub ChainOfThoughtStepContent）：图标列（24dp，底色块遮住背后的
 * 时间线）+ 标题 + 右侧附加信息 + 展开/收起箭头；点击整行切换展开，展开内容缩进到标题
 * 起点（32dp）。[content] 为 null 表示该步没有可展开详情（行不可点）。
 */
@Composable
fun ProcessStepRow(
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    extra: (@Composable () -> Unit)? = null,
    expanded: Boolean = false,
    onToggle: (() -> Unit)? = null,
    content: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (onToggle != null) {
                        Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onToggle() }
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(20.dp)
                        .background(LocalProcessCardColor.current),
                    contentAlignment = Alignment.Center,
                ) {
                    icon()
                }
            }
            Box(Modifier.weight(1f)) {
                label()
            }
            if (extra != null) {
                extra()
            }
            if (onToggle != null) {
                Text(
                    if (expanded) "▴" else "▾",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (expanded && content != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp, top = 2.dp, bottom = 6.dp),
            ) {
                content()
            }
        }
    }
}
