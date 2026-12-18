package com.grandcouncil.remote.repository

import com.grandcouncil.remote.agent.HistoryCursor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2329 历史增量合并验收矩阵（增量不得覆盖旧消息）。
 *
 * 核心缺陷现场：带 cursor 的增量响应只有新增几条，直接替换列表会让旧消息整屏消失。
 * 验收①：首读 4 条 → 空增量 → 新增 1 条 → reset 全量 2 条，屏幕可见数依次为 4、4、5、2。
 * 反例（验收④）：仅取增量消息覆盖列表必须失败（合并后长度 > 增量条数）。
 */
class HistoryMergeTest {

    private fun msg(content: String) = """{"role":"user","content":"$content"}"""

    private fun fullArray(vararg contents: String): String =
        contents.joinToString(",", "[", "]") { msg(it) }

    private fun delta(head: Int, cursor: String, reset: Boolean, vararg contents: String): String {
        val messages = contents.joinToString(",") { msg(it) }
        return """{"head":$head,"reset":$reset,"cursor":"$cursor","messages":[$messages]}"""
    }

    @Test
    fun `全量响应整体替换`() {
        val raw = fullArray("a", "b", "c", "d")
        val result = HistoryMerge.merge(raw, existing = emptyList(), cursor = null, responseCursorHeader = "v1:4:dd")
        assertTrue(result is HistoryMergeResult.Full)
        assertEquals(4, (result as HistoryMergeResult.Full).messages.size)
    }

    @Test
    fun `增量追加不覆盖旧消息`() {
        // 已有 4 条前缀，增量 1 条 → 合并后 5 条（旧 4 条保留）
        val existing = HistoryMerge.parseMessages(fullArray("a", "b", "c", "d"))
        val cursor = HistoryCursor(4, "dd")
        val raw = delta(4, "ee", false, "e")
        val result = HistoryMerge.merge(raw, existing, cursor, "v1:5:ee")
        assertTrue(result is HistoryMergeResult.Delta)
        val merged = (result as HistoryMergeResult.Delta).merged
        // 反例保护：合并后长度必须 > 增量条数（不覆盖旧消息）
        assertEquals(5, merged.size)
        assertEquals("a", merged.first().content)
        assertEquals("e", merged.last().content)
    }

    @Test
    fun `空增量保留全部旧消息`() {
        val existing = HistoryMerge.parseMessages(fullArray("a", "b", "c", "d"))
        val cursor = HistoryCursor(4, "dd")
        val raw = delta(4, "dd", false) // 空 messages
        val result = HistoryMerge.merge(raw, existing, cursor, "v1:4:dd")
        assertTrue(result is HistoryMergeResult.Delta)
        assertEquals(4, (result as HistoryMergeResult.Delta).merged.size)
    }

    @Test
    fun `前缀不符需回读全量`() {
        val existing = HistoryMerge.parseMessages(fullArray("a", "b", "c", "d"))
        val cursor = HistoryCursor(4, "dd")
        // head 与既有前缀长度不符（3 != 4）→ 前缀不符
        val raw = delta(3, "xx", false, "e")
        val result = HistoryMerge.merge(raw, existing, cursor, "v1:4:dd")
        assertTrue(result is HistoryMergeResult.NeedFullReload)
    }

    @Test
    fun `reset 全量替换旧消息`() {
        val existing = HistoryMerge.parseMessages(fullArray("a", "b", "c", "d"))
        val cursor = HistoryCursor(4, "dd")
        val raw = delta(2, "zz", true, "x", "y") // reset=true 全量 2 条
        val result = HistoryMerge.merge(raw, existing, cursor, "v1:2:zz")
        // reset 走 Full（整体替换）→ 屏幕可见 2 条
        assertTrue(result is HistoryMergeResult.Full)
        assertEquals(2, (result as HistoryMergeResult.Full).messages.size)
    }

    @Test
    fun `解析顶层数组与 envelope`() {
        assertTrue(HistoryMerge.isDeltaEnvelope(delta(0, "c", false)))
        assertTrue(!HistoryMerge.isDeltaEnvelope(fullArray("a")))
        assertEquals(3, HistoryMerge.parseMessages(fullArray("a", "b", "c")).size)
    }

    @Test
    fun `顺序保序不排序`() {
        val existing = HistoryMerge.parseMessages(fullArray("m1", "m2"))
        val raw = delta(2, "c", false, "m3")
        val result = HistoryMerge.merge(raw, existing, HistoryCursor(2, "c"), "v1:3:c")
        val merged = (result as HistoryMergeResult.Delta).merged
        assertEquals(listOf("m1", "m2", "m3"), merged.map { it.content })
    }
}
