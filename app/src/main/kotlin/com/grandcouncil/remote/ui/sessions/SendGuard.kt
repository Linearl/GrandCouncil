package com.grandcouncil.remote.ui.sessions

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * tl538：发送失败文案分流与代理模式发送前置校验（纯函数，JVM 可测）。
 *
 * tl2372：接管模式全面移除（恒代理，无所有权门/接管/只读态）——原接管相关函数已删除。
 */

/**
 * 发送前置检查的结果。
 *
 * [keepInput]：输入框里的文字要不要留着。放行（已交给发送流程）和空文本时为 false，
 * 其余拦截一律为 true——被拦下的消息没发出去，文字必须留在输入框里，不能让用户白打一遍。
 * [silent]：拦截了但不需要打扰用户（空文本点发送属于手滑，不弹提示）。
 */
sealed interface SendPreflight {
    val keepInput: Boolean
    val silent: Boolean

    /** 放行：可以发 */
    data object Allowed : SendPreflight {
        override val keepInput = false
        override val silent = false
    }

    /** 拦截：不发请求；[reason] 是给用户看的说明，[silent] 为 true 时不显示 */
    data class Blocked(
        val reason: String,
        override val keepInput: Boolean = true,
        override val silent: Boolean = false,
    ) : SendPreflight
}

/**
 * send 失败文案分流（任务书 3：失败可读，不得裸报错）：
 * - 只能在手机上查看的项目（501）→ 说明这个项目不能在手机上发送；
 * - 其余错误保留原始信息（发送失败：…）。
 */
fun sendFailureMessage(err: Throwable?): String {
    val msg = err?.message ?: return "发送失败：未知错误"
    return when {
        VIRTUAL_PROJECT.containsMatchIn(msg) -> "发送失败：这个项目目前只能在手机上查看，还不能在手机上发送"
        else -> "发送失败：$msg"
    }
}

/** 网关对「只能在手机上查看的项目」（如 Global）的发送回 501，响应体里带这句 */
private val VIRTUAL_PROJECT = Regex("virtual project", RegexOption.IGNORE_CASE)

/**
 * 会话加载失败的文案（纯函数）。原先界面直接显示异常原文（如「HTTP 400 Bad Request」）。
 * 409 = 这个会话正被电脑端使用、服务端不让手机切换过去——其余一律说「没加载出来」。
 */
fun loadFailureText(rawError: String): String =
    if (STATUS_409.containsMatchIn(rawError)) {
        "电脑端正在使用这个会话，现在无法在手机上打开。请先在电脑上关闭这个会话，再点「重试」"
    } else {
        "对话没有加载出来。请检查电脑上的 Reasonix 是否还在运行、网络是否连通，然后点「重试」"
    }

private val TIMEOUT_WORD = Regex("timeout|timed out", RegexOption.IGNORE_CASE)

/**
 * 点开一个「电脑上还没运行」的项目、请求失败时给用户看的说法（纯函数）。
 *
 * 网关对已停止的项目是按需启动的：点开时的第一个请求要等实例在电脑上冷启动，所以最常见的失败是
 * 没能在 45 秒内就绪（45 = SessionRepository.listSessionsForProject 的超时）。超时按「还在启动」说，
 * 其余按「没启动起来」说；都不透出状态码和异常原文。
 */
fun projectStartFailureText(rawError: String?): String =
    if (TIMEOUT_WORD.containsMatchIn(rawError.orEmpty())) {
        "电脑上启动这个项目超过 45 秒还没有就绪。稍等一会儿再点开一次"
    } else {
        "这个项目在电脑上没有启动起来。稍后再点开试一次；如果一直这样，请在电脑上的 Reasonix 里打开这个项目"
    }

// tl2475 Q1：图片上传失败文案（纯函数）——501/网关未升级给中文下一步，不裸抛 HTTP 码
private val HTTP_501 = Regex("501|Not Implemented", RegexOption.IGNORE_CASE)

