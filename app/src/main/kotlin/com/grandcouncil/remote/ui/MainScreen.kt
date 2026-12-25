package com.grandcouncil.remote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grandcouncil.remote.ui.config.ConfigScreen
import com.grandcouncil.remote.ui.demo.DemoChatScreen
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.connection.ConnectionStore
import com.grandcouncil.remote.connection.SessionKeepAliveService
import com.grandcouncil.remote.model.RemoteSession
// tl2372: HeldBy import 已删除（接管模式全面移除）
import com.grandcouncil.remote.model.AgentType
import com.grandcouncil.remote.repository.SessionRepository
import com.grandcouncil.remote.ui.sessions.AggregatedSession
import com.grandcouncil.remote.ui.sessions.SessionDetailScreen
import com.grandcouncil.remote.ui.sessions.SessionDrawerContent
import com.grandcouncil.remote.ui.sessions.isEffectivelyDifferentFrom
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/** 主区页面（向导页已删，20261213 用户拍板：配置页已足够承载添加连接，四步向导成为多余入口） */
enum class MainSection { CHAT, CONFIG, DEMO }

/**
 * 主界面（rikkahub 式布局）：左上汉堡 → 抽屉会话栏（默认折叠）；
 * 会话栏底部为「配置」入口；主区常驻聊天（选中会话后直接展示）。
 *
 * 任务 702 B⑤：[initialShareText] 非空时（系统分享 ACTION_SEND 进入）自动新建草稿会话
 * 并预填输入框；无可用连接时丢弃文本走空态引导；消费完回调 [onShareConsumed]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    initialShareText: String? = null,
    onShareConsumed: () -> Unit = {},
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(MainSection.CHAT) }
    var selectedSession by remember { mutableStateOf<AggregatedSession?>(null) }
    // tl2340：配置修改即时生效——当前会话持有的 profile 有生效性变更时，触发断开重连
    var reconnectRequest by remember { mutableStateOf<ConnectionProfile?>(null) }
    // 草稿聊天（新建会话后进入空白聊天，session=null）
    var draftProfile by remember { mutableStateOf<ConnectionProfile?>(null) }
    // 任务 702 B⑤：分享预填文本（随草稿传入详情页输入框，一次性消费）
    var draftInitialInput by remember { mutableStateOf<String?>(null) }
    val appContext = LocalContext.current.applicationContext
    val prefs = remember { AppPreferences(appContext) }

    // 是否已有连接；null=尚未读到（启动瞬间）。
    // 空态页据此区分「首次使用」与「已配置但未选会话」——后者不该再提示去添加连接。
    // 必须持续监听而不是启动时读一次：刚配置完第一条连接的那次启动里，
    // 主界面会继续显示「还没有连接任何电脑」（20261127 实测）。
    var hasConnection by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        ConnectionStore(appContext).profiles
            .catch { emit(emptyList()) }
            .collect { profiles -> hasConnection = profiles.isNotEmpty() }
    }

    // C5 启动恢复：上次浏览位置（连接+会话）→ 自动进入；此后记录浏览位置。
    // tl2371：恢复走项目内列表（listSessionsForProject，与打开路径一致）+ 自动展开侧栏。
    // 增强：一旦完成首条配置（存在任一 profile），开屏不再停留在空态——
    // 若上次会话不可用，自动进入该设备的最新会话；确实没有任何会话才保留空态。
    LaunchedEffect(Unit) {
        val profiles: List<ConnectionProfile> =
            runCatching { ConnectionStore(appContext).profiles.first() }.getOrDefault(emptyList())
        if (profiles.isNotEmpty() && selectedSession == null) {
            val lastProfileId = prefs.lastProfileId.firstOrNull()
            val lastSessionId = prefs.lastSessionId.firstOrNull()
            val lastProjectId = prefs.lastProjectId.firstOrNull()
            val profile = profiles.firstOrNull { it.id == lastProfileId }
                ?: profiles.first()
            // tl2371：优先走项目内列表（与 onSelectSession 打开路径一致，id 命名空间匹配）
            val repo = SessionRepository()
            val target: RemoteSession? = if (!lastProjectId.isNullOrBlank()) {
                repo.listSessionsForProject(profile, lastProjectId).getOrNull()
                    ?.firstOrNull { it.id == lastSessionId }
            } else null
                // 兜底：根级列表（旧配置/无 projectId）
                ?: repo.listSessions(profile).getOrNull()?.firstOrNull { it.id == lastSessionId }
                // tl2484: 不再兜底取第一个会话，避免随机恢复错误的会话
            if (target != null) {
                selectedSession = AggregatedSession(target, profile, lastProjectId)
                section = MainSection.CHAT
                // tl2371：自动展开侧栏（恢复后让用户看到会话列表上下文）
                scope.launch { drawerState.open() }
            }
            // tl2484: 如果 target 为 null，不兜底取第一个会话，显示空态让用户主动选择
        }
    }

    // tl2340：监听连接配置变更，发现当前会话 profile 有生效性变更即请求断开重连。
    // 只在会话详情页（selectedSession != null）触发；草稿/列表不涉及在飞连接。
    LaunchedEffect(selectedSession) {
        val held = selectedSession ?: return@LaunchedEffect
        ConnectionStore(appContext).profiles.collect { profiles ->
            val latest = profiles.firstOrNull { it.id == held.profile.id } ?: return@collect
            if (held.profile.isEffectivelyDifferentFrom(latest)) {
                reconnectRequest = latest
            }
        }
    }

    // 任务 702 B⑤：系统分享 → 新建草稿会话并预填（一次性；已有选中会话/草稿时只消费不覆盖）
    LaunchedEffect(initialShareText) {
        val text = initialShareText ?: return@LaunchedEffect
        if (selectedSession == null && draftProfile == null) {
            val profiles: List<ConnectionProfile> =
                runCatching { ConnectionStore(appContext).profiles.first() }.getOrDefault(emptyList())
            if (profiles.isNotEmpty()) {
                draftProfile = profiles.first()
                draftInitialInput = text
                section = MainSection.CHAT
            }
        }
        onShareConsumed()
    }

    // 浏览位置持久化：选中会话 / 新建草稿 / 退出会话（tl2371：含 projectId，恢复走项目内列表）
    fun rememberPosition(profile: ConnectionProfile?, sessionId: String?, projectId: String? = null) {
        scope.launch { prefs.setLastPosition(profile?.id, sessionId, projectId) }
    }

    // tl1552 前台保活：会话打开期间常驻前台服务（防系统杀后台断连；
    // SSE 事件流与租约心跳存活于详情 VM，选中态即「连接中」语义）。
    // 退出会话（选中态清空）或 Activity 结束（MainActivity.onDestroy）时停止。
    LaunchedEffect(selectedSession != null || draftProfile != null) {
        if (selectedSession != null || draftProfile != null) {
            SessionKeepAliveService.start(
                appContext,
                selectedSession?.session?.title ?: draftProfile?.name ?: "远程会话",
            )
        } else {
            SessionKeepAliveService.stop(appContext)
        }
    }

    // 自定义抽屉（Material3 ModalNavigationDrawer 的 gesturesEnabled=false 会同时
    // 禁用 scrim 点击——会话列表左滑删除需要禁拖动手势，故自绘：scrim 点击收起 + 宽度 60%）
    Box(Modifier.fillMaxSize()) {
        // 通知深链：open_session extra → 打开会话栏（列表页）供用户选择
        val activity = LocalContext.current as? android.app.Activity
        LaunchedEffect(Unit) {
            if (activity?.intent?.hasExtra("open_session") == true) {
                drawerState.open()
                activity.intent.removeExtra("open_session")
            }
        }
        Scaffold(
            topBar = {
                // tl2335：合并聊天与配置双顶栏——主行放菜单、会话名；次行放设备、项目和连接模式或只读原因
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = "菜单")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                when (section) {
                                    MainSection.CHAT -> selectedSession?.session?.title ?: "会话"
                                    MainSection.CONFIG -> "配置"
                                    MainSection.DEMO -> "演示"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // 次行：设备、项目和连接模式或只读原因
                            if (section == MainSection.CHAT && selectedSession != null) {
                                val sel = selectedSession
                                Text(
                                    buildString {
                                        append(sel?.profile?.name ?: "")
                                        if (!sel?.projectId.isNullOrBlank()) append(" · ${sel?.projectId}")
                                        // tl2372: desktopProxyMode 已移除（恒代理）——不再显示「· 代理」后缀
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                )
            },
        ) { padding ->
            when (section) {
                MainSection.CHAT -> {
                    val selected = selectedSession
                    val draft = draftProfile
                    when {
                        selected != null -> SessionDetailScreen(
                            profile = selected.profile.copy(projectId = selected.projectId),
                            session = selected.session,
                            reconnectProfile = reconnectRequest,
                            onReconnectConsumed = { newProfile ->
                                // tl2340：重连请求被消费后，同步会话持有的 profile（后续 diff 不再误触发）
                                reconnectRequest = null
                                selectedSession = selectedSession?.copy(profile = newProfile)
                            },
                            modifier = Modifier.padding(padding),
                            // tl2373：新建对话后切换到新会话（同项目下）
                            onNewChat = { tabEntry ->
                                if (tabEntry != null) {
                                    // openTab 返回新 tab 信息，构造 RemoteSession 并切换
                                    scope.launch {
                                        val latest = runCatching {
                                            ConnectionStore(appContext).profiles.first()
                                                .firstOrNull { it.id == selected.profile.id }
                                        }.getOrNull() ?: selected.profile
                                        // 构造新会话对象（从 tabEntry 提取 sessionName/sessionPath）
                                        val newSession = RemoteSession(
                                            id = tabEntry.sessionName ?: tabEntry.tabId,
                                            title = tabEntry.title.ifBlank { "新对话" },
                                            turns = 0,
                                            isCurrent = true,
                                            agent = AgentType.MIMO_CODE,
                                            path = tabEntry.sessionPath ?: "",
                                        )
                                        selectedSession = AggregatedSession(newSession, latest, tabEntry.projectId)
                                        rememberPosition(latest, newSession.id, tabEntry.projectId)
                                    }
                                }
                            },
                            // 任务 540：派生子会话后直接切换选中（浏览位置同步记录）
                            onOpenSession = { created ->
                                if (created != null) {
                                    // tl2340：换会话时按最新存储的 profile 组装（不沿用可能已过期的旧引用）
                                    scope.launch {
                                        val latest = runCatching {
                                            ConnectionStore(appContext).profiles.first()
                                                .firstOrNull { it.id == selected.profile.id }
                                        }.getOrNull() ?: selected.profile
                                        selectedSession = AggregatedSession(created, latest, selected?.projectId)
                                        rememberPosition(latest, created.id, selected?.projectId)
                                    }
                                }
                            },
                        )

                        draft != null -> SessionDetailScreen(
                            profile = draft,
                            session = null,
                            modifier = Modifier.padding(padding),
                            // 任务 702 B⑤：分享文本预填（一次性，读取即消费防组合重复注入）
                            initialInputText = draftInitialInput.also { if (it != null) draftInitialInput = null },
                        )

                        else -> ChatEmptyHint(
                            modifier = Modifier.padding(padding),
                            // null（尚未读到连接）按「没有连接」显示，读到后立即纠正；避免启动瞬间闪一下错误文案
                            hasConnection = hasConnection == true,
                            // 空态「添加连接」直接落配置页（向导已删，配置页的连接管理承载添加/编辑/测试）
                            onAddConnection = {
                                section = MainSection.CONFIG
                                scope.launch { drawerState.close() }
                            },
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                        )
                    }
                }

                MainSection.CONFIG -> ConfigScreen(Modifier.padding(padding))
                MainSection.DEMO -> DemoChatScreen(onBack = { section = MainSection.CHAT })
            }
        }

        // scrim：点击主区任意位置收起抽屉
        androidx.compose.animation.AnimatedVisibility(
            visible = drawerState.isOpen,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable { scope.launch { drawerState.close() } },
            )
        }

        // 抽屉面板：宽度 60%（手机竖屏下约一屏 60%；动画左滑入）
        androidx.compose.animation.AnimatedVisibility(
            visible = drawerState.isOpen,
            enter = androidx.compose.animation.slideInHorizontally(initialOffsetX = { -it }) +
                androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutHorizontally(targetOffsetX = { -it }) +
                androidx.compose.animation.fadeOut(),
        ) {
            // tl2347: 横屏模式下抽屉宽度过宽（60%），动态适配屏幕方向
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val drawerWidthFraction = if (isLandscape) 0.35f else 0.6f

            ModalDrawerSheet(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(drawerWidthFraction),
            ) {
                SessionDrawerContent(
                    onSelectSession = {
                        selectedSession = it
                        draftProfile = null
                        section = MainSection.CHAT
                        rememberPosition(it.profile, it.session.id, it.projectId)
                        scope.launch { drawerState.close() }
                    },
                    onOpenConfig = {
                        section = MainSection.CONFIG
                        scope.launch { drawerState.close() }
                    },
                    onNewSessionCreated = { profile, tab ->
                        // tl2373：代理模式新建有 tab → 进真实会话（非草稿，草稿代理模式无法加载）；无 tab=直连草稿
                        if (tab != null) {
                            val session = RemoteSession(
                                id = tab.sessionName ?: tab.tabId,
                                title = tab.title.ifBlank { tab.desktopLabel.ifBlank { "新会话" } },
                                turns = 0,
                                isCurrent = true,
                                // tl2372: heldBy 字段已删除（接管模式全面移除）
                                agent = com.grandcouncil.remote.model.AgentType.REASONIX,
                                path = tab.sessionPath ?: "",
                            )
                            selectedSession = AggregatedSession(session, profile, tab.projectId)
                            draftProfile = null
                            section = MainSection.CHAT
                            // tl2484: 保存 projectId 以便启动恢复
                            rememberPosition(profile, session.id, tab.projectId)
                        } else {
                            selectedSession = null
                            draftProfile = profile
                            section = MainSection.CHAT
                            // tl2484: 草稿路径只更新 profileId，不清除 sessionId/projectId
                            scope.launch {
                                prefs.setLastPosition(profile.id, prefs.lastSessionId.firstOrNull(), prefs.lastProjectId.firstOrNull())
                            }
                        }
                        scope.launch { drawerState.close() }
                    },
                )
            }
        }
    }
}

/**
 * 未选会话时的主区提示（C4 空态）。
 * 两种形态：没有连接 → 引导去添加连接（首次使用）；已有连接 → 引导打开会话栏选会话，
 * 不再提示「首次使用 / 添加连接」（已配置的用户看到那句会以为配置丢了）。
 */
@Composable
private fun ChatEmptyHint(
    modifier: Modifier = Modifier,
    hasConnection: Boolean = false,
    onAddConnection: () -> Unit = {},
    onOpenDrawer: () -> Unit = {},
) {
    var showGuide by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("⚔", style = MaterialTheme.typography.displayMedium)
            Text(
                if (hasConnection) "从左侧会话栏选择一个会话开始"
                else "还没有连接任何电脑",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (hasConnection) {
                Text(
                    "点左上角 ☰ 或下方按钮打开会话栏",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenDrawer) { Text("☰ 打开会话栏") }
                }
            } else {
                Text(
                    "先添加一个连接，才能看到电脑上的会话",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddConnection) { Text("➕ 添加连接") }
                }
            }
        }
    }
    if (showGuide) {
        AlertDialog(
            onDismissRequest = { showGuide = false },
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
                TextButton(onClick = { showGuide = false }) { Text("知道了") }
            },
        )
    }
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
