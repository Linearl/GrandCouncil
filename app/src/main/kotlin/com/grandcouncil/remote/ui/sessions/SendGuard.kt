package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.model.HeldBy
import com.grandcouncil.remote.repository.LeasePolicy
import com.grandcouncil.remote.repository.TakeoverPendingException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * tl538：发送的设备级所有权门与失败文案分流（纯函数，JVM 可测）。
 *
 * 背景：GC 端「发送消息」必须建立在设备级所有权之上（用户 2026-10-06 裁决，
 * 只做设备级接管）。send() 的拦截发生在任何网络请求之前——非持有态零请求
 * （关闭态零行为），与 UI 层 readOnly + takeoverThenSend 显式路径一致。
 */

/** 快照层发送门：仅持有者（ME）放行；非持有（OTHER/FREE）与未知（null，未进入会话）一律拦截。 */
fun canSendBySnapshot(heldBy: HeldBy?): Boolean = heldBy == HeldBy.ME

/**
 * 当前是否可以在本机输入（= 本机持有会话）。
 *
 * 会话快照（session.heldBy）是进页面那一刻的值，之后不会变；而「获取所有权」「释放所有权」
 * 发生在页面之内。所以判断以页面内的实时结果为准，只有还没做过任何操作时才看快照：
 *   - 页面内已成功释放 → 不持有（必须排在「已获取」前面：先获取再交还，交还之后不能再写，
 *     否则手机会和电脑端抢同一个会话）
 *   - 页面内已成功获取 → 持有
 *   - 还没操作过        → 看快照（ME 才算持有）
 *
 * 背景（20261127 实测）：接管请求返回 204 后界面没有任何变化——输入框仍禁用、发送被自己的
 * 前置检查拦下，因为各处读的都是进页面时的旧快照。电脑前的人点了「允许」，手机上却打不了字。
 */
fun isHeldLocally(snapshotHeldBy: HeldBy?, acquiredHere: Boolean, releasedHere: Boolean): Boolean = when {
    releasedHere -> false
    acquiredHere -> true
    else -> snapshotHeldBy == HeldBy.ME
}

/** 等让出超时或电脑端没人应答后，通知条上给出的动作的文字；点击后走强制通道接管（见 [shouldOfferForceTakeover]） */
const val FORCE_TAKEOVER_ACTION = "仍然接管"

/** 网关对「只能在手机上查看的项目」（如 Global）的接管 / 发送回 501，响应体里带这句 */
private val VIRTUAL_PROJECT = Regex("virtual project", RegexOption.IGNORE_CASE)

/** 这个项目在电脑端只开放了「查看」，没有开放在手机上接管和发送（如网关的虚拟项目 Global） */
const val VIRTUAL_PROJECT_VIEW_ONLY_TEXT = "这个项目目前只能在手机上查看，还不能在手机上接管和发送"

/**
 * 接管失败后要不要提供「仍然接管」（纯函数）。
 *
 * 两个触发点（走协议里已有的强制通道，请求带 force——桌面端不弹确认框直接让出并取消正在跑的
 * 回合，用一条通知告知；代价是中断电脑端的回合，所以要用户明确点一下）：
 *   1. 等让出超时（[TakeoverPendingException]）：桌面端已同意接管（202），但回合在手机等待窗
 *      （pollWindow + GRACE，约 40s）内没跑完——这是「电脑端正在跑长任务」场景下唯一的立即
 *      接管手段（20261129 包124 J3 实测 F-c：旧入口只认 409 无人应答，而桌面端 10s 超时改
 *      自动允许后该 409 不再出现，强制通道在回合中场景完全不可达）。
 *   2. 409 无人应答（isDesktopNoAnswer）：旧桌面版本的兼容路径。
 *
 * 电脑端明确点了拒绝的不提供：那是一个明确的决定，手机不该绕过它。
 */
fun shouldOfferForceTakeover(err: Throwable?, errorBody: String? = null): Boolean =
    err is TakeoverPendingException ||
        isDesktopNoAnswer((err?.message.orEmpty()) + " " + errorBody.orEmpty())

/** 桌面端的确认提示没有人应答（服务端在 409 的响应体里明确说明） */
private fun isDesktopNoAnswer(evidence: String): Boolean =
    evidence.contains("no desktop response", ignoreCase = true) ||
        evidence.contains("prompt timed out", ignoreCase = true)

/** 走强制通道接管期间，按钮上的文字。强制通道不等电脑端确认，所以不能沿用「正在等待电脑确认…」 */
fun forceTakeoverInProgressText(): String = "正在接管…"

/** 等电脑让出期间的提示：电脑端已经同意，这一步不需要任何人操作（规则见 repository.TakeoverPoll） */
fun takeoverPendingText(): String =
    "电脑端已同意接管，正在等电脑上正在进行的任务结束，请稍候…"

