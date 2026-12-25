package com.grandcouncil.remote.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.connection.ConnectionStore
import com.grandcouncil.remote.api.dto.ProjectEntryDto
// tl2372: HeldBy import 已删除（接管模式全面移除）
import com.grandcouncil.remote.model.RemoteSession
import com.grandcouncil.remote.repository.SessionRepository
import com.grandcouncil.remote.ui.AppPreferences
import com.grandcouncil.remote.ui.theme.DensityPreset
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/** 会话筛选（状态筛选；设备筛选见 deviceFilter） */
enum class SessionFilter(val label: String) {
    ALL("全部"),
    RUNNING("运行中"),
    PENDING("待审批"),
    FAILED("失败"),
    FAVORITES("已收藏"),
}

/** 服务器状态信息（连接维度） */
data class ServeInfo(
    val label: String,
    val running: Boolean,
    val cwd: String,
)

/** 聚合会话（带所属连接） */
data class AggregatedSession(
    val session: RemoteSession,
    val profile: ConnectionProfile,
    val projectId: String? = null,
)

/**
 * 对这个会话发请求时该用的连接配置（纯函数，JVM 可测）。
 *
 * 会话带项目 id（网关模式下按项目列出来的会话）时，要补上 `/p/<projectId>/` 前缀；没有项目 id 时就是连接本身。
 * 按会话发起的请求都必须用它。原先删除会话直接拿连接本身去请求，打到了网关根，被 404 拒绝——
 * 从手机上删不掉任何会话（20261127 模拟器实测，代理日志里是 `POST /delete-session` 而不是带前缀的路径）。
 */
fun AggregatedSession.scopedProfile(): ConnectionProfile =
    if (projectId.isNullOrBlank()) profile else profile.copy(projectId = projectId)

