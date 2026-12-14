package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.model.ToolCallStatus
import com.grandcouncil.remote.ui.components.ProcessStep
import com.grandcouncil.remote.ui.components.ReasoningProcessStep
import com.grandcouncil.remote.ui.components.TextProcessStep
import com.grandcouncil.remote.ui.components.ToolProcessStep

/** 渲染分组：单条消息 or 一个工具过程段（按时间顺序的推理/说明/工具步骤 + 最终文本） */
internal sealed interface MessageGroup {
    data class Single(val message: RemoteMessage) : MessageGroup

    data class Process(
        val steps: List<ProcessStep>,
        val finalText: String,
        val key: String,
    ) : MessageGroup
}

/**
 * 把历史消息按"工具过程段"聚合：
 * - assistant(含 toolCalls) 起头，其后连续的 assistant / tool 消息归入同一段 → Process 组
 * - 其余（user / notice）→ Single；孤立 TOOL（前面没有工具段）→ 单步 Process 组
 *
 * 步骤**按消息时间顺序**建模：每条 assistant 消息先出推理、再出阶段说明、再出它带的工具
 * 调用；tool 结果挂到对应工具步骤的 output 上。serve 历史中同一轮的多工具调用是逐条
 * assistant 消息（每条 1 个 toolCall），必须跨消息聚合才能让 ProcessCard 折叠多步骤。
 * 20261214 修复：此前把全部推理收进一个桶、全部工具收进另一个桶再首尾拼接，历史被重排成
 * 「推理全在前、工具全在后」；工具调用之间的阶段性文字只留最后一条；key 用步骤标签拼接，
 * 两个步骤序列相同的回合会撞 key。
 */
internal fun groupMessages(messages: List<RemoteMessage>): List<MessageGroup> {
    val result = mutableListOf<MessageGroup>()
    var i = 0
    while (i < messages.size) {
        val m = messages[i]
        when {
            m.role == Role.ASSISTANT && m.toolCalls.isNotEmpty() -> {
                // 段尾：到下一条 user/notice 为止（阶段性文本不结束段——后面可能继续工具调用）
                var j = i
                while (j < messages.size && messages[j].role != Role.USER && messages[j].role != Role.NOTICE) {
                    j++
                }
                val segment = messages.subList(i, j)
                val outputs = segment
                    .filter { it.role == Role.TOOL }
                    .associate { it.id to it.content }
                // 最终文本 = 段内最后一条有内容的 assistant 消息
                val finalText = segment
                    .lastOrNull { it.role == Role.ASSISTANT && it.content.isNotBlank() }
                    ?.content
                    .orEmpty()
                val steps = mutableListOf<ProcessStep>()
                segment.forEach { cur ->
                    if (cur.role == Role.TOOL) return@forEach
                    if (!cur.reasoning.isNullOrBlank()) {
                        steps += ReasoningProcessStep(cur.reasoning)
                    }
                    // 伴随工具调用的说明文字：不是最终文本时保留为「阶段说明」步骤
                    if (cur.content.isNotBlank() && cur.content != finalText) {
                        steps += TextProcessStep(cur.content)
                    }
                    cur.toolCalls.forEach { tc ->
                        steps += ToolProcessStep(
                            id = tc.id,
                            name = tc.name,
                            args = tc.arguments,
                            output = outputs[tc.id].orEmpty(),
                            error = "",
                            durationMs = 0,
                            status = ToolCallStatus.DONE,
                        )
                    }
                }
                // 带 toolCall 即成过程段——回合刚结束时的实时消息（tool 结果尚未进入消息列表）
                // 与历史消息走同一套渲染；key 用段首下标，天然唯一
                result += MessageGroup.Process(
                    steps = steps,
                    finalText = finalText,
                    key = "proc-$i",
                )
                i = j
            }

            m.role == Role.TOOL -> {
                // 孤立 TOOL（前面无 assistant 工具段，如 serve 返回截断段尾）→
                // 单步 Process 组，保持"工具调用整体折叠"语义（不平铺）
                result += MessageGroup.Process(
                    steps = listOf(
                        ToolProcessStep(
                            id = m.id,
                            name = "工具调用",
                            args = "",
                            output = m.content,
                            error = "",
                            durationMs = 0,
                            status = ToolCallStatus.DONE,
                        ),
                    ),
                    finalText = "",
                    key = "proc-single-$i",
                )
                i++
            }

            else -> {
                result += MessageGroup.Single(m)
                i++
            }
        }
    }
    return result
}