private fun takeoverPendingFailureText(reason: String): String = when (reason) {
    // 服务端报告的失败原因里可能有内部信息，不透出
    "serve-reported" ->
        "接管没有成功：电脑端没能把这个会话让出来（它手上的任务还没结束）。可以点「$FORCE_TAKEOVER_ACTION」" +
            "打断电脑上的任务立即接管，不打断就等电脑上的任务结束后再试"
    else ->
        "接管没有成功：等了很久电脑端还没把这个会话让出来。可以点「$FORCE_TAKEOVER_ACTION」打断电脑上的任务" +
            "立即接管，不打断就等电脑上的任务结束后再试"
}

/**
 * send 失败文案分流（任务书 3：失败可读，不得裸报错）：
 * - HTTP 409 = serve 设备级守卫拒绝（快照陈旧/租约已过期的兜底路径）
 *   → 明确引导接管，与非持有拦截文案一致；
 * - 只能在手机上查看的项目（501）→ 说明这个项目不能在手机上发送；
 * - 其余错误保留原始信息（发送失败：…）。
 */
fun sendFailureMessage(err: Throwable?): String {
    val msg = err?.message ?: return "发送失败：未知错误"
    return when {
        msg.contains("HTTP 409") -> "本设备未持有所有权，点「接管」获取所有权后再发送"
        VIRTUAL_PROJECT.containsMatchIn(msg) -> "发送失败：这个项目目前只能在手机上查看，还不能在手机上发送"
        else -> "发送失败：$msg"
    }
}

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
 * 发送前置检查（纯函数，JVM 可测）。把 send() 里原先散落的「提前 return」集中到一处，
 * 每一支都显式声明输入该怎么处理。
 *
 * 判断顺序：
 * 1. 空文本 → 静默拦截（没什么可发的）
 * 2. 未持有所有权 → 拦截并提示接管。此时零网络请求（任务 36：接管只走显式按钮）
 * 3. 附件上传中 → 拦截并提示稍候（fail-closed：没物化的附件不能发）
 * 4. 放行
 *
 * 所有权判断排在附件前面：两个同时不满足时，先解决所有权——上传是自己会结束的临时状态，
 * 而所有权需要用户动手。
 */
fun sendPreflight(raw: String, heldBy: HeldBy?, attachmentUploading: Boolean): SendPreflight {
    if (raw.trim().isEmpty()) {
        return SendPreflight.Blocked(reason = "", keepInput = false, silent = true)
    }
    if (!canSendBySnapshot(heldBy)) {
        return SendPreflight.Blocked(reason = "本设备未持有所有权，点「接管」获取所有权后再发送")
    }
    if (attachmentUploading) {
        return SendPreflight.Blocked(reason = "图片还在上传，请稍候再发送")
    }
    return SendPreflight.Allowed
}

/**
 * 接管（获取所有权）失败的文案分流（纯函数，JVM 可测）。
 *
 * 每个分支都回答三件事：是哪个操作失败了、为什么、接下来能做什么。
 * 提示是以 Snackbar 单独弹出的，脱离了按钮上下文，所以必须点明「接管没有成功」。
 * 不把内部叫法（serve / takeover-session / 状态码 / 异常类名 / 响应体里的英文说明）透给用户。
 *
 * 接管的实际流程：手机发请求 → 桌面端弹窗请电脑前的用户确认（最多等 30 秒）→ 允许则通过，
 * 拒绝或无人应答则回 409。所以 409 有三种含义，靠 [errorBody] 里服务端的明确说明区分：
 * 桌面端用户拒绝、桌面端无人确认、以及其它的占用冲突。
 *
 * @param errorBody HTTP 错误响应的正文（409 的具体原因在里面；拿不到传 null）
 */
