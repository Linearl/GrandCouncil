package com.grandcouncil.remote.ui.sessions

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.grandcouncil.remote.R
import com.grandcouncil.remote.api.dto.ProjectEntryDto
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.connection.ConnectionStore
// tl2372: HeldBy import 已删除（接管模式全面移除）
import com.grandcouncil.remote.repository.SessionRepository
import com.grandcouncil.remote.ui.AppPreferences
import com.grandcouncil.remote.ui.components.sessionListTimestamp
import com.grandcouncil.remote.ui.theme.DensityPreset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * 会话抽屉栏（rikkahub 式）：设备筛选 + 状态筛选 + 会话列表（日期分组）。
 * 底部固定「配置」入口（向导页已删，20261213：配置页已足够承载添加连接）。
 * 默认由汉堡菜单折叠，展开后占左侧。
 */
@Composable
fun SessionDrawerContent(
    onSelectSession: (AggregatedSession) -> Unit,
    onOpenConfig: () -> Unit,
    onNewSessionCreated: (ConnectionProfile, com.grandcouncil.remote.api.dto.TabListEntryDto?) -> Unit = { _, _ -> },
    viewModel: SessionListViewModel = viewModel(
        factory = SessionListViewModelFactory(LocalContext.current.applicationContext),
    ),
) {
    val state by viewModel.uiState.collectAsState()
    var deviceMenuOpen by remember { mutableStateOf(false) }
    // 任务 540 路线 B：新建会话 workspace 选择对话框（开关开时「＋ 新建」弹出；关=原路径）
    var newSessionDialogOpen by remember { mutableStateOf(false) }
    // 20261220 新增：会话列表视图模式（TIME=时间视图，PROJECT=项目组织视图）
    var viewMode by remember { mutableStateOf(ViewMode.TIME) }
    // tl2484: 使用指南对话框
    var showGuide by remember { mutableStateOf(false) }

    // 打开抽屉/进入页面时刷新一次；刷新改为手动触发（按钮），不再自动定时刷新消耗资源
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    Column(Modifier.fillMaxSize()) {
        // 顶部：设备选择器 + 新建会话
        DeviceSelector(
            profiles = state.enabledProfiles,
            selectedId = state.deviceFilter,
            onlineIds = state.serveInfoByProfile.keys,
            expanded = deviceMenuOpen,
            onToggle = { deviceMenuOpen = !deviceMenuOpen },
            onSelect = {
                deviceMenuOpen = false
                viewModel.setDeviceFilter(it)
            },
            onNewSession = {
                if (state.experimentalNewSession) {
                    // 任务 540 路线 B：zcode 同款——先选设备与 workspace 再创建
                    newSessionDialogOpen = true
                } else {
                    viewModel.newSession { profile, tab -> onNewSessionCreated(profile, tab) }
                }
            },
            refreshing = state.refreshing,
            onRefresh = { viewModel.forceReload() },
            // 20261220 新增：视图模式切换
            viewMode = viewMode,
            onToggleViewMode = {
                viewMode = if (viewMode == ViewMode.TIME) ViewMode.PROJECT else ViewMode.TIME
            },
        )
        // 搜索框（A2；本地即时显示 + VM 200ms 防抖过滤）。
        // 任务 537 返修（1015 打回）：补显式触发/清除按钮（用户要求「加一个按键」）
        // + IME 回车；项目名与项目下会话均参与过滤（placeholder 语义同步）。
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        var localQuery by remember { mutableStateOf(state.searchQuery) }
        androidx.compose.material3.OutlinedTextField(
            value = localQuery,
            onValueChange = {
                localQuery = it
                viewModel.setSearchQuery(it)
            },
            placeholder = { Text("搜索项目和会话…") },
            singleLine = true,
            trailingIcon = {
                Row {
                    if (localQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            localQuery = ""
                            viewModel.clearSearch()
                        }) {
                            Icon(Icons.Filled.Clear, contentDescription = "清除搜索")
                        }
                    }
                    IconButton(onClick = {
                        viewModel.commitSearch(localQuery)
                        keyboard?.hide()
                    }) {
                        Icon(Icons.Filled.Search, contentDescription = "搜索")
                    }
                }
            },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Search,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onSearch = {
                    viewModel.commitSearch(localQuery)
                    keyboard?.hide()
                },
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        )
        // 状态筛选（tl2332：无失败信号时「失败」筛选禁用）
        FilterRow(
            current = state.filter,
            onSelect = { viewModel.setFilter(it) },
            isAvailable = { state.filterSupported(it) },
        )

        // 会话列表（占满剩余空间）
        // tl2476：刷新失败摘要横幅（非独占）——坏配置的失败原因 + 重试入口，
        // 好配置的项目树仍渲染在下方（验收 A1）。旧形态 error 独占列表区导致
        // 好配置数据永不可见 + 重试死循环（任务书 §1-P1）。
        state.renderLoadErrors?.let { errs ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        "⚠ $errs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { viewModel.refresh() }) {
                        Text("重试", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.profiles.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("⚔", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "还没有连接，先去「配置」添加",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                state.loading && state.filteredSessions.isEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                state.error != null ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(state.error!!, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = {
                                viewModel.clearError()
                                viewModel.refresh()
                            }) { Text("重试") }
                        }
                    }

                else -> {
                    if (state.searchQuery.isNotBlank()) {
                        // 任务 537 返修：搜索模式——跨项目扁平结果（会话标题过滤）
                        // + 项目名匹配的项目段（项目层参与过滤）；
                        // 无匹配明确提示（区别于「没在搜」）
                        SearchResultsList(
                            results = state.searchResults,
                            matchedProjects = state.matchedProjects,
                            loading = state.searchLoading,
                            density = state.density,
                            favorites = state.favorites,
                            onOpen = onSelectSession,
                            onOpenProject = { profileId, projectId ->
                                // 点匹配项目：清搜索回到项目树视图并展开该项目
                                viewModel.clearSearch()
                                viewModel.loadProjectSessions(profileId, projectId)
                            },
                            onDelete = { viewModel.deleteSession(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                        )
                    } else {
                        // 设备（serve pool 网关）→ 项目分组 → 项目 →（点项目展开）会话分组 → 会话
                        // 项目树来自 /manifest，与是否已有会话无关——三层列表必须始终渲染，
                        // 否则"暂无会话"占位会把懒加载入口挡死（0 会话的新网关场景）。
                        DeviceProjectList(
                            profiles = state.enabledProfiles,
                            state = state,
                            density = state.density,
                            onlineIds = state.serveInfoByProfile.keys,
                            favorites = state.favorites,
                            projectErrors = state.projectErrors,
                            onOpen = onSelectSession,
                            onDelete = { viewModel.deleteSession(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onExpandProject = viewModel::loadProjectSessions,
                            onCollapseProject = viewModel::collapseProject,
                            onToggleSection = viewModel::toggleSection,
                            onToggleStoppedSection = viewModel::toggleStoppedSection,
                            viewMode = viewMode,  // 20261220 新增：传递视图模式
                        )
                    }
                }
            }
        }

        // 底部：配置 + 使用指南 入口（向导按钮已删——配置页承载连接的添加/编辑/测试全流程）
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            TextButton(onClick = onOpenConfig, modifier = Modifier.weight(1f)) {
                Text("⚙ 配置")
            }
            TextButton(onClick = { showGuide = true }, modifier = Modifier.weight(1f)) {
                Text("📖 使用指南")
            }
        }
    }

    // 任务 540 路线 B：新建会话对话框（zcode 同款「新建会话 + workspace 选择」）。
    // 定位到新会话 → onSelectSession 直接进入（关抽屉+记录浏览位置）；
    // 未定位（列表刷新滞后）→ onNewSessionCreated 草稿兜底（会话已建成）。
    if (newSessionDialogOpen) {
        NewSessionDialog(
            state = state,
            viewModel = viewModel,
            onDismiss = { newSessionDialogOpen = false },
            onOpened = onSelectSession,
            onDraft = onNewSessionCreated,
        )
    }

    // tl2484: 使用指南对话框
    if (showGuide) {
        UsageGuideDialog(onDismiss = { showGuide = false })
    }
}

