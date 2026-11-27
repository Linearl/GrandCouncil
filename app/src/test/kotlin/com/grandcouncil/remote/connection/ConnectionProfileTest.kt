package com.grandcouncil.remote.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 任务 542：连接身份键归一化——同一 serve 只算一台设备。
 * 验收用例直接取自任务正文的等价类清单。
 */
class ConnectionProfileTest {

    private fun profile(baseUrl: String) = ConnectionProfile(
        id = ConnectionProfile.newId(),
        name = "test",
        baseUrl = baseUrl,
    )

    @Test
    fun `尾斜杠不改变身份`() {
        assertEquals(
            profile("http://a:1").identityKey(),
            profile("http://a:1/").identityKey(),
        )
    }

    // ---- tl1539：无 scheme 的手填地址补 scheme 的规则（裸公网域名 → https，其余 → http）

    @Test
    fun `裸 tunnel 域名补 https`() {
        assertEquals("https://abc-xyz.trycloudflare.com/", profile("abc-xyz.trycloudflare.com").normalizedBaseUrl())
        assertEquals("https://abc-xyz.trycloudflare.com/", profile("https://abc-xyz.trycloudflare.com").normalizedBaseUrl())
        assertEquals("https://tunnel.example.com/", profile("tunnel.example.com/").normalizedBaseUrl())
    }

    @Test
    fun `裸 IP 与带端口的内网写法保持 http 不回退`() {
        assertEquals("http://10.0.2.2:18998/", profile("10.0.2.2:18998").normalizedBaseUrl())
        assertEquals("http://10.0.2.2:18998/", profile("http://10.0.2.2:18998").normalizedBaseUrl())
        assertEquals("http://mypc:18789/", profile("mypc:18789").normalizedBaseUrl())
    }

    @Test
    fun `localhost 与 local 域名保持 http`() {
        assertEquals("http://localhost/", profile("localhost").normalizedBaseUrl())
        assertEquals("http://mypc.local/", profile("mypc.local").normalizedBaseUrl())
    }

    @Test
    fun `带路径的裸 tunnel 域名补 https 且路径保留`() {
        assertEquals("https://host.example.com/serve/", profile("host.example.com/serve").normalizedBaseUrl())
    }

    @Test
    fun `两段内网样式的裸域名保持 http（规则的边界）`() {
        assertEquals("http://host.example/serve/", profile("host.example/serve").normalizedBaseUrl())
    }

    // ---- tl1539：保存时归一化 scheme（normalizeScheme——只补 scheme，不动尾斜杠与前缀）

    @Test
    fun `normalizeScheme——裸 tunnel 域名补 https 其余补 http`() {
        assertEquals("https://abc-xyz.trycloudflare.com", ConnectionProfile.normalizeScheme("abc-xyz.trycloudflare.com"))
        assertEquals("https://abc-xyz.trycloudflare.com", ConnectionProfile.normalizeScheme(" abc-xyz.trycloudflare.com "))
        assertEquals("http://10.0.2.2:18998", ConnectionProfile.normalizeScheme("10.0.2.2:18998"))
        assertEquals("http://localhost", ConnectionProfile.normalizeScheme("localhost"))
    }

    @Test
    fun `normalizeScheme——已有 scheme 原样保留`() {
        assertEquals("http://a:1", ConnectionProfile.normalizeScheme("http://a:1"))
        assertEquals("https://t.example.com", ConnectionProfile.normalizeScheme("https://t.example.com"))
        assertEquals("", ConnectionProfile.normalizeScheme(""))
    }


    @Test
    fun `host 大小写不改变身份`() {
        assertEquals(
            profile("http://A:1").identityKey(),
            profile("http://a:1").identityKey(),
        )
    }

    @Test
    fun `http 默认端口 80 省略`() {
        assertEquals(
            profile("http://a:80").identityKey(),
            profile("http://a").identityKey(),
        )
    }

    @Test
    fun `https 默认端口 443 省略`() {
        assertEquals(
            profile("https://a:443").identityKey(),
            profile("https://a").identityKey(),
        )
    }

    @Test
    fun `scheme 不同身份不同`() {
        assertNotEquals(
            profile("http://a").identityKey(),
            profile("https://a").identityKey(),
        )
    }

    @Test
    fun `无 scheme 视作 http`() {
        assertEquals(
            profile("a:1").identityKey(),
            profile("http://a:1").identityKey(),
        )
    }

    @Test
    fun `路径不参与设备身份`() {
        assertEquals(
            profile("http://a:1/").identityKey(),
            profile("http://a:1/some/path").identityKey(),
        )
    }

    @Test
    fun `非默认端口保留`() {
        assertEquals(
            "http://10.0.2.2:18789",
            profile("http://10.0.2.2:18789/").identityKey(),
        )
    }

    @Test
    fun `去重保留首条合并更新保留原id`() {
        val first = profile("http://a:1")
        val second = profile("http://a:1/")
        val third = profile("http://b:2")
        val merged = ConnectionProfile.dedupeByIdentity(listOf(first, second, third))
        assertEquals(2, merged.size)
        assertEquals(first.id, merged[0].id)

        val updated = ConnectionProfile.mergeByIdentity(listOf(first, third), second)
        assertEquals(2, updated.size)
        assertEquals(first.id, updated[0].id)
        assertEquals("http://a:1/", updated[0].baseUrl)
    }

    @Test
    fun `merge 新地址追加`() {
        val first = profile("http://a:1")
        val added = profile("https://b:2")
        val merged = ConnectionProfile.mergeByIdentity(listOf(first), added)
        assertEquals(2, merged.size)
        assertEquals(added.id, merged[1].id)
    }
}