fun takeoverFailureMessage(err: Throwable?, errorBody: String? = null): String {
    val windowSeconds = (LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS / 1000).toString()
    // 点了「获取所有权」之后需要在电脑上做什么——手机这边不提示的话，用户不知道电脑上弹了确认
    val desktopHint = "点「获取所有权」后，电脑上会弹出确认提示，请在 $windowSeconds 秒内点「允许」"
    err ?: return "接管没有成功：没有收到电脑端的回应。请确认电脑上的 Reasonix 还开着，然后重试"
    // 202 之后没能等到电脑让出（见 takeoverPollDecision）
    if (err is TakeoverPendingException) return takeoverPendingFailureText(err.reason)
    val msg = err.message.orEmpty()
    val evidence = msg + " " + errorBody.orEmpty()
    return when {
        // 桌面端弹了确认提示，但 30 秒内没有人点允许。
        // 没人在电脑前是这个场景最常见的原因，所以指向「仍然接管」并说明后果（见 shouldOfferForceTakeover）。
        isDesktopNoAnswer(evidence) ->
            "接管没有成功：电脑上 $windowSeconds 秒内没有确认。没人在电脑前的话，点「$FORCE_TAKEOVER_ACTION」即可接管" +
                "（电脑端正在进行的任务会被中断）"

        // 只能在手机上查看的项目（如 Global）：电脑端还没开放在手机上接管它，重试和强制都没用
        VIRTUAL_PROJECT.containsMatchIn(evidence) -> VIRTUAL_PROJECT_VIEW_ONLY_TEXT

        // 桌面端的用户点了拒绝
        evidence.contains("rejected by the desktop", ignoreCase = true) ->
            "接管没有成功：电脑端拒绝了这次接管。$desktopHint"

        // 其余 409：会话正被别处占用，服务端拒绝。
        // 必须是独立的三位状态码——不能用 contains("409")，否则端口号 4090 之类会被误判。
        STATUS_409.containsMatchIn(msg) ->
            "接管没有成功：电脑端正在使用这个会话。请先在电脑上关闭这个会话，再重试"

        // 超时：请求发出去了，但电脑端一直没回应（接管请求的专属超时见 LeasePolicy，
        // 能走到这里说明不是在等确认提示，而是电脑端真的没响应）
        err is SocketTimeoutException || err is InterruptedIOException ||
            msg.contains("timeout", ignoreCase = true) ->
            "接管没有成功：电脑端没有响应。请检查电脑上的 Reasonix 是否还在运行、网络是否连通，然后重试"

        // 网络层：地址解析不了 / 连接被拒 / 连接中断
        err is UnknownHostException -> "接管没有成功：连不上电脑，地址无法解析。请检查连接里的地址是否填对"
        err is IOException -> "接管没有成功：连不上电脑。请检查手机和电脑的网络是否连通，然后重试"

        // 其余：给出通用说明；原因里可能有内部信息——只取第一行、限长，并去掉状态码片段
        // （HTTP 500 之类的数字对用户没有意义），状态码后面的文字保留下来方便反馈时对照。
        else -> {
            val detail = msg.lineSequence().firstOrNull()
                ?.replace(STATUS_PREFIX, " ")
                ?.trim()
                .orEmpty()
                .take(60)
            if (detail.isEmpty()) {
                "接管没有成功，请重试；如果一直失败，请检查电脑端是否正常运行"
            } else {
                "接管没有成功（$detail），请重试"
            }
        }
    }
}

/**
 * 等待桌面端期间显示的提示（tl1854 后语义）：桌面上弹的是「通知 + 拒绝按钮」，
 * 无人操作超时后自动允许接管——所以这里不再指引「去点允许」，改说否决窗口。
 * 原先这 10~30 秒里界面只有一个「获取中…」，用户不知道其实需要去电脑上点一下。
 */
fun takeoverWaitingText(): String {
    val windowSeconds = (LeasePolicy.DESKTOP_CONFIRM_WINDOW_MS / 1000).toString()
    return "已向电脑发出请求。电脑上会弹出提示，${windowSeconds}秒内点「拒绝」可阻止，否则将自动接管"
}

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

/** 「已在手机上使用」卡片在画面中央停留多久后收拢 */
const val HELD_CARD_AUTO_COLLAPSE_MS = 3_000L

/** 「已在手机上使用」卡片收拢规则的输入（见 [heldCardCollapsed]） */
enum class HeldCardEvent {
    /** 刚变成「本机持有」：进页面时已持有，或在页面里接管成功 */
    HELD,

    /** 在画面中央显示满了 [HELD_CARD_AUTO_COLLAPSE_MS] */
    AUTO_COLLAPSE,

    /** 点了右上角的小图标 */
    ICON_TAPPED,
}

/**
 * 「已在手机上使用」卡片此刻是否收拢成右上角的小图标（纯函数，JVM 可测）。
 *
 * 用户 20261127 定：这张卡片常驻画面中央容易误触「交还给电脑」，所以先在中央显示约 3 秒再收拢；
 * 点小图标才回到画面中央，再点一下收起——不会一直悬挂。手动展开之后不再自动收走
 * （用户是特意点开的，收走反而害人点空），用同一个图标收起。
 *   刚持有 → 展开；满 3 秒 → 收拢；点图标 → 展开与收拢之间切换
 *
 * 只管「本机持有」这一态；「获取所有权」「只读」两张卡片是未持有时的主要操作入口，不收拢。
 */
fun heldCardCollapsed(current: Boolean, event: HeldCardEvent): Boolean = when (event) {
    HeldCardEvent.HELD -> false
    HeldCardEvent.AUTO_COLLAPSE -> true
    HeldCardEvent.ICON_TAPPED -> !current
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

/** 「HTTP 4xx/5xx」状态码片段本身（可带冒号）。只剔除这一段，后面的文字原样保留 */
private val STATUS_PREFIX = Regex("HTTP\\s*\\d{3}\\s*[:：]?\\s*", RegexOption.IGNORE_CASE)

// ========== tl2333：代理模式发送前置校验（纯函数，JVM 可测） ==========

/**
 * tl2333：代理模式发送前置检查（纯函数，JVM 可测）。
 *
 * 与直连模式 [sendPreflight] 平行：代理模式走 inbox 通道，无 heldBy 所有权门，
 * 但同样要拦「上传中丢弃附件静默发文字」的场景。附件就绪（attachmentRef != null）时
 * 通过 ref 前缀随消息发送；上传中禁止丢弃附件后只发文字。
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
 * 有附件时在文本头部嵌 @ref（与直连模式 send() 的 withRef 一致）；无附件返回原文。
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
