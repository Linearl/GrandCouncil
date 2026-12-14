package com.grandcouncil.remote.connection

import com.grandcouncil.remote.api.HttpClientFactory
import com.grandcouncil.remote.api.dto.CapabilitiesDto
import com.grandcouncil.remote.repository.SessionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import retrofit2.HttpException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * 连接测试诊断（任务 7 四层 + 20261213 公网诊断版重排）：
 * 0a. 公网HTTP（国内 204 探测点——信息层，不阻断不计入保存门）
 * 0b. 公网TCP（223.5.5.5:443 裸 socket，镜像局域网层形态——信息层）
 * 0c. 路由出口（系统为该目标挑的源 IP，WiFi/蜂窝一目了然——信息层）
 * 1.  网络可达（TCP 连通，12s 交互快超时——坏 IP 快速失败）
 * 2.  认证（HTTP 401/403，区分"未发凭据"与"被拒"）
 * 3.  协议握手（GET /status 确认是 serve）
 * 4.  能力探测（GET /capabilities——能力清单展示 + 协议兼容警告；信息层，永不判失败）
 *
 * 信息层旧版教训：原第 0 层用 google gstatic——国内网络常态不通，而失败被静默降级为
 * 「未验证」仍打绿勾，读数不可靠。诊断版公网层换国内探测点并如实显示 ✓/✗。
 *
 * 失败文案"人话化"：URL 格式错 / 设备无网 / 主机不可达 / TLS / 超时 / 认证失败 / 非 serve。
 */