/** 会话列表状态（聚合视图：多连接会话合并 + 设备筛选） */
data class SessionListUiState(
    val profiles: List<ConnectionProfile> = emptyList(),
    /** profileId → 项目列表（网关 /manifest） */
    val projectsByProfile: Map<String, List<ProjectEntryDto>> = emptyMap(),
    /** "profileId:projectId" → 该项目的会话列表（懒加载，点项目才拉） */
    val sessionsByProject: Map<String, List<RemoteSession>> = emptyMap(),
    /** "profileId:projectId" → 该项目会话加载失败信息（与「确实无会话」区分） */
    val projectErrors: Map<String, String> = emptyMap(),
    /** zcode 20261125 新发现②：展开拉取期间的 loading key 集合（"profileId:projectId"），
     *  Set 而非单值——多项目并发拉取互不覆盖（A 加载中点 B，两者的标记共存） */
    val sessionsLoading: Set<String> = emptySet(),
    /** 点开时项目在电脑上还没运行、请求已发出、正在等它启动的项目 key 集合（"profileId:projectId"）。
     *  网关对已停止的项目是按需启动的，所以这里照常发请求——界面据此把这段等待解释成「正在请电脑启动」。
     *  加载成功或失败后移除；手动刷新（forceReload）时清空 */
    val startingProjects: Set<String> = emptySet(),
    /** 收起的分组标题的 key："profileId:group:<分组名>" 或 "profileId:projectId:day:<日期>"。不在里面 = 展开 */
    val sectionCollapsed: Set<String> = emptySet(),
    /** 展开了「未运行的项目（N）」那一行的设备（profileId）。默认收起——停止的项目通常占绝大多数 */
    val stoppedSectionExpanded: Set<String> = emptySet(),
    /** 当前展开的项目（懒加载目标）："profileId:projectId"，null=未展开 */
    val expandedProject: String? = null,
    /** profileId → 会话列表（兼容旧 view；保留用于已加载数据） */
    val sessionsByProfile: Map<String, List<RemoteSession>> = emptyMap(),
    /** profileId → 服务器信息 */
    val serveInfoByProfile: Map<String, ServeInfo> = emptyMap(),
    /** 设备筛选：null=全部设备，否则 profileId */
    val deviceFilter: String? = null,
    val filter: SessionFilter = SessionFilter.ALL,
    /** 搜索关键词（标题过滤） */
    val searchQuery: String = "",
    /** 搜索模式全量加载中（输入非空且部分项目会话未拉取时；任务 537） */
    val searchLoading: Boolean = false,
    /** 本地收藏（标签）：sessionKey（profileId:sessionId）集合 */
    val favorites: Set<String> = emptySet(),
    val density: DensityPreset = DensityPreset.COMFORTABLE,
    /** 任务 540 路线 B：新建会话选择 workspace（实验开关，默认关；关=「＋ 新建」原行为） */
    val experimentalNewSession: Boolean = false,
    val loading: Boolean = false,
    /** 手动刷新转圈中（自动刷新静默，不置位） */
    val refreshing: Boolean = false,
    /** 独占式错误页（历史用法：删除会话失败/更多会话失败等操作级错误，整屏显示） */
    val error: String? = null,
    /**
     * tl2476：刷新失败摘要（多配置中任一失败时的具体设备与原因）——**非独占横幅**呈现，
     * 列表区恒渲染。与 [error] 分工：error 是操作级整屏错误（独占），本字段是刷新面的
     * 并存提示（好配置数据仍可见，坏配置行内标红可单独重试）。
     */
    val renderLoadErrors: String? = null,

    // ---- tl2222 代理模式专属字段 ----

    /** 代理模式 profileId 集合（tl2372: 恒代理，所有 profile 都是代理模式） */
    val proxyProfileIds: Set<String> = emptySet(),
    /** profileId → GET /tabs 列表（代理模式数据源，桌面已开 tab 视图） */
    val tabsByProfile: Map<String, List<com.grandcouncil.remote.api.dto.TabListEntryDto>> = emptyMap(),
    /** 代理模式：「更多会话」入口（serve /sessions 只读全量浏览） */
    val moreSessionsOpen: Boolean = false,
    /** 代理模式：serve /sessions 全量列表（「更多会话」浏览用） */
    val moreSessions: Map<String, List<RemoteSession>> = emptyMap(),
    /** 代理模式：遥控开 tab 进行中（POST /tabs/open 等待冷启动） */
    val remoteOpening: Boolean = false,
    /** 代理模式：遥控开 tab 失败摘要（503 等） */
    val remoteOpenError: String? = null,
) {
    /** tl2476：启用的连接配置（禁用的不参与刷新/设备下拉/新建会话——坏配置可临时禁用规避） */
    val enabledProfiles: List<ConnectionProfile>
        get() = profiles.filter { it.enabled }

    /** 全部聚合会话（含连接） */
    val aggregated: List<AggregatedSession>
        get() = sessionsByProfile.flatMap { (profileId, sessions) ->
            val profile = profiles.firstOrNull { it.id == profileId } ?: return@flatMap emptyList()
            sessions.map { AggregatedSession(it, profile) }
        }

    /** 设备筛选后的聚合会话 */
    val filteredByDevice: List<AggregatedSession>
        get() = if (deviceFilter == null) aggregated
        else aggregated.filter { it.profile.id == deviceFilter }

    /** 按项目分组的会话（全部设备视图；组头=设备名） */
    val groupedByProject: List<Pair<ConnectionProfile, List<AggregatedSession>>>
        get() {
            val byProfile = filteredByDevice.groupBy { it.profile.id }
            return profiles
                .filter { it.id in byProfile.keys }
                .map { profile -> profile to byProfile.getValue(profile.id) }
        }

    /** 应用状态筛选 + 搜索 + 收藏后的会话 */
    val filteredSessions: List<AggregatedSession>
        get() {
            val query = searchQuery.trim()
            var list = filteredByDevice
            if (query.isNotEmpty()) {
                list = list.filter { it.session.title.contains(query, ignoreCase = true) }
            }
            // tl2332：按真实状态筛选（服务端事实），不再拿 isCurrent/heldBy 当状态
            return list.filter { item ->
                val states = realStatesOf(item.session, tabFor(item))
                matchesFilter(filter, states, isFavorite(item))
            }
        }

    /** tl2332：会话是否收藏（sessionKey=profileId:sessionId） */
    private fun isFavorite(item: AggregatedSession): Boolean =
        "${item.profile.id}:${item.session.id}" in favorites

    /**
     * tl2332：找到会话对应的桌面 tab（代理模式事实源）。
     * 连接/项目/会话匹配按 tl2330 身份（避免同名标签误关联）。
     * tl2372: 恒代理——不再判断 desktopProxyMode，始终查 tabs。
     */
    private fun tabFor(item: AggregatedSession): com.grandcouncil.remote.api.dto.TabListEntryDto? {
        val tabs = tabsByProfile[item.profile.id] ?: return null
        return tabs.firstOrNull { it.sessionName == item.session.id || it.sessionPath == item.session.path }
    }

    /** 在线设备数（服务器信息已加载的） */
    val onlineCount: Int get() = serveInfoByProfile.size

    /**
     * tl2332：某筛选是否可用（任务书：无失败信号时说明不可用或隐藏该筛选，避免固定返回空表）。
     * - FAILED：仅当任一会话有失败事实（tab.phase=failed/activityStatus=error）才可用；
     *   直连无失败信号 → 禁用（不固定返回空表）。
     * - RUNNING / PENDING：代理通道有事实信号可用；直连仅 RUNNING 有 isCurrent 证据。
     */
    fun filterSupported(filter: SessionFilter): Boolean = when (filter) {
        SessionFilter.ALL, SessionFilter.FAVORITES -> true
        SessionFilter.FAILED -> aggregated.any { item ->
            val tab = tabsByProfile[item.profile.id]?.firstOrNull {
                it.sessionName == item.session.id || it.sessionPath == item.session.path
            }
            tab != null && (tab.phase == "failed" || tab.activityStatus == "error")
        }
        SessionFilter.RUNNING, SessionFilter.PENDING -> {
            // tl2372: 恒代理——代理通道有事实信号，始终可用
            true
        }
    }

    /**
     * 搜索模式结果（任务 537）：query 非空时跨「全部已加载项目」的标题过滤，
     * 遵守设备筛选。懒加载未拉取的项目不在结果内——VM 会在搜索时补拉
     * （loadAllProjectSessionsForSearch），拉齐后此列表自动补全。
     */
    val searchResults: List<AggregatedSession>
        get() {
            val query = searchQuery.trim()
            if (query.isEmpty()) return emptyList()
            val visibleProfiles = if (deviceFilter == null) profiles
            else profiles.filter { it.id == deviceFilter }
            return visibleProfiles.flatMap { profile ->
                (projectsByProfile[profile.id] ?: emptyList()).flatMap { project ->
                    (sessionsByProject["${profile.id}:${project.id}"] ?: emptyList())
                        .filter { it.title.contains(query, ignoreCase = true) }
                        .map { AggregatedSession(it, profile, projectId = project.id) }
                }
            }.filter { item ->
                // tl2332 搜索联动：搜索结果同样遵守状态筛选（与 filteredSessions 同一判定源）
                val states = realStatesOf(item.session, tabFor(item))
                matchesFilter(filter, states, isFavorite(item))
            }
        }

    /**
     * 搜索模式下项目名匹配的项目（任务 537 返修：项目层参与过滤——用户 1015 要求
     * 「项目名也应能被搜到」）。与 searchResults 同遵守设备筛选；数据来自 /manifest
     * （项目列表全量在手，无需补拉）。
     */
    val matchedProjects: List<Pair<ConnectionProfile, ProjectEntryDto>>
        get() {
            val query = searchQuery.trim()
            if (query.isEmpty()) return emptyList()
            val visibleProfiles = if (deviceFilter == null) profiles
            else profiles.filter { it.id == deviceFilter }
            return visibleProfiles.flatMap { profile ->
                (projectsByProfile[profile.id] ?: emptyList())
                    .filter {
                        it.name.contains(query, ignoreCase = true) ||
                            it.id.contains(query, ignoreCase = true)
                    }
                    .map { profile to it }
            }
        }
}

