package com.grandcouncil.remote.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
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

    // ---- tl2254：同 id 双条目（编辑改 URL 保存的脏数据）→ LazyColumn key 冲突崩溃
    // 破坏即红对偶：以下用例在旧 mergeByIdentity（身份键匹配不到即追加）下必红。

    @Test
    fun `改URL保存不产生同id双条目`() {
        val original = profile("http://192.168.218.161:18789")
        val edited = original.copy(baseUrl = "http://192.168.31.110:18789")
        val merged = ConnectionProfile.mergeByIdentity(listOf(original), edited)
        assertEquals(1, merged.size)
        assertEquals(original.id, merged[0].id)
        assertEquals("http://192.168.31.110:18789", merged[0].baseUrl)
    }

    @Test
    fun `同id脏数据经merge收敛为一条`() {
        val stale = profile("http://192.168.218.161:18789")
        val dup = stale.copy(baseUrl = "http://192.168.31.110:18789") // 同 id 不同 URL 的历史脏数据
        val merged = ConnectionProfile.mergeByIdentity(listOf(stale, dup), dup)
        assertEquals(1, merged.size)
        assertEquals(1, merged.map { it.id }.distinct().size)
    }

    @Test
    fun `同id脏数据经dedupe后id唯一`() {
        val stale = profile("http://a:1")
        val dup = stale.copy(baseUrl = "http://b:2")
        val other = profile("http://c:3")
        val deduped = ConnectionProfile.dedupeByIdentity(listOf(stale, dup, other))
        assertEquals(2, deduped.size)
        // id 全局唯一（无重复 id），合法条目 other 不受脏数据牵连
        assertEquals(deduped.size, deduped.map { it.id }.distinct().size)
    }

    // ---- tl2222 代理模式开关 ----

    @Test
    fun `代理模式默认开启`() {
        val p = profile("http://a:1")
        assertTrue(p.desktopProxyMode)
    }

    @Test
    fun `代理模式可关闭`() {
        val p = profile("http://a:1").copy(desktopProxyMode = false)
        assertFalse(p.desktopProxyMode)
    }

    @Test
    fun `旧配置无desktopProxyMode字段反序列化默认为true`() {
        // 旧配置 JSON 无 desktopProxyMode 字段（@Serializable 默认值向后兼容）
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val old = """{"id":"conn-1","name":"old","baseUrl":"http://a:1","agentType":"REASONIX","authMode":"NONE","token":"","password":"","color":"","timeoutMs":20000,"allowSelfSignedTls":false}"""
        val p = json.decodeFromString(ConnectionProfile.serializer(), old)
        assertTrue(p.desktopProxyMode) // 默认 true（代理模式）
    }

    @Test
    fun `代理模式不影响身份键`() {
        val a = profile("http://a:1").copy(desktopProxyMode = true)
        val b = profile("http://a:1").copy(desktopProxyMode = false)
        assertEquals(a.identityKey(), b.identityKey()) // 身份键只看 URL，不看模式
    }

    // ---- tl2327：网关根 base（根级端点 /tabs* 用，不带 /p/<projectId>/ 前缀）----

    @Test
    fun `normalizedRootBaseUrl——有 projectId 也不加 p 前缀`() {
        val p = profile("http://10.0.2.2:18789").copy(projectId = "global")
        assertEquals("http://10.0.2.2:18789/", p.normalizedRootBaseUrl())
        // 对照：项目级 base 才加前缀
        assertEquals("http://10.0.2.2:18789/p/global/", p.normalizedBaseUrl())
    }

    @Test
    fun `normalizedRootBaseUrl——补 scheme 保尾斜杠`() {
        assertEquals("https://abc-xyz.trycloudflare.com/", profile("abc-xyz.trycloudflare.com").normalizedRootBaseUrl())
        assertEquals("http://10.0.2.2:18998/", profile("10.0.2.2:18998").normalizedRootBaseUrl())
        assertEquals("http://a:1/", profile("http://a:1").normalizedRootBaseUrl())
    }

    @Test
    fun `normalizedRootBaseUrl——带路径保留路径（只去项目前缀）`() {
        // host.example.com 是 tunnel 域名形态 → 补 https（与 normalizedBaseUrl 同规则）
        assertEquals("https://host.example.com/serve/", profile("host.example.com/serve").normalizedRootBaseUrl())
    }

    // ---- tl2338：装新包丢连接配置——导入合并语义（导入不整表覆盖现存连接）----

    @Test
    fun `导入与现存按身份键合并——同 serve 不重复新增`() {
        val existing = profile("http://10.0.0.1:18789")
        val imported = profile("http://10.0.0.1:18789/").copy(token = "new-token")
        val merged = ConnectionProfile.mergeByIdentity(listOf(existing), imported)
        assertEquals(1, merged.size)
        assertEquals("new-token", merged.single().token)
    }

    @Test
    fun `导入不同 serve——追加不覆盖现存`() {
        val existing = profile("http://10.0.0.1:18789")
        val imported = profile("http://10.0.0.2:18789")
        val merged = ConnectionProfile.mergeByIdentity(listOf(existing), imported)
        assertEquals(2, merged.size)
    }

    @Test
    fun `导入空列表——现存连接不动`() {
        val existing = listOf(profile("http://10.0.0.1:18789"))
        var merged = existing
        emptyList<ConnectionProfile>().forEach { merged = ConnectionProfile.mergeByIdentity(merged, it) }
        assertEquals(existing, merged)
    }
}
