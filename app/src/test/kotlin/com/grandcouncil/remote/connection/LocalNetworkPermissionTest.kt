package com.grandcouncil.remote.connection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地网络权限的目标判定（[LocalNetworkPermission.isLocalAddress]）。
 *
 * 背景：Android 17 起 targetSdk ≥ 37 的应用访问局域网地址需 ACCESS_LOCAL_NETWORK，未授权
 * 时连接表现为超时；判定偏宽会对公网地址多余弹窗，偏窄会让局域网连接静默超时。
 */
class LocalNetworkPermissionTest {

    @Test
    fun `私网 链路本地 回环 本地主机名属于本地网络`() {
        listOf(
            "192.168.31.111", "10.222.222.1", "10.0.2.2", "172.16.0.1", "172.31.255.254",
            "169.254.10.9", "127.0.0.1", "localhost", "printer.local", "dev.localhost",
            "::1", "fe80::1a2b%wlan0", "[fe80::1]", "fd00::5", "[fc00::1]",
        ).forEach {
            assertTrue(it, LocalNetworkPermission.isLocalAddress(it))
        }
    }

    @Test
    fun `公网地址 普通域名 隧道网段不属于本地网络`() {
        listOf(
            "8.8.8.8", "223.5.5.5", "172.32.0.1", "172.15.0.1", "192.169.1.1",
            "100.103.133.25", "example.com", "trycloudflare.com",
            "2001:db8::1", "2606:4700::6810:84e5", "fec0::1",
        ).forEach {
            assertFalse(it, LocalNetworkPermission.isLocalAddress(it))
        }
    }

    @Test
    fun `非 IP 的畸形输入不判为本地网络`() {
        listOf("", "192.168.1", "192.168.1.x.2", "999.168.1.1", "  ").forEach {
            assertFalse("[$it]", LocalNetworkPermission.isLocalAddress(it))
        }
    }

    @Test
    fun `连接地址判定——带协议头与不带协议头都认得出主机`() {
        assertTrue(LocalNetworkPermission.isLocalTarget("http://192.168.31.111:18789"))
        assertTrue(LocalNetworkPermission.isLocalTarget(" 192.168.31.111:18789 "))
        assertTrue(LocalNetworkPermission.isLocalTarget("http://[fd00::5]:18789"))
        assertFalse(LocalNetworkPermission.isLocalTarget("https://example.com"))
        assertFalse(LocalNetworkPermission.isLocalTarget(""))
    }
}
