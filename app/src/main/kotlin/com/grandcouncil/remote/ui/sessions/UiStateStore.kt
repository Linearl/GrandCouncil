package com.grandcouncil.remote.ui.sessions

import android.content.Context

/**
 * tl2364（用户 20261219）：会话栏「展开/折叠」状态持久化（GC 端独立记忆，不与 rx 同步）。
 *
 * 存储两态：
 * - [expandedProject]：当前展开的项目 key（单值，与 SessionListUiState.expandedProject 对应）
 * - [sectionCollapsed]：折叠的分组/日期 key 集合（与 SessionListUiState.sectionCollapsed 对应）
 *
 * 用 SharedPreferences（轻量 UI 态，模式同 RecentLinksStore）；GC 端独立记忆，
 * 切会话/重启后恢复，不影响 rx 端。
 */
object UiStateStore {
    private const val PREFS = "gc_ui_state"
    private const val KEY_EXPANDED_PROJECT = "expanded_project"
    private const val KEY_SECTION_COLLAPSED = "section_collapsed"
    private const val KEY_LAST_SESSION_PROFILE = "last_session_profile"
    private const val KEY_LAST_SESSION_ID = "last_session_id"

    /** 读展开的项目 key（null=无展开） */
    fun loadExpandedProject(context: Context): String? {
        return prefs(context).getString(KEY_EXPANDED_PROJECT, null)?.takeIf { it.isNotEmpty() }
    }

    /** 存展开的项目 key（null=清空） */
    fun saveExpandedProject(context: Context, key: String?) {
        prefs(context).edit().putString(KEY_EXPANDED_PROJECT, key ?: "").apply()
    }

    /** 读折叠的 key 集合 */
    fun loadSectionCollapsed(context: Context): Set<String> {
        val raw = prefs(context).getStringSet(KEY_SECTION_COLLAPSED, emptySet()) ?: emptySet()
        return raw.toSet()
    }

    /** 存折叠的 key 集合 */
    fun saveSectionCollapsed(context: Context, keys: Set<String>) {
        prefs(context).edit().putStringSet(KEY_SECTION_COLLAPSED, keys).apply()
    }

    /** tl2371：读上次会话（profileId to sessionId；null=无） */
    fun loadLastSession(context: Context): Pair<String, String>? {
        val p = prefs(context).getString(KEY_LAST_SESSION_PROFILE, null)?.takeIf { it.isNotEmpty() } ?: return null
        val s = prefs(context).getString(KEY_LAST_SESSION_ID, null)?.takeIf { it.isNotEmpty() } ?: return null
        return p to s
    }

    /** tl2371：存上次会话（null=清空） */
    fun saveLastSession(context: Context, profileId: String?, sessionId: String?) {
        prefs(context).edit()
            .putString(KEY_LAST_SESSION_PROFILE, profileId ?: "")
            .putString(KEY_LAST_SESSION_ID, sessionId ?: "")
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
