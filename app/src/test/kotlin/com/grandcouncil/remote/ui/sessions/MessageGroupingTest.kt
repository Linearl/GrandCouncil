package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.model.ToolCall
import com.grandcouncil.remote.ui.components.TextProcessStep
import com.grandcouncil.remote.ui.components.ToolProcessStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 历史消息按工具过程段聚合（[groupMessages]）。
 *
 * 背景（20261214 真机实测）：步骤被重排成「全部推理在前、全部工具在后」；工具调用之间的
 * 阶段性文字被丢弃；过程卡片的 LazyColumn key 用步骤标签拼接，两个步骤序列相同的回合会
 * 撞 key；回合刚结束时工具步骤直接消失（带 toolCall 但无 tool 结果的消息被当成单条渲染）。
 * 以下用例钉住这四点——任何一条回退即红。
 */
class MessageGroupingTest {

    private fun user(id: String, text: String = "问") = RemoteMessage(id, Role.USER, text)

    private fun notice(id: String) = RemoteMessage(id, Role.NOTICE, "提示")

    /** 一条「带推理的 assistant 消息」，可带 1 个工具调用与伴随说明 */
    private fun think(id: String, reasoning: String, tool: ToolCall? = null, text: String = "") =
        RemoteMessage(
            id = id,
            role = Role.ASSISTANT,
            content = text,
            toolCalls = listOfNotNull(tool),
            reasoning = reasoning,
        )

    private fun result(id: String, output: String) = RemoteMessage(id, Role.TOOL, output)

    private fun answer(id: String, text: String) = RemoteMessage(id, Role.ASSISTANT, text)

    @Test
    fun `步骤按时间顺序——推理与工具交替不被重排`() {
        val messages = listOf(
            user("u1"),
            think("a1", "先看文件", ToolCall("t1", "Read", "{}")),
            result("t1", "文件内容"),
            think("a2", "再搜索", ToolCall("t2", "Grep", "{}")),
            result("t2", "搜索结果"),
            answer("a3", "结论"),
        )

        val group = groupMessages(messages)[1] as MessageGroup.Process

        assertEquals(listOf("推理过程", "Read", "推理过程", "Grep"), group.steps.map { it.label })
        assertEquals("结论", group.finalText)
        assertEquals("文件内容", (group.steps[1] as ToolProcessStep).output)
        assertEquals("搜索结果", (group.steps[3] as ToolProcessStep).output)
    }

    @Test
    fun `工具调用之间的阶段性文字保留为步骤——只把最后一条文字当结论`() {
        val messages = listOf(
            user("u1"),
            think("a1", "先看文件", ToolCall("t1", "Read", "{}"), text = "我来看看"),
            result("t1", "文件内容"),
            think("a2", "再搜索", ToolCall("t2", "Grep", "{}"), text = "找到了两处"),
            result("t2", "搜索结果"),
            answer("a3", "结论"),
        )

        val group = groupMessages(messages)[1] as MessageGroup.Process

        assertEquals(
            listOf("推理过程", "阶段说明", "Read", "推理过程", "阶段说明", "Grep"),
            group.steps.map { it.label },
        )
        assertEquals("我来看看", (group.steps[1] as TextProcessStep).text)
        assertEquals("找到了两处", (group.steps[4] as TextProcessStep).text)
        assertEquals("结论", group.finalText)
    }

    @Test
    fun `步骤序列相同的两个回合——分组 key 不撞`() {
        val messages = listOf(
            user("u1"),
            think("a1", "想一想", ToolCall("t1", "Read", "{}")),
            result("t1", "内容一"),
            answer("a2", "答一"),
            user("u3"),
            think("a4", "再想想", ToolCall("t2", "Read", "{}")),
            result("t2", "内容二"),
            answer("a5", "答二"),
        )

        val groups = groupMessages(messages)

        val processes = groups.filterIsInstance<MessageGroup.Process>()
        assertEquals(2, processes.size)
        assertEquals(
            processes[0].steps.map { it.label },
            processes[1].steps.map { it.label },
        )
        val keys = groups.map { key(it) }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `回合刚结束的实时消息——带工具调用但没有工具结果也聚合为过程段`() {
        val messages = listOf(
            user("u1"),
            think("a1", "想一想", ToolCall("t1", "Read", "{}")),
        )

        val group = groupMessages(messages)[1] as MessageGroup.Process

        assertEquals(listOf("推理过程", "Read"), group.steps.map { it.label })
        assertEquals("", group.finalText)
    }

    @Test
    fun `用户消息与通知结束过程段——孤立工具结果单独成段`() {
        val messages = listOf(
            think("a1", "想一想", ToolCall("t1", "Read", "{}")),
            user("u2"),
            result("t9", "孤立输出"),
            notice("n1"),
        )

        val groups = groupMessages(messages)

        assertEquals(4, groups.size)
        assertEquals(listOf("推理过程", "Read"), (groups[0] as MessageGroup.Process).steps.map { it.label })
        assertTrue(groups[1] is MessageGroup.Single)
        val orphan = groups[2] as MessageGroup.Process
        assertEquals(listOf("工具调用"), orphan.steps.map { it.label })
        assertEquals("孤立输出", (orphan.steps[0] as ToolProcessStep).output)
        assertTrue(groups[3] is MessageGroup.Single)
    }

    private fun key(group: MessageGroup): String = when (group) {
        is MessageGroup.Single -> "m-${group.message.id}"
        is MessageGroup.Process -> group.key
    }
}
