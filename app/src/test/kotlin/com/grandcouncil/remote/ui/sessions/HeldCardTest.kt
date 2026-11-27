package com.grandcouncil.remote.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「已在手机上使用」卡片的收拢规则（[heldCardCollapsed]）。
 *
 * 用户 20261127 定：这张卡片一直挂在画面中央容易误触「交还给电脑」。先在中央显示约 3 秒，
 * 然后收拢成右上角的小图标；点图标才回到画面中央；再点一下收起——不会一直悬挂。
 */
class HeldCardTest {

    @Test
    fun `刚持有——卡片展开在画面中央`() {
        assertEquals(false, heldCardCollapsed(current = true, HeldCardEvent.HELD))
        assertEquals(false, heldCardCollapsed(current = false, HeldCardEvent.HELD))
    }

    @Test
    fun `显示满 3 秒——收拢成右上角的小图标`() {
        assertEquals(true, heldCardCollapsed(current = false, HeldCardEvent.AUTO_COLLAPSE))
    }

    @Test
    fun `收拢时点图标——回到画面中央`() {
        assertEquals(false, heldCardCollapsed(current = true, HeldCardEvent.ICON_TAPPED))
    }

    @Test
    fun `展开时再点图标——收起，不会一直悬挂`() {
        assertEquals(true, heldCardCollapsed(current = false, HeldCardEvent.ICON_TAPPED))
    }

    @Test
    fun `收拢前在中央停留的时间约 3 秒`() {
        val ms = HELD_CARD_AUTO_COLLAPSE_MS
        assertTrue("应为 2.5~3.5 秒，实际 $ms 毫秒", ms in 2_500L..3_500L)
    }
}
