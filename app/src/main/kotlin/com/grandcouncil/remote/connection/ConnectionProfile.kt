package com.grandcouncil.remote.connection

import com.grandcouncil.remote.model.AgentType
import kotlinx.serialization.Serializable

/**
 * 连接配置：对 App 透明——无论哪种组网方式，
 * App 只按 Base URL 发起 HTTP/SSE，穿透差异全在 URL 层面。
 */
@Serializable
data class ConnectionProfile(
    val id: String,
    val name: String,
    val agentType: AgentType = AgentType.REASONIX,
    /** 组网方式提示（元数据，可空）：不参与请求构造，仅用于帮助文案与列表展示；
     *  手填地址可不选（tl964 G2：新建连接不强制选组网类型） */
    val type: ConnectionType? = null,
    /** http(s)://host:port，如 https://xxx.iepose.cn / http://100.x.x.x:18789 */
    val baseUrl: String,
    val authMode: AuthMode = AuthMode.NONE,
    /** 网关项目路由前缀（单入口网关场景）：非空时 baseUrl 拼接 /p/<projectId>/ */
    val projectId: String? = null,
    // TODO(M2 安全基线)：token/password 迁移到 Android Keystore/EncryptedSharedPreferences，
    //  禁止明文落盘（第 3 条）
    val token: String = "",
    val password: String = "",
    /** serve pool 项目颜色（来自 /manifest color），用于会话列表着色 */
    val color: String = "",
    val timeoutMs: Long = 20_000L,
    // TODO(M2)：自签名 TLS 开关——需自定义 TrustManager（穿透域名证书可选）
    val allowSelfSignedTls: Boolean = false,
    /**
     * tl2476：配置启用/禁用开关（用户 20261225 点名缺口）。
     * 禁用的配置不参与刷新/新建会话/设备下拉，配置行灰显标注「已禁用」——
     * 坏配置可临时禁用规避（否则任一配置失败即聚合 error，好配置的数据被渲染挡死）。
     * 缺省 true：DataStore 旧数据无此键时序列化取默认值，行为与升级前一致（验收 A4）。
     */
    val enabled: Boolean = true,
    // tl2372: desktopProxyMode 已移除（恒代理，全面代理化——旧配置中的该字段被 kotlinx.serialization 忽略）
) {
    /** 规范化 baseUrl：补 scheme、确保以斜杠结尾（Retrofit 要求）。
     *  补 scheme 的规则（tl1539）：无 scheme 的输入里，「公网域名」形态
     *  （host 含字母、无端口、非 localhost 或 local 后缀、至少两段）按 tunnel 域名补 https；
     *  Cloudflare tunnel、ngrok 一类只收 https，补成 http 会直接失败；
     *  其余（裸 IP、host 加端口的内网写法、单段主机名）保持 http（LAN 直连习惯，不回退）。
     *  桌面端「复制连接、扫码」产出的 URL 自带 scheme，不走这条分支。 */
    fun normalizedBaseUrl(): String {
        var url = baseUrl.trim()
        if (!projectId.isNullOrBlank()) {
            val prefix = "/p/" + projectId.trim().trim('/')
            url = url.trimEnd('/') + prefix + "/"
        }
        return normalizeRoot(url)
    }

    /**
     * tl2327 网关**根** base：不带 `/p/<projectId>/` 前缀的规范化地址（只补 scheme、保尾斜杠）。
     *
     * 根级端点（`/tabs`、`/tabs/open`、`/tabs/events`、`/tabs/<id>/<action>`）挂在网关根上，
     * 必须用它——用 [normalizedBaseUrl]（带 `/p/<projectId>/`）会请求到
     * `GET /p/<projectId>/tabs/events`，网关不代理该路径，返回 501（15s 重连循环）。
     * 项目级端点（`/p/<id>/history`、`/p/<id>/inbox/items`）继续用 [normalizedBaseUrl]。
     */
    fun normalizedRootBaseUrl(): String = normalizeRoot(baseUrl.trim())

    /** [normalizedBaseUrl]/[normalizedRootBaseUrl] 共用的规范化：补 scheme + 确保尾斜杠。 */
    private fun normalizeRoot(url: String): String {
        if (url.isEmpty()) return url
        var u = normalizeScheme(url)
        if (!u.endsWith("/")) u = "$u/"
        return u
    }

    /**
     * 连接身份键（任务 542）：baseUrl 归一化后的比较键——同一 serve 只算一台设备。
     * 规则：scheme 与 host 小写、去尾斜杠与路径、默认端口省略、
     * 保留 scheme 语义（http 不等于 https）。projectId 不参与（运行时注入的路由前缀）。
     */
    fun identityKey(): String {
        var url = baseUrl.trim()
        if (url.isEmpty()) return url
        val scheme: String
        val rest: String
        when {
            url.startsWith("http://") -> { scheme = "http"; rest = url.removePrefix("http://") }
            url.startsWith("https://") -> { scheme = "https"; rest = url.removePrefix("https://") }
            else -> { scheme = "http"; rest = url }
        }
        // 去尾斜杠与路径（设备身份只看 host 和端口；/p 前缀是运行时拼接的）
        var hostPort = rest.trimEnd('/').substringBefore('/')
        val host: String
        var port: String? = null
        val colon = hostPort.lastIndexOf(':')
        if (colon > hostPort.lastIndexOf(']')) {
            host = hostPort.substring(0, colon)
            port = hostPort.substring(colon + 1).takeIf { it.isNotEmpty() }
        } else {
            host = hostPort
        }
        if ((scheme == "http" && port == "80") || (scheme == "https" && port == "443")) {
            port = null
        }
        return "$scheme://${host.lowercase()}${if (port != null) ":$port" else ""}"
    }

    companion object {
        fun newId(): String = "conn-${java.util.UUID.randomUUID()}"

        /**
         * tl1539：补 scheme（只补 scheme，不动尾斜杠与 /p 前缀——后者由 [normalizedBaseUrl] 在请求时拼）。
         * 无 scheme 的输入里，「公网域名」形态（host 含字母、无端口、非 localhost 且非 local 后缀、
         * 至少两段域名）按 tunnel 域名补 https；其余补 http。
         * 保存时归一化：连接卡展示、身份键、请求三方看到同一个 URL——只归一化在请求时的话，
         * 卡片上永远是用户手填的原值，用户无法确认连接会走 https。
         */
        internal fun normalizeScheme(url: String): String {
            val u = url.trim()
            if (u.isEmpty() || u.startsWith("http://") || u.startsWith("https://")) return u
            return if (looksLikeTunnelHost(u)) "https://$u" else "http://$u"
        }

        /**
         * tl1539：无 scheme 的输入里，什么样算「tunnel 公网域名」（补 https）？
         * host 含字母（排除裸 IP）、不带端口（排除 host 加端口的写法）、
         * 非 localhost 且非 local 后缀（局域网语义）、至少两段域名。
         * 桌面端「复制连接、扫码」产出的 URL 自带 scheme，不走这条启发式。
         */
        internal fun looksLikeTunnelHost(url: String): Boolean {
            val host = url.substringBefore('/').substringBefore(':')
            if (host.isEmpty() || !host.any { it.isLetter() }) return false
            if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return false
            return host.count { it == '.' } >= 2
        }

        /**
         * 按身份键去重（任务 542）：同一 serve 只保留最早创建的一条。
         * tl2254：同 id 双条目（编辑改 URL 保存产生的脏数据）一并按 id 去重保留首个——
         * 两条同 id 进 LazyColumn 会撞 key 崩溃（Key "…" was already used）。
         */
        fun dedupeByIdentity(profiles: List<ConnectionProfile>): List<ConnectionProfile> {
            val seenId = mutableSetOf<String>()
            val seenKey = mutableSetOf<String>()
            return profiles.filter { seenId.add(it.id) && seenKey.add(it.identityKey()) }
        }

        /**
         * 合并保存（任务 542）：身份键相同的条目被更新（保留原 id），否则追加。
         * tl2254：编辑改 URL 时新旧身份键不同，原逻辑走追加分支产出同 id 双条目 →
         * LazyColumn key 冲突崩溃。修法：身份键匹配不到再按 id 兜底（改 URL 的仍是
         * 同一条目，替换不追加）；替换后过滤其余同 id 残留（清历史脏数据）。
         */
        fun mergeByIdentity(
            current: List<ConnectionProfile>,
            profile: ConnectionProfile,
        ): List<ConnectionProfile> {
            val key = profile.identityKey()
            val existing = current.firstOrNull { it.identityKey() == key }
                ?: current.firstOrNull { it.id == profile.id }
            if (existing == null) return current + profile
            val merged = profile.copy(id = existing.id)
            val seenId = mutableSetOf<String>()
            return current
                .map { if (it.id == existing.id) merged else it }
                .filter { seenId.add(it.id) }
        }
    }
}

/** serve 认证模式（auth_mode = none | token | password） */
@Serializable
enum class AuthMode(val label: String) {
    NONE("无认证"),
    TOKEN("Token"),
    PASSWORD("密码"),
}
