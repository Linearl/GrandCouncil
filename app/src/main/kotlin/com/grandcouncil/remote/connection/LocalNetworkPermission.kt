package com.grandcouncil.remote.connection

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 本地网络访问权限（Local Network Protections，Android 17 / API 37 起平台强制）。
 *
 * targetSdk ≥ 37 的应用访问局域网地址（TCP 连接、UDP 收发，含 OkHttp 等所有网络库）必须
 * 持有运行时权限 ACCESS_LOCAL_NETWORK（归「附近设备」权限组）。未授权时**公网不受影响**，
 * 而局域网 TCP 连接表现为**超时**而不是立即报错——这正是 20261213 真机「浏览器能连、
 * GC 连不上」的根因。出处：developer.android.com/privacy-and-security/local-network-permission。
 *
 * targetSdk < 37 的应用由系统隐式授予，因此低版本系统 / 旧 targetSdk 一律视为已具备，
 * 不要申请（申请必被拒）。
 */
object LocalNetworkPermission {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** 本机系统是否强制该权限（Android 17 起） */
    fun isEnforcedOnThisDevice(): Boolean = Build.VERSION.SDK_INT >= 37

    fun isGranted(context: Context): Boolean =
        !isEnforcedOnThisDevice() ||
            ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** 访问 [baseUrl] 是否需要且尚未持有本地网络权限：强制生效的系统 × 局域网目标 × 未授权 */
    fun requiredFor(context: Context, baseUrl: String): Boolean =
        isEnforcedOnThisDevice() && isLocalTarget(baseUrl) && !isGranted(context)

    /** 连接地址的主机是否属于本地网络（裸 `host:port` 也认，编辑框里未必带协议头） */
    fun isLocalTarget(baseUrl: String): Boolean {
        val cleaned = baseUrl.trim()
        val host = try {
            java.net.URI(if ("://" in cleaned) cleaned else "//$cleaned").host
        } catch (e: Exception) {
            null
        }
        return host != null && isLocalAddress(host)
    }

    /**
     * 纯函数（单测面）：[host] 为 URI 解析出的主机——IPv4 点分 / 带或不带方括号的 IPv6 / 主机名。
     * 判定范围对齐平台语义「本地网络地址」：私网 10/8、172.16/12、192.168/16，链路本地
     * 169.254/16 与 fe80::/10，回环，IPv6 唯一本地地址 fc00::/7，以及 .local 主机名。
     * 公网地址、普通域名、Tailscale 的 100.64/10（流量走 VPN 隧道）不在其列。
     */
    fun isLocalAddress(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local")) return true
        if (h == "::1") return true
        // IPv6 唯一本地地址 fc00::/7（fc/fd 开头）与链路本地 fe80::/10（fe8x ~ febx）
        if (h.startsWith("fc") || h.startsWith("fd")) return true
        if (h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb")) {
            return true
        }
        val parts = h.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return when {
            a == 10 || a == 127 -> true       // 私网 10/8、回环
            a == 192 && b == 168 -> true      // 私网 192.168/16
            a == 172 && b in 16..31 -> true   // 私网 172.16/12
            a == 169 && b == 254 -> true      // 链路本地 169.254/16
            else -> false
        }
    }
}
