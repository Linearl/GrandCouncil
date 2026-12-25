package com.grandcouncil.remote.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2479：关于区构建信息（[aboutLine]）。
 *
 * 根因（tl2479）：fork 纪律「版本号不自增」→ versionName 恒 0.1.13，关于区永远显示
 * `v0.1.13`，无法辨识装机构建的新旧。修复=构建时注入 BUILD_STAMP（日期-短 sha）。
 *
 * 破坏即红：去掉 buildConfigField 注入 → A1/A3 用例红（文案无构建戳段）；
 * 把 aboutLine 改回只显版本号 → 同样红。
 */
class AboutLineTest {

    @Test
    fun `A1 显示构建戳——版本号 构建戳 许可证三段齐全`() {
        val line = aboutLine("0.1.13", "20261225-abc1234")
        assertEquals("GrandCouncil v0.1.13 · 20261225-abc1234 · AGPL-3.0", line)
    }

    @Test
    fun `A2 降级不崩——无 git 环境构建戳为 unknown 仍可见`() {
        val line = aboutLine("0.1.13", "unknown")
        assertTrue("应含降级占位：$line", line.contains("unknown"))
        assertEquals("GrandCouncil v0.1.13 · unknown · AGPL-3.0", line)
    }

    @Test
    fun `A2 空构建戳兜底——不渲染空串导致新旧不可辨`() {
        val line = aboutLine("0.1.13", "   ")
        assertTrue("空戳应兜底 unknown：$line", line.contains("unknown"))
    }

    @Test
    fun `A4 既有不回归——versionName 读取失败仍显示 v 不崩`() {
        val line = aboutLine("", "20261225-abc1234")
        assertTrue("空版本号应保持 v 前缀：$line", line.startsWith("GrandCouncil v"))
    }

    @Test
    fun `A5 可辨识性——同版本号不同构建戳，文案不同`() {
        val a = aboutLine("0.1.13", "20261225-aaa1111")
        val b = aboutLine("0.1.13", "20261226-bbb2222")
        assertTrue("不同构建戳应产出不同文案", a != b)
    }

    @Test
    fun `A3 破坏即红——默认构建戳来自 BuildConfig，缺失时不会抛`() {
        // 默认参数走 BuildConfig.BUILD_STAMP（构建期注入）；这里只断言不崩、格式成形
        val line = aboutLine("0.1.13")
        assertTrue("应形如 GrandCouncil vX · Y · AGPL-3.0：$line", line.startsWith("GrandCouncil v0.1.13 · "))
        assertTrue("应含许可证段：$line", line.endsWith(" · AGPL-3.0"))
    }
}