class ConnectionTester(
    // 复用底层 capabilities() API（任务 7）：与 540 派生入口同一探测通道，行为一致
    private val repository: SessionRepository = SessionRepository(),
    // Android 17+：局域网目标必查本地网络权限（未授权时连接只会超时）；默认视为已持有
    //（低版本系统 / targetSdk < 37 由平台隐式授予）
    private val localNetworkGranted: () -> Boolean = { true },
) {

    sealed class Step(val title: String) {
        data object PublicHttp : Step("公网HTTP")
        data object PublicSocket : Step("公网TCP")
        data object Route : Step("路由出口")
        data object Network : Step("网络可达")
        data object Authentication : Step("认证")
        data object Handshake : Step("协议握手")
        data object Capabilities : Step("能力探测")
    }

    data class TestResult(
        val step: Step,
        val success: Boolean,
        val message: String,
        val detail: String? = null,
        /** 任务 7：警示态——连接可用但能力受限（旧 serve / 探测失败 / 协议偏差）。
         *  计入通过（不阻断保存与向导），UI 用警示色与纯通过区分。 */
        val warn: Boolean = false,
        /** 20261213 公网诊断版：false=信息层（公网对照/路由出口）——如实显示 ✓/✗，
         *  但不计入保存门（手机没公网不该拦一个局域网连接的保存）。 */
        val blocking: Boolean = true,
    )

    /** 交互式测试超时（12s，opencode-mobile 教训：业务超时 30s 是首启流失元凶） */
    private val interactiveTimeoutMs = 12_000L

    /**
     * 依次执行诊断层 + 连接层，返回全部结果（逐层实时回调 [onResult]）。
     * 信息层（公网对照/路由出口）失败不中断后续层——诊断价值恰恰在失败对照；
     * 连接层（TCP → 认证/握手）失败即停；能力探测层永不判失败。
     */
    suspend fun test(
        profile: ConnectionProfile,
        onResult: suspend (TestResult) -> Unit = {},
    ): List<TestResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<TestResult>()

        // ---- 信息层 0a：公网HTTP（国内 204 探测点） ----
        val pubHttp = testPublicHttp()
        results += pubHttp
        onResult(pubHttp)

        // ---- 信息层 0b：公网TCP（223.5.5.5:443，裸 socket 形态与局域网层同构） ----
        val pubSocket = testPublicSocket()
        results += pubSocket
        onResult(pubSocket)

        // ---- 信息层 0c：路由出口（系统为该目标挑的源 IP） ----
        val parsedUrl: URI? = try { URI(profile.normalizedBaseUrl()) } catch (e: Exception) { null }
        val routeHost = parsedUrl?.host
        if (parsedUrl != null && routeHost != null) {
            val routePort = parsedUrl.port.takeIf { it > 0 }
                ?: if (parsedUrl.scheme == "https") 443 else 80
            val route = testRoute(routeHost, routePort)
            results += route
            onResult(route)
        }

        // ---- 连接层 1：TCP 连通 ----
        val tcpResult = testTcp(profile)
        results += tcpResult
        onResult(tcpResult)
        if (!tcpResult.success) return@withContext results

        // ---- 连接层 2+3：带凭据请求 GET /status ----
        val httpResult = testHandshake(profile)
        results += httpResult
        onResult(httpResult)
        if (!httpResult.success) return@withContext results

        // ---- 信息层 4：能力探测（GET /capabilities，永不判失败） ----
        val capResult = testCapabilities(profile)
        results += capResult
        onResult(capResult)

        results
    }

    /** 公网HTTP 探测：国内 204 端点（小米连通性探测；google gstatic 在国内网络常态不可达） */
    private fun testPublicHttp(): TestResult {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("http://connect.rom.miui.com/generate_204")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (response.code == 204) {
                    TestResult(Step.PublicHttp, true, "公网HTTP正常（国内探测点 204）", blocking = false)
                } else {
                    TestResult(Step.PublicHttp, false, "公网HTTP异常（HTTP ${response.code}）", blocking = false)
                }
            }
        } catch (e: Exception) {
            TestResult(
                Step.PublicHttp, false,
                "公网HTTP不通（${e.message?.take(50) ?: e.javaClass.simpleName}）——手机当前可能没有任何可用网络",
                blocking = false,
            )
        }
    }

    /** 公网TCP 探测：223.5.5.5:443（阿里 DNS）；成功时报本机出口 IP */
    private fun testPublicSocket(): TestResult {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("223.5.5.5", 443), 5_000)
                val local = socket.localAddress.hostAddress ?: "未知"
                TestResult(Step.PublicSocket, true, "公网TCP正常（本机出口 $local）", blocking = false)
            }
        } catch (e: Exception) {
            TestResult(
                Step.PublicSocket, false,
                "公网TCP不通（${e.message?.take(50) ?: e.javaClass.simpleName}）",
                blocking = false,
            )
        }
    }

    /**
     * 路由出口探测：UDP connect 不发包但触发系统选路，localAddress 即系统为该目标
     * 挑的源 IP——直接回答「GC 的流量走的是 WiFi 网卡还是蜂窝网卡」。
     */
    private fun testRoute(host: String, port: Int): TestResult {
        val source = try {
            java.net.DatagramSocket().use { ds ->
                ds.connect(InetSocketAddress(host, port))
                ds.localAddress.hostAddress
            }
        } catch (e: Exception) {
            null
        }
        return if (source.isNullOrBlank() || source == "0.0.0.0") {
            TestResult(Step.Route, false, "系统没有到 $host:$port 的路由（无可用出口）", blocking = false)
        } else {
            val hint = when {
                source.startsWith("192.168.") -> "（WiFi 局域网网卡）"
                source.startsWith("127.") -> "（本机回环）"
                else -> "（非 192.168.x——流量不在 WiFi 网卡上！多为蜂窝出口）"
            }
            TestResult(Step.Route, true, "到目标的出口 IP：$source $hint", blocking = false)
        }
    }

    /** 该连接目标是否受本地网络权限管控（Android 17+ 且目标是局域网地址） */
    private fun requiresLocalNetworkPermission(profile: ConnectionProfile): Boolean =
        LocalNetworkPermission.isEnforcedOnThisDevice() &&
            LocalNetworkPermission.isLocalTarget(profile.normalizedBaseUrl())

    private fun testTcp(profile: ConnectionProfile): TestResult {
        val url = profile.normalizedBaseUrl()
        val parsed = try {
            URI(url)
        } catch (e: Exception) {
            return TestResult(Step.Network, false, "地址格式无效，请检查是否以 http(s):// 开头", e.message)
        }
        val host = parsed.host ?: return TestResult(Step.Network, false, "地址缺少主机名（示例：http://192.168.1.100:18789）")
        val port = if (parsed.port > 0) parsed.port else if (parsed.scheme == "https") 443 else 80
        val timeoutMs = interactiveTimeoutMs.coerceIn(1000L, 30_000L).toInt()

        // Android 17+：局域网目标缺 ACCESS_LOCAL_NETWORK 时平台静默丢包、连接只会超时——
        // 直接给可行动的指引，省掉 12s 等待（编辑器里点「测试」会先走授权弹窗，见 ConnectionScreen）
        if (requiresLocalNetworkPermission(profile) && !localNetworkGranted()) {
            return TestResult(
                Step.Network, false,
                "缺少「附近设备」权限——Android 17 起应用访问局域网设备需要授权。" +
                    "请到 系统设置 → 应用 → GrandCouncil → 权限 → 附近设备 设为允许后重试",
            )
        }

        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                TestResult(Step.Network, true, "TCP 连接成功（$host:$port）")
            }
        } catch (e: java.net.ConnectException) {
            TestResult(
                Step.Network, false,
                "无法连接 $host:$port——检查 serve 是否启动、穿透隧道是否开启、地址端口是否正确",
            )
        } catch (e: java.net.SocketTimeoutException) {
            TestResult(
                Step.Network, false,
                "连接超时（${timeoutMs}ms）——主机可能不在线或防火墙拦截",
            )
        } catch (e: java.net.UnknownHostException) {
            TestResult(
                Step.Network, false,
                "主机名无法解析：$host——检查地址拼写（或试试 IP 直连）",
            )
        } catch (e: Exception) {
            TestResult(Step.Network, false, "连接失败：${e.message?.take(80) ?: e.javaClass.simpleName}")
        }
    }

    private suspend fun testHandshake(profile: ConnectionProfile): TestResult {
        val client = HttpClientFactory.createOkHttp(profile.copy(timeoutMs = interactiveTimeoutMs))
        val request = Request.Builder()
            .url(profile.normalizedBaseUrl() + "status")
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 401 || response.code == 403 -> TestResult(
                        Step.Authentication, false,
                        if (profile.authMode == AuthMode.NONE) {
                            "服务端已开启认证（HTTP ${response.code}），但此连接未配置凭据——请在认证方式中选择 Token/密码"
                        } else {
                            "认证被拒绝（HTTP ${response.code}）——请检查 token/密码是否正确"
                        },
                    )

                    !response.isSuccessful -> TestResult(
                        Step.Handshake, false,
                        "HTTP ${response.code}——服务异常，请检查 serve 是否正常运行",
                    )

                    else -> {
                        val body = response.body?.string().orEmpty()
                        if (body.contains("\"label\"") || body.contains("\"plan\"")) {
                            TestResult(Step.Handshake, true, "连接成功，已确认 Reasonix serve")
                        } else {
                            TestResult(
                                Step.Handshake, false,
                                "端口有 HTTP 服务但不是 Reasonix serve（或端口不对）",
                            )
                        }
                    }
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            TestResult(Step.Handshake, false, "请求超时（${interactiveTimeoutMs}ms）——服务响应过慢或端口错误")
        } catch (e: javax.net.ssl.SSLException) {
            TestResult(
                Step.Handshake, false,
                "TLS 证书错误——试试 http:// 地址，或检查穿透域名的证书",
            )
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            // unexpected end of stream：HTTP 流被中途切断，最常见是「端口上不是 Reasonix serve」
            //（如误填 80/其他端口），或穿透代理把握手掐断。给用户明确可行动的提示。
            if (msg.contains("unexpected end of stream") || msg.contains("EOF") ||
                e is java.io.EOFException
            ) {
                TestResult(
                    Step.Handshake, false,
                    "该端口不是 Reasonix serve——请确认用 18789 端口（当前地址会连到非 serve 服务）",
                )
            } else {
                TestResult(Step.Handshake, false, "请求失败：${msg.take(80)}")
            }
        }
    }

    companion object {
        /**
         * GC 客户端当前讲的协议版本（对应 serve 端 serveProtocolVersion，capabilities.go：
         * 仅当既有路由发生不兼容变更时才随服务端一起递增）。
         */
        const val CLIENT_PROTOCOL = 1

        /** 已知能力 → 用户可读名（仅展示用；未知名原样显示，不臆造） */
        private val capabilityLabels = mapOf(
            "events" to "事件流",
            "runtime-states" to "运行状态",
            "history" to "历史",
            "context" to "上下文",
            "submit" to "发送",
            "provider-setup" to "模型供应商配置",
            "inbox" to "引导收件箱",
            "checkpoints" to "检查点",
            "child-session" to "派生子会话",
        )

        fun capabilityLabel(name: String): String = capabilityLabels[name] ?: name
    }

    /**
     * 第 4 层能力探测（任务 7）：复用底层 capabilities() API 拉取 serve 能力宣告。
     *
     * ⚠️「不反向禁用」保证（前置报告风险 5）：serve 的 capabilities 清单是「新增能力」
     * 不是「全量端点」（takeover/heartbeat/new 等既有端点不在清单内），因此本层：
     * 1. **永不返回 success=false**——旧 serve（无 /capabilities 路由 → 404/405）或探测
     *    失败只降级为 warn 展示，绝不阻断连接测试通过/保存（保存前必测与向导的放行
     *    条件都是 results.all { it.success }）；
     * 2. 探测结果只用于连接页展示与协议兼容警告；新能力入口的显隐 gate 在各自消费点
     *    （540 派生入口按 "child-session" 判定，后续 539 引导通道按 "inbox"），
     *    既有功能从不按本清单裁剪。
     */
    private suspend fun testCapabilities(profile: ConnectionProfile): TestResult {
        val result = repository.capabilitiesDetail(profile.copy(timeoutMs = interactiveTimeoutMs))
        val dto: CapabilitiesDto? = result.getOrNull()
        if (dto != null) {
            val names = dto.capabilities.joinToString("、") { capabilityLabel(it) }
            return when {
                // 服务端要求的最低协议高于本客户端：可能不兼容——警告但不拦截，
                // 既有端点是否可用以实际调用为准，探测层不下「禁用令」
                dto.minProtocol > CLIENT_PROTOCOL -> TestResult(
                    Step.Capabilities, true,
                    "服务端要求协议 ≥${dto.minProtocol}，本客户端为 v$CLIENT_PROTOCOL——" +
                        "部分新能力可能不可用，既有功能不受影响",
                    warn = true,
                )

                else -> TestResult(
                    Step.Capabilities, true,
                    if (names.isBlank()) "协议 v${dto.protocol} 兼容，服务端未宣告新增能力"
                    else "协议 v${dto.protocol} 兼容，服务端能力：$names",
                )
            }
        }
        // 探测失败：区分「旧 serve 无此路由」与其他异常，均降级为 warn（success=true）
        val httpCode = (result.exceptionOrNull() as? HttpException)?.code()
        return if (httpCode == 404 || httpCode == 405) {
            // zcode 20261125 新发现①：网关根（projectId 空）上 /capabilities 也是 404——
            // 文案分流，避免把「连到多项目网关」误报成「旧版 serve」。
            // （不引导「填项目 ID 可探测」——实测网关对 /p/<id>/capabilities 返 501，未代理该端点）
            // 文案里不出现 servepool 这类内部名——用户看到不知道指什么。
            val msg = if (profile.projectId.isNullOrBlank()) {
                "电脑端没有提供扩展能力信息（服务版本较旧，或连的是多项目网关）——" +
                    "不影响查看和发送消息"
            } else {
                "电脑端没有提供扩展能力信息（服务版本较旧）——不影响查看和发送消息"
            }
            TestResult(
                Step.Capabilities, true,
                msg,
                warn = true,
            )
        } else {
            val reason = result.exceptionOrNull()?.message?.take(60) ?: "未知原因"
            TestResult(
                Step.Capabilities, true,
                "能力探测未完成（$reason）——新增能力入口按不可用处理，既有功能不受影响",
                warn = true,
            )
        }
    }
}