/** 设备筛选选择器（全部设备 + 各连接；在线状态点；右侧新建按钮） */
@Composable
private fun DeviceSelector(
    profiles: List<ConnectionProfile>,
    selectedId: String?,
    onlineIds: Set<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (String?) -> Unit,
    onNewSession: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    // 20261220 新增：视图模式切换
    viewMode: ViewMode = ViewMode.TIME,
    onToggleViewMode: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth()) {
        Card(
            onClick = onToggle,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val online = if (selectedId == null) onlineIds.size else if (selectedId in onlineIds) 1 else 0
                    Text("●", color = if (online > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        when {
                            selectedId == null -> "全部设备（${profiles.size}）"
                            else -> profiles.firstOrNull { it.id == selectedId }?.name ?: "选择设备"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 8.dp).weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("▾", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // 当前选中设备的 URL（独立一行，超长省略，不与刷新/新建按钮挤在同一行）
                val selectedUrl = profiles.firstOrNull { it.id == selectedId }?.baseUrl
                if (selectedUrl != null) {
                    Text(
                        selectedUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 16.dp, top = 2.dp),
                    )
                }
            }
        }
        // 手动刷新 + 新建会话按钮（独立一行，不再覆盖设备卡）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            // 20261220 新增：视图切换按钮（时间视图 / 项目组织视图）
            IconButton(
                onClick = { onToggleViewMode() },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    if (viewMode == ViewMode.TIME) Icons.Filled.DateRange else Icons.Filled.List,
                    contentDescription = if (viewMode == ViewMode.TIME) "切换到项目视图" else "切换到时间视图",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !refreshing,
                modifier = Modifier.size(36.dp),
            ) {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新会话列表",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            TextButton(onClick = onNewSession) {
                Text("＋ 新建", style = MaterialTheme.typography.labelMedium)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = onToggle) {
            DropdownMenuItem(
                text = { Text("全部设备（${profiles.size}）") },
                onClick = { onSelect(null) },
            )
            profiles.forEach { profile ->
                DropdownMenuItem(
                    text = {
                        Text(
                            buildString {
                                append(profile.name)
                                if (profile.id in onlineIds) append("  ●在线")
                            },
                        )
                    },
                    onClick = { onSelect(profile.id) },
                )
            }
        }
    }
}

/**
 * 任务 540 路线 B：新建会话对话框（zcode 同款「新建会话 + workspace 选择」）。
 * 设备（多连接时 FilterChip 行）→ workspace 列表（网关 /manifest 项目；排除虚拟
 * Global——网关只内联其 sessions/history，POST /new 回 501）+「默认工作区」
 * （profile 自带路由，直连即 serve 自身）。创建成功：定位到新会话 → onOpened
 * 直接进入；未定位（列表刷新滞后）→ onDraft 草稿兜底；失败对话框内提示可重试。
 */