/**
 * tl2475 Q1：图片上传失败的可读文案（纯函数，JVM 可测）。
 *
 * 旧形态 toast「图片上传失败: HTTP 501 Not Implemented」裸码——用户看不懂。
 * 501 = 网关对 `/p/<id>/attachments` 未注册转发（旧电脑端），给「升级电脑端」下一步；
 * 其余网络类错误保留「网络错误」提示。不透出裸 HTTP 码与英文异常串。
 */
fun attachmentFailureText(rawError: String?): String =
    if (HTTP_501.containsMatchIn(rawError.orEmpty())) {
        "电脑端网关暂不支持传图，请升级电脑端 reasonix 后再试"
    } else {
        "图片上传失败：网络错误，请检查连接后重试"
    }

// tl2475 Q2：断流文案（纯函数）——OkHttp 裸英文串换中文下一步
private val STREAM_DROP = Regex("unexpected end of stream|stream was reset|connection reset|closed", RegexOption.IGNORE_CASE)

/**
 * tl2475 Q2：SSE 断流的可读文案（纯函数，JVM 可测）。
 *
 * 旧形态透出 OkHttp `unexpected end of stream on http://…` 裸英文串。改为中文可读提示
 * + 保留「重试」语义（断流后 GC 已有 15s 重连循环，此处只做用户面文案，不改重连逻辑）。
 */
fun streamDropText(rawError: String?): String =
    if (STREAM_DROP.containsMatchIn(rawError.orEmpty()) || rawError.isNullOrBlank()) {
        "与电脑的连接中断了，正在自动重连。若长时间无响应，请检查电脑上的 Reasonix 是否在运行、网络是否连通"
    } else {
        "与电脑的连接中断了：$rawError"
    }

// tl2475 Q6：待办降级文案（纯函数）——404/501 走「版本不支持」
private val TODOS_UNSUPPORTED = Regex("404|501|Not Implemented", RegexOption.IGNORE_CASE)

/**
 * tl2475 Q6：待办列表加载失败文案（纯函数，JVM 可测）。
 * 404/501（网关未升级/旧电脑端无 /todos 端点）→ 「版本不支持」降级（A5 破坏即红）；
 * 其余错误保留可读信息。
 */
fun todosLoadErrorText(rawError: String?): String =
    if (TODOS_UNSUPPORTED.containsMatchIn(rawError.orEmpty())) {
        "电脑端版本不支持查看待办，请升级电脑端 reasonix"
    } else {
        "待办列表加载失败：${rawError?.ifBlank { "网络错误" } ?: "网络错误"}"
    }

/** [sendOutcome] 的结果：新的界面状态 + 请求是否被服务端接受 */
class SendOutcome(val state: SessionDetailUiState, val accepted: Boolean)

/**
 * 发送请求返回后的状态流转（纯函数，JVM 可测）。
 *
 * 把「仓库返回的 Result → 界面状态」收拢到一处，用 fold 明确区分成功和失败两个分支。
 *
 * 为什么要有这个函数（20261127 实测抓到的 bug）：原先是
 *   runCatching { repository.submit(...) }.onSuccess { … }.onFailure { … }
 * repository.submit 返回的是 Result——失败时「返回一个失败的 Result」，不抛异常。所以外层的
 * runCatching 永远成功，onSuccess 永远执行、onFailure 永远走不到：服务端回 500 / 409 时，
 * 界面照样把消息显示出来并转圈「排队中」，用户以为发出去了，其实被拒绝了。
 * 这里直接对 Result 做 fold，结构上不可能再把失败吞掉；并有单测钉住。
 *
 * 成功：立即出现 assistant 占位（首帧反馈，不等 turn_started），清掉已随消息发出的附件。
 * 失败：移除刚才乐观插入的那条用户消息，把文字放回输入框，给出可见的失败原因。
 */
