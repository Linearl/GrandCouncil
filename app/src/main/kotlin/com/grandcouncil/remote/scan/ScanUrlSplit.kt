package com.grandcouncil.remote.scan

/**
 * tl1539 ②：扫码结果拆两字段（纯 JVM 实现，可单测）。
 *
 * 口径（tl1536 交付报告联调说明②）：Base URL 字段不收 query——
 * 扫到 `https://host?token=abc` 时 Base URL 放干净地址、token 拆进
 * 认证字段；无 query 或无 token 参数时原样返回。
 * 非 token 的 query 参数无表单承载字段，按口径丢弃。
 *
 * 桌面端出码时 token 走 encodeURIComponent（LocalServerPage.serveConnectTokenQuery，
 * tl1539 唯一编码点）——gateway-token 是 64hex、编码前后相同；这里对含 `%` 的值做
 * 防御性 decode，将来 token 格式变化（含保留字符）也不会拿到编码后的错值。
 *
 * @return (干净 Base URL, token 或 null)
 */
fun splitScannedUrl(url: String): Pair<String, String?> {
    val qIdx = url.indexOf('?')
    if (qIdx < 0) return url to null
    val base = url.substring(0, qIdx)
    val query = url.substring(qIdx + 1).substringBefore('#')
    val token = query.split('&')
        .firstOrNull { it.startsWith("token=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }
        ?.let { if (it.contains('%')) java.net.URLDecoder.decode(it, "UTF-8") else it }
    return base to token
}
