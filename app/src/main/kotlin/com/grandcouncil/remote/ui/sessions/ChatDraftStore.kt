package com.grandcouncil.remote.ui.sessions

import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.model.RemoteSession

/**
 * tl2330：会话输入草稿（输入框文字 + 附件 @ref + 上传中状态）按**真实会话身份**隔离存储。
 *
 * 现场（tl2330）：从抽屉切到另一会话时，输入框内容（draftA）跟着切到了 B——
 * 因为 `input` 是无键 `remember`，同一组合槽位跨会话复用。任务书要求：
 * 「A 中的输入、附件和操作目标必须留在 A」。
 *
 * 身份（任务书）：组合连接标识 + 项目作用域 + 稳定会话标识；未创建的草稿独立区分。
 * 同设备跨项目同名、两设备同名、两个新草稿、系统分享各测一次（验收矩阵①）。
 */
object ChatDraftStore {

    /** 会话输入草稿 */
    data class Draft(
        val text: String = "",
        /** GC-22 附件：已物化 @ref（随下条消息发送） */
        val attachmentRef: String? = null,
        /** 附件上传中（fail-closed 禁发） */
        val attachmentUploading: Boolean = false,
    )

    private val map = java.util.concurrent.ConcurrentHashMap<String, Draft>()

    /**
     * 稳定会话身份键（纯函数，JVM 可测）。
     * - 连接标识（profile.identityKey，跨设备同名不串）
     * - 项目作用域（projectId，同设备跨项目同名不串）
     * - 稳定会话标识（session.path 优先，缺省用 id）
     * - 未创建草稿独立区分（session==null 时用 draft 标记，两个新草稿各自独立）
     */
    fun keyFor(
        profile: ConnectionProfile,
        session: RemoteSession?,
        draftTag: String? = null,
    ): String {
        val conn = profile.identityKey()
        val proj = profile.projectId?.takeIf { it.isNotBlank() } ?: "-"
        return if (session != null) {
            val sid = session.path.takeIf { it.isNotBlank() } ?: session.id
            "sess|$conn|$proj|$sid"
        } else {
            val tag = draftTag?.takeIf { it.isNotBlank() } ?: "draft"
            "draft|$conn|$proj|$tag"
        }
    }

    fun load(key: String): Draft = map[key] ?: Draft()

    fun save(key: String, draft: Draft) {
        if (draft.text.isEmpty() && draft.attachmentRef == null && !draft.attachmentUploading) {
            map.remove(key) // 空草稿不留
        } else {
            map[key] = draft
        }
    }

    /** 发送成功后清掉该会话草稿（正文与附件都已消费） */
    fun clear(key: String) {
        map.remove(key)
    }

    /** 测试用：清空全部草稿 */
    fun reset() {
        map.clear()
    }
}