fun sendOutcome(
    result: Result<Unit>,
    state: SessionDetailUiState,
    optimisticMessageId: String,
    rawInput: String,
): SendOutcome = result.fold(
    onSuccess = {
        SendOutcome(
            state = state.copy(
                streaming = state.streaming ?: StreamingMessage(),
                running = true,
                attachmentRef = null,
            ),
            accepted = true,
        )
    },
    onFailure = { e ->
        SendOutcome(
            state = state.copy(
                messages = state.messages.filterNot { it.id == optimisticMessageId },
                actionNotice = sendFailureMessage(e),
                restoreInput = rawInput,
                running = false,
            ),
            accepted = false,
        )
    },
)

/** 独立出现的 409 状态码（前后都不是数字），避免把端口号等无关数字当成状态码 */
private val STATUS_409 = Regex("(?<!\\d)409(?!\\d)")

// ========== tl2333：代理模式发送前置校验（纯函数，JVM 可测） ==========

/**
 * tl2333：代理模式发送前置检查（纯函数，JVM 可测）。
 *
 * 代理模式走 inbox 通道，无所有权门，但要拦「上传中丢弃附件静默发文字」的场景。
 * 附件就绪（attachmentRef != null）时通过 ref 前缀随消息发送；上传中禁止丢弃附件后只发文字。
 *
 * 判断顺序：
 * 1. 空文本且无附件 → 静默拦截（没什么可发）
 * 2. 附件上传中 → 拦截并提示稍候（fail-closed：上传完成前不能丢弃附件只发文字）
 * 3. 放行
 */
fun proxySendPreflight(raw: String, attachmentUploading: Boolean, attachmentRef: String?): SendPreflight {
    if (raw.trim().isEmpty() && attachmentRef == null) {
        return SendPreflight.Blocked(reason = "", keepInput = false, silent = true)
    }
    if (attachmentUploading) {
        return SendPreflight.Blocked(reason = "图片还在上传，请稍候再发送")
    }
    return SendPreflight.Allowed
}

/**
 * tl2333：代理发送的 wire 输入（纯函数，JVM 可测）。
 * 有附件时在文本头部嵌 @ref；无附件返回原文。
 */
fun proxyWireInput(raw: String, attachmentRef: String?): String =
    attachmentRef?.let { "@$it $raw" } ?: raw

// ========== tl2334：审批请求生命周期（纯函数，JVM 可测） ==========

/** tl2334：审批卡片状态（pending=等待决定 / submitting=提交中 / done=已终结） */
enum class ApprovalCardState { PENDING, SUBMITTING, DONE }

/**
 * tl2334：审批卡片的完整生命周期状态（纯函数，JVM 可测）。
 *
 * 背景：原先 approve() 在发请求前就清 pendingApproval，失败后卡片消失、只剩提示，
 * 用户无法判断决定是否生效、也无法重试。现在卡片保留到收到成功回执或权威状态确认终结才移除。
 *
 * @param id 审批编号（ApprovalEventDto.id）
 * @param allow 用户选择（true=允许 / false=拒绝）
 * @param sessionScope 会话范围
 * @param persist 是否持久化
 * @param state 当前卡片状态
 * @param retryable 是否允许重试（请求明确失败且同一审批仍在等待时为 true）
 */
data class ApprovalLifecycle(
    val id: String,
    val allow: Boolean,
    val sessionScope: Boolean,
    val persist: Boolean,
    val state: ApprovalCardState,
    val retryable: Boolean = false,
)

/**
 * tl2334：审批请求返回后的状态流转（纯函数，JVM 可测）。
 *
 * 成功 → DONE（卡片移除）；失败 → PENDING + retryable=true（卡片保留，允许重试）。
 * 迟到的旧回执不能清掉新卡：调用方须核对 id 匹配才应用结果。
 */
fun approvalOutcome(
    result: Result<Unit>,
    lifecycle: ApprovalLifecycle,
): ApprovalLifecycle = result.fold(
    onSuccess = { lifecycle.copy(state = ApprovalCardState.DONE, retryable = false) },
    onFailure = { lifecycle.copy(state = ApprovalCardState.PENDING, retryable = true) },
)
