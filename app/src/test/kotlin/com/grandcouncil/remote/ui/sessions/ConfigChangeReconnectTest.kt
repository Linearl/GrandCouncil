package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.connection.AuthMode
import com.grandcouncil.remote.connection.ConnectionProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * tl2340：配置修改即时生效——生效性变更判定（[ConnectionProfile.isEffectivelyDifferentFrom]）。
 *
 * 判据：参与请求构造/事件流的连接字段任一变更 = 需断开重连；纯展示元数据变更 = 不重连。
 * 破坏即红：漏判任一连接字段（改了配置却不断开重连，回到 tl2340 现场）即红。
 */
class ConfigChangeReconnectTest {

    private fun base() = ConnectionProfile(
        id = "c1",
        name = "本机",
        baseUrl = "http://100.66.1.2:18789",
        authMode = AuthMode.TOKEN,
        token = "tok-1",
        timeoutMs = 20_000L,
        desktopProxyMode = true,
    )

    @Test
    fun `同一配置——不触发重连`() {
        assertFalse(base().isEffectivelyDifferentFrom(base()))
    }

    @Test
    fun `改 baseUrl——触发重连`() {
        assertTrue(base().isEffectivelyDifferentFrom(base().copy(baseUrl = "http://10.0.0.1:18789")))
    }

    @Test
    fun `改 token——触发重连`() {
        assertTrue(base().isEffectivelyDifferentFrom(base().copy(token = "tok-2")))
    }

    @Test
    fun `改 authMode——触发重连`() {
        assertTrue(base().isEffectivelyDifferentFrom(base().copy(authMode = AuthMode.NONE)))
    }

    @Test
    fun `改 desktopProxyMode——触发重连（数据流切换）`() {
        assertTrue(base().isEffectivelyDifferentFrom(base().copy(desktopProxyMode = false)))
    }

    @Test
    fun `改 projectId——触发重连（路由前缀变）`() {
        assertTrue(base().isEffectivelyDifferentFrom(base().copy(projectId = "proj-a")))
    }

    @Test
    fun `改 timeoutMs——触发重连`() {
        assertTrue(base().isEffectivelyDifferentFrom(base().copy(timeoutMs = 45_000L)))
    }

    @Test
    fun `只改 name——不触发重连（纯展示元数据）`() {
        assertFalse(base().isEffectivelyDifferentFrom(base().copy(name = "客厅平板")))
    }

    @Test
    fun `只改 color——不触发重连（纯展示元数据）`() {
        assertFalse(base().isEffectivelyDifferentFrom(base().copy(color = "amber")))
    }
}