class SessionListViewModel(
    private val connectionStore: ConnectionStore,
    private val repository: SessionRepository,
    private val labelsStore: SessionLabelsStore,
    appPreferences: AppPreferences,
    private val appContext: android.content.Context,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionListUiState())
    val uiState: StateFlow<SessionListUiState> = _uiState.asStateFlow()

    init {
        // tl2364：恢复上次的展开/折叠状态（GC 端独立记忆）
        _uiState.value = _uiState.value.copy(
            expandedProject = UiStateStore.loadExpandedProject(appContext),
            sectionCollapsed = UiStateStore.loadSectionCollapsed(appContext),
        )
        viewModelScope.launch {
            appPreferences.density.collect { density ->
                _uiState.value = _uiState.value.copy(density = density)
            }
        }
        // 任务 540 路线 B：新建会话 workspace 选择开关（默认关；关=原行为逐字不变）
        viewModelScope.launch {
            appPreferences.experimentalGcNewSession.collect { enabled ->
                _uiState.value = _uiState.value.copy(experimentalNewSession = enabled)
            }
        }
        viewModelScope.launch {
            labelsStore.favorites.collect { favorites ->
                _uiState.value = _uiState.value.copy(favorites = favorites)
            }
        }
        viewModelScope.launch {
            connectionStore.profiles.collect { profiles ->
                val current = _uiState.value
                _uiState.value = current.copy(profiles = profiles)
                // 设备筛选失效时重置（删除连接等场景）
                if (profiles.isNotEmpty() && current.deviceFilter !in profiles.map { it.id }) {
                    _uiState.value = _uiState.value.copy(deviceFilter = null)
                }
                if (profiles.isEmpty()) {
                    _uiState.value = SessionListUiState(
                        profiles = profiles,
                        density = current.density,
                    )
                } else {
                    refresh()
                    // tl2371/tl2364 修复：展开态项目补加载会话（重启后 expandedProject 恢复但 sessionsByProject 空，
                    // 显示「暂无会话」；折叠再展开才加载。这里主动补触发 loadProjectSessions）。
                    _uiState.value.expandedProject?.let { key ->
                        val parts = key.split(":", limit = 2)
                        if (parts.size == 2) {
                            loadProjectSessions(parts[0], parts[1])
                        }
                    }
                }
            }
        }
    }

    fun setDeviceFilter(profileId: String?) {
        _uiState.value = _uiState.value.copy(deviceFilter = profileId)
    }

    fun setFilter(filter: SessionFilter) {
        _uiState.value = _uiState.value.copy(filter = filter)
    }

    fun setSearchQuery(query: String) {
        // 输入框本地即时显示（UI 侧 localQuery），过滤由 200ms 防抖生效
        searchInput.value = query
    }

    /** 软键盘回车（IME_ACTION_SEARCH）：跳过防抖立即生效（任务 537 验收③） */
    fun commitSearch(query: String) {
        searchInput.value = query
        _uiState.value = _uiState.value.copy(searchQuery = query.trim())
        if (query.isNotBlank()) loadAllProjectSessionsForSearch()
    }

    /** 清除搜索（任务 537 返修：清除按钮/点匹配项目返回树视图时调用），恢复全量列表 */
    fun clearSearch() {
        searchInput.value = ""
        _uiState.value = _uiState.value.copy(searchQuery = "", searchLoading = false)
    }

    // 搜索 200ms 防抖（S4）：输入停止后过滤生效，避免每次按键全量过滤
    private val searchInput = MutableStateFlow("")
    init {
        viewModelScope.launch {
            searchInput
                .debounce(200)
                .collect { q ->
                    _uiState.value = _uiState.value.copy(searchQuery = q)
                    // 任务 537：搜索需要跨项目全量会话——懒加载未拉的项目在此补拉
                    if (q.isNotBlank()) loadAllProjectSessionsForSearch()
                }
        }
    }

    /**
     * 任务 537：把设备筛选范围内全部项目的会话拉齐（搜索过滤的数据面）。
     * 只补缺失的 key，已加载的项目不重拉；并发拉取，全部落地后清 searchLoading。
     */
    private fun loadAllProjectSessionsForSearch() {
        if (_uiState.value.searchLoading) return
        val targets = _uiState.value.projectsByProfile
            .filter { _uiState.value.deviceFilter == null || it.key == _uiState.value.deviceFilter }
            .flatMap { (profileId, projects) -> projects.map { profileId to it.id } }
            .filter { (profileId, projectId) ->
                !_uiState.value.sessionsByProject.containsKey("$profileId:$projectId")
            }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(searchLoading = true)
            kotlinx.coroutines.coroutineScope {
                targets.forEach { (profileId, projectId) ->
                    val profile = _uiState.value.profiles.firstOrNull { it.id == profileId }
                        ?: return@forEach
                    launch {
                        repository.listSessionsForProject(profile, projectId).onSuccess { sessions ->
                            val key = "$profileId:$projectId"
                            _uiState.value = _uiState.value.copy(
                                sessionsByProject = _uiState.value.sessionsByProject + (key to sessions),
                                projectErrors = _uiState.value.projectErrors - key,
                            )
                        }
                    }
                }
            }
            _uiState.value = _uiState.value.copy(searchLoading = false)
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    /**
     * 新建会话（目标：设备筛选中选中的设备，否则第一个连接）；成功回调进入草稿聊天。
     * tl2332：通道分流——代理在选定项目调用一次 POST /tabs/open，用返回的真实标识选中、刷新去重；
     * 直连沿用原有 POST /new 新建逻辑。
     */
    fun newSession(onCreated: (ConnectionProfile, com.grandcouncil.remote.api.dto.TabListEntryDto?) -> Unit = { _, _ -> }) {
        val profiles = _uiState.value.profiles
        val target = _uiState.value.deviceFilter
            ?.let { id -> profiles.firstOrNull { it.id == id } }
            ?: profiles.firstOrNull() ?: return
        // tl2372: 恒代理——POST /tabs/open 在选定项目新建桌面标签（返回真实 tabId）
        // tl2373 扩：项目归属 = 当前展开的项目（expandedProject），而非第一个项目（避免总建到 Global）
        val expandedKey = _uiState.value.expandedProject
        val projectId = expandedKey?.split(":", limit = 2)?.getOrNull(1)
            ?: _uiState.value.projectsByProfile[target.id]?.firstOrNull()?.id
        openRemoteTab(target.id, scope = if (projectId == null) "global" else "project", projectId = projectId) { result ->
            result.onSuccess { tab ->
                refresh() // 刷新 tab 列表并去重（openRemoteTab 已 refresh，这里确保列表数据源一致）
                // tl2373：把新建的 tab 传出去，UI 进入真实会话（非草稿态）
                onCreated(target, tab)
            }
        }
    }

    /**
     * 任务 540 路线 B：在选定 workspace 新建会话（zcode 同款「新建会话 + workspace 选择」）。
     * - 网关连接：POST /p/<projectId>/new（网关 /p/<id>/ 全方法透传，无需 serve 新端点）
     * - 直连：projectId 传 profile 自带值（null=不经项目前缀，serve 自身即唯一可建 workspace）
     * 成功后全量刷新，并按 X-Reasonix-Session-Path 在目标 workspace 会话列表中定位新会话：
     * 定位到 → success(session)；路径缺失或列表未刷新到 → success(null)，UI 落草稿兜底
     * （会话已建成，稍后在列表可见）；失败 → failure（对话框内提示，可重试）。
     */
    fun createSessionInWorkspace(
        profile: ConnectionProfile,
        projectId: String?,
        onDone: (Result<AggregatedSession?>) -> Unit,
    ) {
        viewModelScope.launch {
            val target = profile.copy(projectId = projectId)
            val created = repository.newSession(target)
            if (created.isFailure) {
                onDone(Result.failure(created.exceptionOrNull() ?: IllegalStateException("新建会话失败")))
                return@launch
            }
            val newPath = created.getOrNull()
            refresh()
            // 定位：主匹配 = 会话文件全路径；兜底 = 响应头路径末段文件名 ↔ 会话 id（无 .jsonl）
            val listed = if (projectId != null) {
                repository.listSessionsForProject(profile, projectId).getOrNull()
            } else {
                repository.listSessions(target).getOrNull()
            }
            val located = newPath?.let { path ->
                listed?.firstOrNull {
                    it.path == path || it.id == path.substringAfterLast('/').removeSuffix(".jsonl")
                }
            }?.let { AggregatedSession(it, target, projectId = projectId) }
            onDone(Result.success(located))
        }
    }

    /** 删除会话（serve POST /delete-session，name 即 session.id）→ 刷新；持有中 409 提示 */
    fun deleteSession(item: AggregatedSession) {
        viewModelScope.launch {
            repository.deleteSession(item.scopedProfile(), item.session.id)
                .onSuccess { refresh() }
                .onFailure { e ->
                    val msg = e.message ?: ""
                    _uiState.value = _uiState.value.copy(
                        error = if (msg.contains("409")) {
                            "删除失败：该会话正在使用中（当前打开或被其他进程持有），请先关闭再删除"
                        } else "删除失败：${e.message ?: "未知错误"}",
                    )
                    refresh()
                }
        }
    }

    /** 本地收藏/取消收藏（B3） */
    fun toggleFavorite(item: AggregatedSession) {
        val key = "${item.profile.id}:${item.session.id}"
        val current = _uiState.value.favorites
        viewModelScope.launch {
            labelsStore.setFavorite(key, key !in current)
        }
    }

    /** 聚合刷新：并发拉取全部连接的会话 + 服务器信息。showSpinner=true 时显示刷新转圈 */
    /**
     * 手动全量刷新：清空已加载的项目/会话缓存后重拉。
     * topics/会话页有会话级缓存（loadProjectSessions 的 sessionsByProject
     * containsKey 短路），桌面端新建的会话要等缓存失效才能看到——手动刷新
     * 直接清缓存消除这个等待。
     */
    fun forceReload() {
        _uiState.value = _uiState.value.copy(
            sessionsByProject = emptyMap(),
            projectsByProfile = emptyMap(),
            expandedProject = null,
            projectErrors = emptyMap(),
            startingProjects = emptySet(),
        )
        refresh(showSpinner = true)
        // 任务 537：搜索中手动刷新后搜索数据面被清空，重新补拉避免误显「无匹配会话」
        if (_uiState.value.searchQuery.isNotBlank()) loadAllProjectSessionsForSearch()
    }

    fun refresh(showSpinner: Boolean = false) {
        // tl2476：只刷新启用的配置——禁用的配置不再参与请求（避免坏配置反复失败挡住好配置）
        val profiles = _uiState.value.profiles.filter { it.enabled }
        if (profiles.isEmpty()) {
            _uiState.value = _uiState.value.copy(loading = false, refreshing = false)
            return
        }
        // tl2372: 恒代理——所有 profile 都是代理模式
        val proxyIds = profiles.map { it.id }.toSet()
        _uiState.value = _uiState.value.copy(proxyProfileIds = proxyIds)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = true,
                refreshing = showSpinner,
                error = null,
            )
            coroutineScope {
                val jobs = profiles.map { profile ->
                    async {
                        val projectsResult = repository.listProjects(profile)
                        val statusResult = repository.getStatus(profile)
                        // tl2372: 恒代理——始终加载 GET /tabs（桌面已开 tab 视图）
                        val tabsResult = repository.listTabs(profile)
                        Triple(profile, projectsResult to statusResult, tabsResult)
                    }
                }
                val failures = mutableListOf<String>()
                jobs.forEach { job ->
                    val (profile, results, tabsResult) = job.await()
                    val (projectsResult, statusResult) = results
                    projectsResult.onSuccess { projects ->
                        _uiState.value = _uiState.value.copy(
                            projectsByProfile = _uiState.value.projectsByProfile + (profile.id to projects),
                        )
                    }.onFailure { e ->
                        failures += "${profile.name}: ${e.message ?: "加载项目失败"}"
                    }
                    statusResult.onSuccess { status ->
                        _uiState.value = _uiState.value.copy(
                            serveInfoByProfile = _uiState.value.serveInfoByProfile + (
                                profile.id to ServeInfo(
                                    label = status.label ?: "Reasonix serve",
                                    running = status.running ?: false,
                                    cwd = status.cwd ?: "",
                                )
                                ),
                        )
                    }
                    // tl2222：代理模式 tab 列表
                    tabsResult?.onSuccess { tabs ->
                        _uiState.value = _uiState.value.copy(
                            tabsByProfile = _uiState.value.tabsByProfile + (profile.id to tabs),
                        )
                    }?.onFailure { e ->
                        val msg = e.message ?: ""
                        if (msg.contains("503") || msg.contains("desktop tab bridge")) {
                            failures += "${profile.name}: 桌面代理桥未接线或桌面端版本过旧，请升级桌面端"
                        } else if (msg.contains("404")) {
                            failures += "${profile.name}: 桌面端需升级（无 /tabs 代理端点）"
                        } else {
                            failures += "${profile.name}: ${msg.ifBlank { "加载标签页失败" }}"
                        }
                    }
                }
                if (failures.isNotEmpty()) {
                    // tl2476：失败摘要进**非独占**字段 renderLoadErrors（横幅呈现），
                    // 列表区恒渲染——不再独占整个列表区（旧 error 分支导致好配置数据被挡死）
                    _uiState.value = _uiState.value.copy(renderLoadErrors = failures.joinToString("；"))
                } else {
                    _uiState.value = _uiState.value.copy(renderLoadErrors = null)
                }
                _uiState.value = _uiState.value.copy(loading = false, refreshing = false)
            }
        }
    }

    /**
     * 懒加载某个项目的会话列表（点项目才拉；只读取列表，不接管）。
     *
     * tl2372 懒加载分层策略：
     * - 项目折叠态：不拉任何数据（现状已如此）
     * - 项目展开：优先 listTabs（代理模式快路径，不触发冷启动）拉元信息展示列表
     * - 已打开会话（tab）：预加载其 history（loadProxyHistory）
     * - 点开会话：加载完整内容（现状不变）
     * - 兜底：listTabs 无结果 → listSessionsForProject（冷启动，完整但慢）
     */
    fun loadProjectSessions(profileId: String, projectId: String) {
        val profile = _uiState.value.profiles.firstOrNull { it.id == profileId } ?: return
        // 先解开盖在这个项目上的收起状态（未运行的那一行、收起的分组），再谈展开
        revealProjectSections(profileId, projectId)
        val key = "$profileId:$projectId"
        if (_uiState.value.sessionsByProject.containsKey(key) ||
            key in _uiState.value.sessionsLoading
        ) {
            // 已加载过或请求在飞；切换展开目标即可（GC-07：在飞时不再重发同一请求）
            _uiState.value = _uiState.value.copy(expandedProject = key)
            UiStateStore.saveExpandedProject(appContext, key)  // tl2364 持久化
            return
        }
        // tl2372: 优先走 listTabs 快路径（不触发冷启动），仅拉元信息
        val starting = isProjectNotRunning(profileId, projectId)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                expandedProject = key,
                sessionsLoading = _uiState.value.sessionsLoading + key,
                startingProjects = if (starting) _uiState.value.startingProjects + key else _uiState.value.startingProjects,
            )
            UiStateStore.saveExpandedProject(appContext, key)  // tl2364 持久化

            // 分层加载：先尝试 listTabs（快路径，元信息）
            val tabsResult = repository.listTabs(profile)
            val tabs = tabsResult.getOrNull().orEmpty()

            if (tabs.isNotEmpty()) {
                // 快路径命中：用 tabs 元信息构建会话列表（不触发冷启动）
                val sessionsFromTabs = tabs.map { tab ->
                    RemoteSession(
                        id = tab.sessionName ?: tab.tabId,
                        title = tab.title.ifBlank { tab.desktopLabel.ifBlank { tab.sessionName ?: tab.tabId } },
                        turns = 0,
                        isCurrent = false,
                        agent = com.grandcouncil.remote.model.AgentType.REASONIX,
                        path = tab.sessionPath ?: "",
                        group = "",
                        desktopLabel = tab.desktopLabel ?: "",
                        desktopLabelSource = tab.desktopLabelSource ?: "",
                    )
                }
                _uiState.value = _uiState.value.copy(
                    sessionsByProject = _uiState.value.sessionsByProject + (key to sessionsFromTabs),
                    projectErrors = _uiState.value.projectErrors - key,
                    sessionsLoading = _uiState.value.sessionsLoading - key,
                    startingProjects = _uiState.value.startingProjects - key,
                )
                // tl2372: 已打开会话预加载其 history（loadProxyHistory 走代理增量）
                tabs.filter { it.running || it.activityStatus.isNotEmpty() }.forEach { tab ->
                    preloadTabHistory(profile, tab)
                }
            } else {
                // 兜底：listTabs 无结果 → listSessionsForProject（冷启动，完整但慢）
                repository.listSessionsForProject(profile, projectId)
                    .onSuccess { sessions ->
                        _uiState.value = _uiState.value.copy(
                            sessionsByProject = _uiState.value.sessionsByProject + (key to sessions),
                            projectErrors = _uiState.value.projectErrors - key,
                            sessionsLoading = _uiState.value.sessionsLoading - key,
                            startingProjects = _uiState.value.startingProjects - key,
                        )
                    }
                    .onFailure { e ->
                        // 失败 != 无会话：记录到 projectErrors，UI 区分显示「加载失败」与「暂无会话」。
                        // 等电脑启动时失败：多半是冷启动没能在 45 秒内就绪，按这个情形给说法，不透出异常原文。
                        _uiState.value = _uiState.value.copy(
                            projectErrors = _uiState.value.projectErrors +
                                (key to if (starting) projectStartFailureText(e.message) else (e.message ?: "加载会话失败")),
                            sessionsLoading = _uiState.value.sessionsLoading - key,
                            startingProjects = _uiState.value.startingProjects - key,
                        )
                    }
            }
        }
    }

    /**
     * tl2372: 预加载已打开 tab 的 history（代理模式 loadProxyHistory）。
     * 后台静默加载，失败不影响列表展示。
     */
    private fun preloadTabHistory(profile: ConnectionProfile, tab: com.grandcouncil.remote.api.dto.TabListEntryDto) {
        viewModelScope.launch {
            runCatching {
                val sessionName = tab.sessionName ?: tab.tabId
                val projectId = tab.projectId
                repository.loadProjectHistory(profile, projectId, sessionName)
            }
        }
    }

    /**
     * 该项目此刻是否「实例未运行」。只认 /manifest 明确给出的 stopped；
     * state 缺失或取值未知时按运行中处理（这时请求照常发，只是等待时不显示「正在请电脑启动」）。
     */
    private fun isProjectNotRunning(profileId: String, projectId: String): Boolean {
        val project = _uiState.value.projectsByProfile[profileId]
            ?.firstOrNull { it.id == projectId } ?: return false
        return project.state == ProjectEntryDto.STATE_STOPPED
    }

    /** 收起项目（不拉取） */
    fun collapseProject() {
        _uiState.value = _uiState.value.copy(expandedProject = null)
        UiStateStore.saveExpandedProject(appContext, null)  // tl2364 持久化
    }

    /** 展开 / 收起一个分组标题（项目分组，或项目里的会话日期分组） */
    fun toggleSection(key: String) {
        val cur = _uiState.value.sectionCollapsed
        val next = if (key in cur) cur - key else cur + key
        _uiState.value = _uiState.value.copy(sectionCollapsed = next)
        UiStateStore.saveSectionCollapsed(appContext, next)  // tl2364 持久化
    }

    /** 展开 / 收起「未运行的项目（N）」那一行 */
    fun toggleStoppedSection(profileId: String) {
        val cur = _uiState.value.stoppedSectionExpanded
        _uiState.value = _uiState.value.copy(
            stoppedSectionExpanded = if (profileId in cur) cur - profileId else cur + profileId,
        )
    }

    // ---- tl2222 代理模式方法 ----

    /**
     * 代理模式：遥控开新 tab（POST /tabs/open）。
     * 进度态转圈「桌面正在打开会话…」，首读可能 9-28s，失败显 503 摘要。
     * [scope]："project"|"global"；[projectId] 非空时传给网关路由。
     * [sessionPath] 空=跟随最新或新建；非空=精确打开该会话。
     */
    fun openRemoteTab(
        profileId: String,
        scope: String? = null,
        projectId: String? = null,
        workspaceRoot: String? = null,
        topicId: String? = null,
        sessionPath: String? = null,
        onDone: (Result<com.grandcouncil.remote.api.dto.TabListEntryDto>) -> Unit = {},
    ) {
        val profile = _uiState.value.profiles.firstOrNull { it.id == profileId } ?: return
        if (_uiState.value.remoteOpening) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(remoteOpening = true, remoteOpenError = null)
            repository.openTab(profile, scope, projectId, workspaceRoot, topicId, sessionPath).fold(
                onSuccess = { tab ->
                    _uiState.value = _uiState.value.copy(remoteOpening = false)
                    refresh() // 刷新 tab 列表
                    onDone(Result.success(tab))
                },
                onFailure = { e ->
                    val msg = e.message ?: ""
                    val friendly = when {
                        msg.contains("503") || msg.contains("desktop tab bridge") ->
                            "桌面代理桥未接线或桌面端版本过旧，请升级桌面端"
                        msg.contains("404") -> "桌面端需升级（无 /tabs/open 端点）"
                        msg.contains("400") -> "请求参数不合法，请检查项目/工作区配置"
                        msg.contains("open_failed") -> "桌面打开会话失败：$msg"
                        else -> "打开会话失败：$msg"
                    }
                    _uiState.value = _uiState.value.copy(remoteOpening = false, remoteOpenError = friendly)
                    onDone(Result.failure(e))
                },
            )
        }
    }

    /** 代理模式：「更多会话」入口（serve /sessions 只读全量浏览） */
    fun openMoreSessions(profileId: String) {
        _uiState.value = _uiState.value.copy(moreSessionsOpen = true)
        loadMoreSessions(profileId)
    }

    /** 代理模式：加载 serve /sessions 全量列表（「更多会话」浏览用） */
    private fun loadMoreSessions(profileId: String) {
        val profile = _uiState.value.profiles.firstOrNull { it.id == profileId } ?: return
        viewModelScope.launch {
            repository.listSessions(profile).fold(
                onSuccess = { sessions ->
                    _uiState.value = _uiState.value.copy(
                        moreSessions = _uiState.value.moreSessions + (profileId to sessions),
                    )
                },
                onFailure = { e ->
                    _uiState.value = _uiState.value.copy(
                        error = "加载会话列表失败：${e.message ?: "未知错误"}",
                    )
                },
            )
        }
    }

    /** 代理模式：关闭「更多会话」弹窗 */
    fun closeMoreSessions() {
        _uiState.value = _uiState.value.copy(moreSessionsOpen = false)
    }

    /** 代理模式：清空遥控开错误提示 */
    fun clearRemoteOpenError() {
        _uiState.value = _uiState.value.copy(remoteOpenError = null)
    }

    /**
     * 展开某个项目之前，先把盖在它上面的收起状态解开——否则项目展开了（或者开始加载了），用户却看不见：
     * 未运行的项目默认收在「未运行的项目」那一行里，配了分组的项目还可能被收起的分组标题盖着。
     * 搜索结果里点项目、从别处跳转过来，都走 [loadProjectSessions]，所以放在这里。
     */
    private fun revealProjectSections(profileId: String, projectId: String) {
        val project = _uiState.value.projectsByProfile[profileId]?.firstOrNull { it.id == projectId } ?: return
        var next = _uiState.value
        if (project.state == ProjectEntryDto.STATE_STOPPED && profileId !in next.stoppedSectionExpanded) {
            next = next.copy(stoppedSectionExpanded = next.stoppedSectionExpanded + profileId)
        }
        val groupKey = sectionKeyForProjectGroup(profileId, project)
        if (groupKey in next.sectionCollapsed) {
            next = next.copy(sectionCollapsed = next.sectionCollapsed - groupKey)
        }
        if (next !== _uiState.value) {
            _uiState.value = next
            UiStateStore.saveSectionCollapsed(appContext, next.sectionCollapsed)  // tl2364 持久化
        }
    }
}

/** 分组标题在 [SessionListUiState.sectionCollapsed] 里的 key（界面与 [SessionListViewModel] 共用） */
internal fun sectionKeyForProjectGroup(profileId: String, project: ProjectEntryDto): String {
    val group = if (project.id.equals("global", ignoreCase = true)) "Global" else project.group.trim()
    return "$profileId:group:$group"
}

/** 项目里会话日期分组在 [SessionListUiState.sectionCollapsed] 里的 key */
internal fun sectionKeyForDay(profileId: String, projectId: String, day: String): String =
    "$profileId:$projectId:day:$day"