@Composable
private fun NewSessionDialog(
    state: SessionListUiState,
    viewModel: SessionListViewModel,
    onDismiss: () -> Unit,
    onOpened: (AggregatedSession) -> Unit,
    onDraft: (ConnectionProfile, com.grandcouncil.remote.api.dto.TabListEntryDto?) -> Unit,
) {
    // 目标设备：设备筛选优先，否则第一个连接（与既有「＋ 新建」一致）
    var profileId by remember {
        mutableStateOf(
            state.deviceFilter?.takeIf { id -> state.profiles.any { it.id == id } }
                ?: state.profiles.firstOrNull()?.id,
        )
    }
    val profile = state.profiles.firstOrNull { it.id == profileId }
    // workspace 候选：网关 /manifest 项目（排除虚拟 Global：无 serve 进程，POST /new 网关回 501）
    val projects = state.projectsByProfile[profileId].orEmpty()
        .filter { it.id != "global" && it.root != "Global" }
    // 选中 workspace（值=projectId；null=不经项目前缀的「默认工作区」）。
    // 初值：profile 自带 projectId；未配置且网关有项目 → 预选第一个项目。
    var selectedProjectId by remember(profileId) {
        mutableStateOf(profile?.projectId ?: projects.firstOrNull()?.id)
    }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("新建会话") },
        text = {
            Column {
                if (state.profiles.size > 1) {
                    Text(
                        "设备",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        items(state.profiles, key = { "${it.id}-${it.identityKey()}" }) { p ->
                            FilterChip(
                                selected = p.id == profileId,
                                onClick = { profileId = p.id },
                                label = {
                                    Text(
                                        if (p.id in state.serveInfoByProfile.keys) "● ${p.name}"
                                        else p.name,
                                    )
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Workspace",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 「默认工作区」= profile 自带 projectId 路由（直连即 serve 自身工作区）
                WorkspaceRow(
                    label = "默认工作区",
                    dotColor = projectColor(""),
                    selected = selectedProjectId == profile?.projectId,
                    onClick = { selectedProjectId = profile?.projectId },
                )
                projects.forEach { project ->
                    WorkspaceRow(
                        label = project.name.ifBlank { project.id },
                        dotColor = projectColor(project.color),
                        selected = selectedProjectId == project.id,
                        onClick = { selectedProjectId = project.id },
                    )
                }
                if (errorText != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        errorText!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(
                    enabled = profile != null,
                    onClick = {
                        val p = profile ?: return@TextButton
                        errorText = null
                        busy = true
                        viewModel.createSessionInWorkspace(p, selectedProjectId) { result ->
                            busy = false
                            result.fold(
                                onSuccess = { created ->
                                    onDismiss()
                                    if (created != null) {
                                        onOpened(created)
                                    } else {
                                        // 未定位到（列表刷新滞后）：落草稿，会话稍后在列表可见
                                        onDraft(p.copy(projectId = selectedProjectId), null)  // tl2373: workspace 新建走草稿（createSessionInWorkspace 无 tab）
                                    }
                                },
                                onFailure = { e -> errorText = newSessionErrorText(e) },
                            )
                        }
                    },
                ) { Text("创建") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        },
    )
}

/** 新建失败文案（区分忙/路由缺失/虚拟区，其余原样透出）。用用户能懂的说法，不出现 workspace / 网关等内部词 */
private fun newSessionErrorText(e: Throwable): String {
    val msg = e.message ?: "未知错误"
    return when {
        msg.contains("409") -> "服务正忙（回合运行中），请稍后再试"
        msg.contains("501") -> "这个项目不支持在这里新建会话"
        msg.contains("404") -> "找不到这个项目（电脑端可能没有它，或服务版本过旧）"
        else -> "新建失败：$msg"
    }
}

/** workspace 单行（色点 + 名称 + 单选指示；对话框内用） */
@Composable
private fun WorkspaceRow(
    label: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(dotColor, CircleShape))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (selected) "●" else "○",
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun FilterRow(
    current: SessionFilter,
    onSelect: (SessionFilter) -> Unit,
    isAvailable: (SessionFilter) -> Boolean = { true },
) {
    // tl2337：筛选栏可见性——当前筛选高亮 + 横向可滚动提示（末项可见）
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(SessionFilter.entries) { filter ->
            val available = isAvailable(filter)
            FilterChip(
                selected = current == filter,
                // tl2332：无失败信号时该筛选不可用（隐藏/禁用，避免固定返回空表）
                onClick = { if (available) onSelect(filter) },
                enabled = available,
                label = { Text(filter.label) },
                // tl2337：当前筛选用主色高亮，其余用默认色（可发现性）
                colors = if (current == filter) {
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                } else {
                    FilterChipDefaults.filterChipColors()
                },
            )
        }
    }
}

/** 搜索结果列表（任务 537 返修）：会话标题匹配（跨项目扁平罗列，showDevice 区分多设备）
 *  + 项目名匹配的项目段（项目层参与过滤；点击=清搜索并展开该项目）。
 *  两者皆空明确提示「无匹配项目和会话」；加载中显示转圈——不再让用户误读「没搜到 vs 没在搜」。 */
@Composable
private fun SearchResultsList(
    results: List<AggregatedSession>,
    matchedProjects: List<Pair<ConnectionProfile, ProjectEntryDto>>,
    loading: Boolean,
    density: DensityPreset,
    favorites: Set<String>,
    onOpen: (AggregatedSession) -> Unit,
    onOpenProject: (profileId: String, projectId: String) -> Unit,
    onDelete: (AggregatedSession) -> Unit,
    onToggleFavorite: (AggregatedSession) -> Unit,
) {
    when {
        loading && results.isEmpty() && matchedProjects.isEmpty() ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        results.isEmpty() && matchedProjects.isEmpty() ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "无匹配项目和会话",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            if (matchedProjects.isNotEmpty()) {
                item(key = "srch-proj-header") {
                    Text(
                        "匹配项目",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                matchedProjects.forEach { (profile, project) ->
                    item(key = "srch-proj-${profile.id}:${project.id}") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenProject(profile.id, project.id) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(10.dp)
                                    .background(projectColor(project.color), CircleShape)
                            )
                            Text(
                                project.name.ifBlank { project.id },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp).weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "▸",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (results.isNotEmpty()) {
                item(key = "srch-sess-header") {
                    Text(
                        "匹配会话",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                items(
                    results,
                    key = { "${it.profile.id}:${it.session.id}" },
                ) { item ->
                    SessionItem(
                        item = item,
                        density = density,
                        showDevice = true,
                        isFavorite = "${item.profile.id}:${item.session.id}" in favorites,
                        onClick = { onOpen(item) },
                        onDelete = { onDelete(item) },
                        onToggleFavorite = { onToggleFavorite(item) },
                    )
                }
            }
        }
    }
}

/** 按项目分组的会话列表（组头=设备名+在线状态；左滑删除） */
// projectColor maps a desktop project color token (amber/blue/green/...) to a
// Compose Color for the session-group header dot / accent. Unknown tokens fall
// back to the theme primary.
private fun projectColor(token: String): Color = when (token.trim().lowercase()) {
    "amber" -> Color(0xFFF5A623)
    "blue" -> Color(0xFF4A90D9)
    "green" -> Color(0xFF3CA757)
    "red" -> Color(0xFFD64545)
    "purple" -> Color(0xFF8E5AC8)
    "orange" -> Color(0xFFE8842C)
    "teal" -> Color(0xFF2AA7A0)
    else -> Color(0xFF6B7280)
}

/** 设备（serve pool 网关）→ 项目分区（Global / 运行中 / 未运行的项目）→ 项目 →（点项目展开）会话按日期分组 → 会话。
 *  设备层只列项目（/manifest，懒加载）；点项目才拉该项目会话（不接管）。 */
@Composable
private fun DeviceProjectList(
    profiles: List<ConnectionProfile>,
    state: SessionListUiState,
    density: DensityPreset,
    onlineIds: Set<String>,
    favorites: Set<String>,
    projectErrors: Map<String, String>,
    onOpen: (AggregatedSession) -> Unit,
    onDelete: (AggregatedSession) -> Unit,
    onToggleFavorite: (AggregatedSession) -> Unit,
    onExpandProject: (profileId: String, projectId: String) -> Unit,
    onCollapseProject: () -> Unit,
    onToggleSection: (key: String) -> Unit,
    onToggleStoppedSection: (profileId: String) -> Unit,
    // 20261220 新增：视图模式（TIME=时间视图，PROJECT=项目组织视图）
    viewMode: ViewMode = ViewMode.TIME,
) {
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
        profiles.forEach { profile ->
            val projects = state.projectsByProfile[profile.id].orEmpty()
            item(key = "device-${profile.id}") {
                val online = profile.id in onlineIds
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (online) "●" else "○",
                        color = if (online) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        profile.name,
                        style = SessionListTier.PROJECT.textStyle(),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            if (projects.isEmpty()) {
                item(key = "empty-${profile.id}") {
                    Text(
                        "该设备没有项目（或加载中）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            } else {
                // tl2364（用户 20261219）：扁平化——不区分 Global 置顶/未运行项目折叠区，
                // 所有项目按 group 分组平铺，组内保持 manifest 顺序（与 rx 端顺序对齐）。
                val sections = projectSections(projects)
                val collapsed = state.sectionCollapsed
                sections.groups.forEach { group ->
                    val gk = sectionKeyForProjectGroup(profile.id, group.projects.first())
                    // 没配分组（组名为空）就不显示分组标题
                    if (group.name.isNotBlank()) {
                        item(key = "group-$gk") {
                            GroupHeader(title = group.name, collapsed = gk in collapsed, onToggle = { onToggleSection(gk) })
                        }
                    }
                    if (gk !in collapsed) {
                        group.projects.forEach { project ->
                            projectWithSessions(
                                profile, project, state, density, favorites, projectErrors,
                                onOpen, onDelete, onToggleFavorite, onExpandProject, onCollapseProject, onToggleSection,
                                viewMode,  // 20261220 新增：传递视图模式
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 一个项目在列表里占的条目：项目行，加上展开后的状态行或会话。
 * 会话再按日期分组（今天 / 昨天 / 更早；只有一个日期组时不显示标题，见 [showDayHeaders]），日期组可以收起。
 */
private fun LazyListScope.projectWithSessions(
    profile: ConnectionProfile,
    project: ProjectEntryDto,
    state: SessionListUiState,
    density: DensityPreset,
    favorites: Set<String>,
    projectErrors: Map<String, String>,
    onOpen: (AggregatedSession) -> Unit,
    onDelete: (AggregatedSession) -> Unit,
    onToggleFavorite: (AggregatedSession) -> Unit,
    onExpandProject: (profileId: String, projectId: String) -> Unit,
    onCollapseProject: () -> Unit,
    onToggleSection: (key: String) -> Unit,
    // 20261220 新增：视图模式（TIME=时间视图，PROJECT=项目组织视图）
    viewMode: ViewMode = ViewMode.TIME,
) {
    val key = "${profile.id}:${project.id}"
    val expanded = state.expandedProject == key
    // D9（20261127）：/manifest 带了项目的 state，实例 stopped 时在行上标出「未运行」。
    // 点开时请求照常发——网关会先把实例启动起来再应答，要等半分钟左右；等待期间
    // 展开区显示「正在请电脑启动」而不是干等（见下方 startingProjects 分支）。
    // 已经加载过会话的（比如之前运行时展开过）不标——缓存的历史会话照常可见。
    val cachedSessions = state.sessionsByProject[key]
    val notRunningMark = project.state == ProjectEntryDto.STATE_STOPPED && cachedSessions == null
    item(key = "project-$key") {
        val color = projectColor(project.color)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    if (expanded) onCollapseProject() else onExpandProject(profile.id, project.id)
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Text(
                project.name.ifBlank { project.id },
                style = SessionListTier.PROJECT.textStyle(),
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            if (notRunningMark) {
                Text(
                    stringResource(R.string.sessions_project_not_running),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            Text(
                if (expanded) "▾" else "▸",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (!expanded) return

    // tl2332：项目树也按真实状态筛选（与列表/搜索同一判定源）——绕过过滤=反例失败（验收④）
    val keySessions = cachedSessions.orEmpty().filter { s ->
        val agg = AggregatedSession(s, profile, projectId = project.id)
        val tab = state.tabsByProfile[profile.id]?.firstOrNull {
            it.sessionName == s.id || it.sessionPath == s.path
        }
        val states = realStatesOf(s, tab)
        matchesFilter(state.filter, states, "${profile.id}:${s.id}" in state.favorites)
    }
    val loadError = projectErrors[key]
    val isLoading = key in state.sessionsLoading
    if (loadError != null) {
        item(key = "sess-error-$key") {
            Text(
                "⚠ 加载会话失败：$loadError",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            )
        }
    } else if (isLoading && key in state.startingProjects) {
        // 点开时项目还没运行：这个请求是在等电脑把它启动起来，把这段等待说清楚
        item(key = "sess-starting-$key") {
            Text(
                stringResource(R.string.sessions_project_starting_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            )
        }
    } else if (isLoading) {
        // zcode 20261125 新发现②：拉取期间给反馈，避免展开后纯空白
        item(key = "sess-loading-$key") {
            Text(
                "加载会话中…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            )
        }
    } else if (keySessions.isEmpty()) {
        item(key = "sess-empty-$key") {
            Text(
                "该项目暂无会话",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            )
        }
    } else {
        val dayGroups = groupSessionsByMode(keySessions.map { AggregatedSession(it, profile, projectId = project.id) }, viewMode)
        val withHeaders = showDayHeaders(dayGroups)
        dayGroups.forEach { (day, list) ->
            val dk = sectionKeyForDay(profile.id, project.id, day)
            if (withHeaders) {
                item(key = "sess-day-$dk") {
                    DayHeader(
                        day = day,
                        count = list.size,
                        collapsed = dk in state.sectionCollapsed,
                        onToggle = { onToggleSection(dk) },
                    )
                }
            }
            if (!withHeaders || dk !in state.sectionCollapsed) {
                list.forEach { s ->
                    item(key = "sess-$key-${s.session.id}") {
                        SessionItem(
                            item = s,
                            density = density,
                            showDevice = false,
                            isFavorite = "${profile.id}:${s.session.id}" in favorites,
                            onClick = { onOpen(s) },
                            onDelete = { onDelete(s) },
                            onToggleFavorite = { onToggleFavorite(s) },
                        )
                    }
                }
            }
        }
    }
}

/** 分组标题（Global、电脑端配的项目分组）：可点击收起 / 展开。箭头放在左边，和项目行（箭头在右）区分开 */
@Composable
private fun GroupHeader(title: String, collapsed: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (collapsed) "▸" else "▾",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 6.dp),
        )
        Text(
            title,
            style = SessionListTier.PROJECT_GROUP.textStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 「未运行的项目（N）」：把停止的项目收成一行，默认收起（用户 20261127：列表东西太多）。
 * 点开它就是请电脑把那个项目启动起来，所以单独放、不跟正在用的项目混在一起。
 */
@Composable
private fun StoppedSummaryRow(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (expanded) "▾" else "▸",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 6.dp),
        )
        Text(
            stringResource(R.string.sessions_stopped_projects, count),
            style = SessionListTier.PROJECT_GROUP.textStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 项目里会话的日期分组标题（今天 / 昨天 / 更早 · 数量）：可点击收起 / 展开 */
@Composable
private fun DayHeader(day: String, count: Int, collapsed: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 44.dp, end = 24.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$day · $count",
            style = SessionListTier.SESSION_GROUP.textStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (collapsed) "▸" else "▾",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProjectGroupedList(
    groups: List<Pair<ConnectionProfile, List<AggregatedSession>>>,
    density: DensityPreset,
    onlineIds: Set<String>,
    favorites: Set<String>,
    onOpen: (AggregatedSession) -> Unit,
    onDelete: (AggregatedSession) -> Unit,
    onToggleFavorite: (AggregatedSession) -> Unit,
) {
    val vPad = if (density == DensityPreset.COMPACT) 2.dp else 4.dp
    val listState = rememberLazyListState()
    // 当前会话自动定位（仅首次进入时，滚动后不打扰）
    var autoLocated by remember { mutableStateOf(false) }
    LaunchedEffect(groups) {
        if (!autoLocated) {
            val idx = groups.flatMap { it.second }.indexOfFirst { it.session.isCurrent }
            if (idx >= 0) {
                listState.scrollToItem(idx)
                autoLocated = true
            }
        }
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        groups.forEach { (profile, sessions) ->
            item(key = "proj-${profile.id}") {
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Box(
                        Modifier.size(10.dp).background(projectColor(profile.color), CircleShape)
                    )
                    Text(
                        buildString {
                            append(profile.name)
                            append(if (profile.id in onlineIds) "  ●在线" else "  ○离线")
                            append("（${sessions.size}）")
                        },
                        style = SessionListTier.SESSION_GROUP.textStyle(),
                        color = if (profile.id in onlineIds) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            items(sessions, key = { "${it.profile.id}-${it.session.id}" }) { item ->
                SessionItem(
                    item = item,
                    density = density,
                    showDevice = false,
                    isFavorite = "${item.profile.id}:${item.session.id}" in favorites,
                    modifier = Modifier
                        .animateItem()
                        .padding(vertical = vPad),
                    onClick = { onOpen(item) },
                    onDelete = { onDelete(item) },
                    onToggleFavorite = { onToggleFavorite(item) },
                )
            }
        }
    }
}

/** 会话列表（日期分组；多设备时显示设备标签；长按菜单：删除/收藏） */
@Composable
private fun SessionGroupedList(
    sessions: List<AggregatedSession>,
    density: DensityPreset,
    multiDevice: Boolean,
    favorites: Set<String>,
    onOpen: (AggregatedSession) -> Unit,
    onDelete: (AggregatedSession) -> Unit,
    onToggleFavorite: (AggregatedSession) -> Unit,
    // 20261220 新增：视图模式（TIME=时间视图，PROJECT=项目组织视图）
    viewMode: ViewMode = ViewMode.TIME,
) {
    // 20261220 双视图改造：按 viewMode 分组（TIME=日期分组，PROJECT=按 group 分组）
    val grouped = remember(sessions, viewMode) { groupSessionsByMode(sessions, viewMode) }
    val vPad = if (density == DensityPreset.COMPACT) 2.dp else 4.dp
    val listState = rememberLazyListState()
    // 当前会话自动定位（仅首次进入时）
    var autoLocated by remember { mutableStateOf(false) }
    LaunchedEffect(sessions) {
        if (!autoLocated) {
            val idx = sessions.indexOfFirst { it.session.isCurrent }
            if (idx >= 0) {
                listState.scrollToItem(idx)
                autoLocated = true
            }
        }
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        grouped.forEach { (label, list) ->
            item(key = "day-$label") {
                Text(
                    label,
                    style = SessionListTier.SESSION_GROUP.textStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            items(list, key = { "${it.profile.id}-${it.session.id}" }) { item ->
                SessionItem(
                    item = item,
                    density = density,
                    showDevice = multiDevice,
                    isFavorite = "${item.profile.id}:${item.session.id}" in favorites,
                    modifier = Modifier
                        .animateItem()
                        .padding(vertical = vPad),
                    onClick = { onOpen(item) },
                    onDelete = { onDelete(item) },
                    onToggleFavorite = { onToggleFavorite(item) },
                )
            }
        }
    }
}

/** 会话列表视图模式（20261220 新增）：时间视图（今天/昨天/更早）vs 项目组织视图（按 group 分组） */
enum class ViewMode {
    TIME,      // 时间视图：按日期分组（今天/昨天/更早）
    PROJECT,   // 项目组织视图：按桌面会话分组（organization.Group）
}

/** 按日期分组（今天/昨天/更早）——会话名格式：YYYYMMDD-HHMMSS.xxx-model。项目里的会话也用它分组（见 ProjectSections.kt） */
/**
 * 会话分组（20261220 双视图改造）：
 * - TIME 模式：全部按日期分组（今天/昨天/更早）
 * - PROJECT 模式：按桌面会话分组（organization.Group.Title）优先，未分组的回退按日期
 *
 * 返回的每组标题：PROJECT 模式有 group 用 group 名，无 group 用日期标签；TIME 模式全部用日期标签。
 */
internal fun groupSessionsByMode(
    sessions: List<AggregatedSession>,
    mode: ViewMode,
): List<Pair<String, List<AggregatedSession>>> {
    return when (mode) {
        ViewMode.TIME -> groupByDay(sessions)  // 时间视图：全部按日期分组
        ViewMode.PROJECT -> {
            // 项目组织视图：按 group 分组优先，未分组的回退按日期
            val filed = mutableListOf<AggregatedSession>()
            val unfiled = mutableListOf<AggregatedSession>()
            sessions.forEach { if (it.session.group.isNotBlank()) filed.add(it) else unfiled.add(it) }
            val byGroup = linkedMapOf<String, MutableList<AggregatedSession>>()
            filed.forEach {
                val g = it.session.group.trim()
                byGroup.getOrPut(g) { mutableListOf() }.add(it)
            }
            val out = mutableListOf<Pair<String, List<AggregatedSession>>>()
            byGroup.forEach { (label, list) -> out.add(label to list) }
            out.addAll(groupByDay(unfiled))
            out
        }
    }
}

internal fun groupByDay(sessions: List<AggregatedSession>): List<Pair<String, List<AggregatedSession>>> {
    val today = LocalDate.now()
    val grouped = linkedMapOf<String, MutableList<AggregatedSession>>()
    sessions.forEach { item ->
        val day = parseSessionDate(item.session.id)
        val label = when (day) {
            null -> "更早"
            today -> "今天"
            today.minusDays(1) -> "昨天"
            else -> "更早"
        }
        grouped.getOrPut(label) { mutableListOf() }.add(item)
    }
    return grouped.toList()
}

private fun parseSessionDate(sessionId: String): LocalDate? = runCatching {
    LocalDate.parse(sessionId.take(8), DateTimeFormatter.BASIC_ISO_DATE)
}.getOrNull()

/** 相对时间（今天 HH:mm / 昨天 / N 天前 / 更早日期）——从会话名解析 YYYYMMDD-HHMMSS */
private fun relativeTime(sessionId: String): String? {
    val dt = runCatching {
        java.time.LocalDateTime.parse(
            sessionId.take(15),
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"),
        )
    }.getOrNull() ?: return null
    val now = java.time.LocalDateTime.now()
    val today = LocalDate.now()
    return when {
        dt.toLocalDate() == today -> "今天 ${dt.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        dt.toLocalDate() == today.minusDays(1) -> "昨天 ${dt.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        else -> "${java.time.temporal.ChronoUnit.DAYS.between(dt.toLocalDate(), today)} 天前"
    }
}

/**
 * 长按激活式滑动操作（常规交互，多款 app 同款）：
 * 长按内容 1s（触觉反馈 + 视觉高亮）→ 同一手势继续左滑 → 露出底层操作按钮（收藏/删除）；
 * 点击红色删除按钮才删除；未激活时左滑为普通滚动、点击为打开会话。
 */
@Composable
private fun SwipeRevealItem(
    onClick: () -> Unit,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable (close: () -> Unit) -> Unit,
    content: @Composable (activated: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val offsetX = remember { Animatable(0f) }
    val revealPx = with(LocalDensity.current) { 132.dp.toPx() }
    var activated by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    // 长按 400ms 激活（用户调整：1s 体感太长）
    val longPressMillis = 400L
    // 按钮点击后收起
    val close = {
        scope.launch { offsetX.animateTo(0f) }
        revealed = false
        activated = false
        onDeactivate()
    }

    Box(modifier.clipToBounds()) {
        // 底层：操作按钮（右对齐，横向排列；end padding 对齐卡片右缘，避免未滑动时露出缝隙）
        // tl2337：底层背景用 surfaceContainerLow（与卡片同色），避免静止卡片右缘露出红色删除背景
        Box(
            Modifier
                .matchParentSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            contentAlignment = Alignment.CenterEnd,
        ) {
            actions(close)
        }
        // 上层：内容（长按激活 + 左滑；translationX 渲染层变换，随 Animatable 实时更新）
        // 长按激活时给出看得见的反馈（用户 20261127：只有震动的话，用户没有感知）：
        // 卡片略微缩小（按下的手感），并向左探出一点，露出右侧操作区的边——提示「往左滑有操作」。
        // 开始拖动后，「探出」随滑动距离在头 20dp 内淡出，不与拖动位移叠加。
        val pressedScale by animateFloatAsState(
            if (activated) 0.97f else 1f,
            animationSpec = tween(150),
            label = "swipeRevealScale",
        )
        val peekPx = with(LocalDensity.current) { 20.dp.toPx() }
        val peek by animateFloatAsState(
            if (activated) -peekPx else 0f,
            animationSpec = tween(150),
            label = "swipeRevealPeek",
        )
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val base = offsetX.value
                    val peekFade = if (base == 0f) 1f else (1f + base / peekPx).coerceIn(0f, 1f)
                    translationX = base + peek * peekFade
                    scaleX = pressedScale
                    scaleY = pressedScale
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var lastX = down.position.x
                        // 阶段 1：1s 内等待 up（点击）/ 移动（滚动）；超时 = 长按激活
                        // （手指静止时无新事件，须用 withTimeoutOrNull 实现超时，与 detectTapGestures 同机制）
                        // 退出类型：0=点击 1=滚动/消费 2=长按激活
                        val exitKind = withTimeoutOrNull(longPressMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: return@withTimeoutOrNull 1
                                if (change.changedToUp()) return@withTimeoutOrNull 0
                                if (change.isConsumed) return@withTimeoutOrNull 1
                                if ((change.position - down.position).getDistance() > 12f) return@withTimeoutOrNull 1
                            }
                            1
                        }?.let { it } ?: 2
                        if (exitKind == 1) {
                            // 普通滚动：不消费，交给 LazyColumn
                            return@awaitEachGesture
                        }
                        if (exitKind == 0) {
                            // 点击
                            if (revealed) {
                                scope.launch { offsetX.animateTo(0f) }
                                revealed = false
                                activated = false
                                onDeactivate()
                            } else {
                                onClick()
                            }
                            return@awaitEachGesture
                        }
                        // 长按达成：激活 + 触觉反馈
                        activated = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onActivate()
                        // 阶段 2：同一手势继续左滑（不松手）
                        var offset = offsetX.value
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (change.changedToUp()) break
                            val dx = change.position.x - lastX
                            lastX = change.position.x
                            if (dx != 0f && change.position.x < down.position.x) {
                                change.consume()
                                offset = (offset + dx).coerceIn(-revealPx, 0f)
                                scope.launch { offsetX.snapTo(offset) }
                            }
                        }
                        // 松手判定：有滑动（>48px）即吸附露出，否则收起并取消激活
                        if (offset <= -48f) {
                            scope.launch { offsetX.animateTo(-revealPx) }
                            revealed = true
                        } else {
                            scope.launch { offsetX.animateTo(0f) }
                            revealed = false
                            activated = false
                            onDeactivate()
                        }
                    }
                },
        ) { content(activated) }
    }
}

@Composable
private fun SessionItem(
    item: AggregatedSession,
    density: DensityPreset,
    showDevice: Boolean,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val session = item.session
    val hPad = if (density == DensityPreset.COMPACT) 8.dp else 12.dp
    var activated by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    Box {
        SwipeRevealItem(
            onClick = onClick,
            onActivate = { activated = true },
            onDeactivate = { activated = false },
            modifier = modifier.fillMaxWidth(),
            actions = { close ->
                Row(
                    Modifier.padding(end = hPad).fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 收藏按钮（次要色）
                    IconButton(
                        onClick = {
                            close()
                            onToggleFavorite()
                        },
                        modifier = Modifier.fillMaxHeight().width(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = if (isFavorite) "取消收藏" else "收藏会话",
                            tint = if (isFavorite) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 删除按钮（红色）——点击才删除（触觉反馈）
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            close()
                            onDelete()
                        },
                        modifier = Modifier.fillMaxHeight().width(56.dp).background(MaterialTheme.colorScheme.error),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "删除会话",
                            tint = MaterialTheme.colorScheme.onError,
                        )
                    }
                }
            },
        ) { act ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                colors = CardDefaults.cardColors(
                    containerColor = if (act) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ),
            ) {
                Row(
                    Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            session.title,
                            style = SessionListTier.SESSION.textStyle(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                if (showDevice) append("${item.profile.name} · ")
                                // tl2478：最后消息时间（三档分层，对齐桌面 messageTimestamp.ts）；
                                // null/0 不渲染；relativeTime（从会话名解析）作兜底
                                sessionListTimestamp(session.mtimeMillis)?.let { append("$it · ") }
                                    ?: relativeTime(session.id)?.let { append("$it · ") }
                                append("${session.turns} 轮")
                                if (session.isCurrent) append(" · 当前")
                                if (act) append(" · 左滑查看操作")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (act) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isFavorite) {
                            Text("★", color = MaterialTheme.colorScheme.tertiary)
                        }
                        // tl2372: heldBy OTHER 锁图标已删除（接管模式全面移除，无所有权竞争）
                    }
                }
            }
        }
    }
}

/** ViewModel 工厂：注入 ConnectionStore/SessionRepository/SessionLabelsStore/AppPreferences/appContext */
class SessionListViewModelFactory(private val appContext: android.content.Context) :
    androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        return SessionListViewModel(
            ConnectionStore(appContext),
            SessionRepository(),
            SessionLabelsStore(appContext),
            AppPreferences(appContext),
            appContext,
        ) as T
    }
}

/** tl2484: 使用指南对话框 */
@Composable
private fun UsageGuideDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("使用指南") },
        text = {
            Column {
                // 连接方式以桌面版操作路径为主（GC 的目标用户装的是 Reasonix 桌面版）；
                // 命令行只作为「没有桌面版时」的进阶方式放在后面。
                // 第 1 步的前提：桌面版的「本地服务」是实验室里默认关闭的开关，
                // 关着时「集成与连接」下没有这个入口——新用户会在这里卡住，所以写进指南。
                GuideStep("1", "电脑上打开 Reasonix 桌面版 → 设置 → 实验室，在「资源治理」里把「本地服务」打开（已打开可跳过）。")
                GuideStep("2", "再到 设置 → 集成与连接 → 本地服务，开启「启用远程网关」。")
                GuideStep("3", "在同一页面点「复制连接」，得到一串地址和令牌。")
                GuideStep("4", "手机上点「添加连接」，把地址和令牌填进去（也可以扫码，或点「剪贴板」自动填入）。")
                GuideStep("5", "测试通过后保存，会话栏里就会出现这台电脑上的项目。点项目展开会话，点会话进入。")
                GuideStep("6", "会话如果正在电脑上使用，手机上先只能查看。点「获取所有权」后，还需要在电脑上弹出的提示里点「允许」（30 秒内），之后就可以在手机上输入。")
                GuideStep("7", "在会话栏里向左滑动可以删除会话。")
                Text(
                    "没有装桌面版？也可以在电脑上用命令行启动服务：\nreasonix serve --addr 0.0.0.0:18789 --auth token",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}

/** 使用指南里的一步：序号 + 说明 */
@Composable
private fun GuideStep(index: String, text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(
            "$index.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
