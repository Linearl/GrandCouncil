package com.grandcouncil.remote.ui.sessions

import android.content.Context
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.grandcouncil.remote.agent.AgentAdapterFactory
import com.grandcouncil.remote.agent.Feature
import com.grandcouncil.remote.api.dto.ApprovalEventDto
import com.grandcouncil.remote.api.dto.AskEventDto
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.ui.AppPreferences
import com.grandcouncil.remote.ui.theme.DensityPreset
// tl2372: HeldBy import 已删除（接管模式全面移除）
import com.grandcouncil.remote.model.RemoteMessage
import com.grandcouncil.remote.model.RemoteSession
import com.grandcouncil.remote.model.Role
import com.grandcouncil.remote.model.ToolCall
import com.grandcouncil.remote.model.ToolCallStatus
import com.grandcouncil.remote.ui.components.MessageContent
import com.grandcouncil.remote.ui.components.messageTimestamp
import com.grandcouncil.remote.ui.components.ProcessCard
import com.grandcouncil.remote.ui.components.ProcessStepRow
import com.grandcouncil.remote.ui.components.ReasoningProcessStep
import com.grandcouncil.remote.ui.components.TextProcessStep
import com.grandcouncil.remote.ui.components.ToolProcessStep
import com.grandcouncil.remote.ui.components.MessageTts
import com.grandcouncil.remote.ui.export.SessionExporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.grandcouncil.remote.repository.SessionRepository
import com.grandcouncil.remote.ui.theme.ReasonixColors
import kotlin.math.roundToInt

/**
 * 会话详情（P0-2 聊天页）：
 * 全屏（底部三栏隐藏），底部输入框（busy 时变 Stop）。
 * 消息流：用户/助手气泡、推理折叠、工具卡片（状态色）、审批卡片、状态条。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    profile: ConnectionProfile,
    session: RemoteSession?,
    modifier: Modifier = Modifier,
    defaultModel: String? = null,  // B+C：新会话默认模型（用于标注）
    onNewChat: (tabEntry: com.grandcouncil.remote.api.dto.TabListEntryDto?) -> Unit = {},
    /** 任务 540：派生成功后导航进子会话（null=列表尚未刷新，仅提示） */
    onOpenSession: (RemoteSession?) -> Unit = {},
    /** 任务 702 B⑤：系统分享进入时预填输入框（仅首次组合生效，一次性） */
    initialInputText: String? = null,
    /** tl2340：配置修改即时生效——非空表示连接配置已变、需断开重连（消费后回调清空） */
    reconnectProfile: ConnectionProfile? = null,
    onReconnectConsumed: (ConnectionProfile) -> Unit = {},
    viewModel: SessionDetailViewModel = viewModel(
        factory = SessionDetailViewModelFactory(
            profile = profile,
            session = session,
            appContext = LocalContext.current.applicationContext,
        ),
        key = "detail-${session?.id ?: "draft"}",
    ),
) {
    val state by viewModel.uiState.collectAsState()
    // tl2330：输入框绑定到会话身份隔离的草稿（state.input），切换会话各留各的。
    // 不再用无键 remember——那会让 A 的输入串到 B（tl2330 现场）。
    val input = state.input
    val setInput: (String) -> Unit = { viewModel.setInput(it) }
    // 思考档位选择底部弹层（文档 §2.4：上拉菜单，滑杆+刻度行）
    var effortSheetOpen by remember { mutableStateOf(false) }
    // 用户输入预览模式（右上角 📋，对标 rikkahub Chat Options）
    var previewMode by remember { mutableStateOf(false) }
    // tl2475 Q6：待办列表底部弹层
    var todosSheetOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 密度联动（问题二：紧凑模式下工具区更紧凑）
    val prefs = remember { AppPreferences(context) }
    var density by remember { mutableStateOf(DensityPreset.COMFORTABLE) }
    LaunchedEffect(Unit) { prefs.density.collect { density = it } }
    // tl2330：系统分享进入时预填草稿（一次性，写入本会话隔离草稿）
    LaunchedEffect(initialInputText) {
        initialInputText?.takeIf { it.isNotBlank() }?.let { viewModel.setInput(input.ifBlank { it }) }
    }
    // T5 发送失败恢复输入框文本
    LaunchedEffect(state.restoreInput) {
        state.restoreInput?.let { restored ->
            setInput(restored)
            viewModel.clearRestoreInput()
        }
    }
    val listState = rememberLazyListState()
    // tl2352: 贴底状态跟踪（GC 端独立状态，与 rx 端无关）
    val isAtBottom by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = listState.layoutInfo.totalItemsCount
            lastVisible >= totalItems - 2 // 最后 2 个 item 内视为贴底
        }
    }
    var shouldAutoScroll by remember { mutableStateOf(true) }
    // 用户向上滚动时停止自动滚动，滚动到底部时恢复
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            shouldAutoScroll = isAtBottom
        }
    }
    // 历史消息按 turn 聚合：同一轮多工具过程合并为 ProcessCard（避免逐条平铺）
    val grouped = remember(state.messages) { groupMessages(state.messages) }
    // tl2372: 恒代理——无 readOnly/heldByMe/takeover 状态，输入始终可用
    val readOnly = false
    val heldByMe = false
    // tl2372: cardCollapsed/heldCardCollapsed/waitingDesktopConfirm 已删除（接管模式全面移除）
    // 点击消息区空白收起软键盘
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // 每次进入（会话切换/组合重建）强制重新加载，避免旧快照/残留流式状态
    LaunchedEffect(session?.id) { viewModel.load() }

    // 操作失败的可见反馈（发送失败 / 审批模式切换失败）。
    // 用 Snackbar 而不是 Toast：它会停留在输入栏上方直到用户看过（可手动关），
    // 不会像 Toast 那样几秒后自己消失、也不受系统对后台应用 Toast 的限制。
    val actionNoticeHost = remember { SnackbarHostState() }
    LaunchedEffect(state.actionNotice) {
        state.actionNotice?.let { msg ->
            // 先清掉上一条，避免连续失败时排队堆积
            actionNoticeHost.currentSnackbarData?.dismiss()
            actionNoticeHost.showSnackbar(
                message = msg,
                duration = SnackbarDuration.Long,
            )
            viewModel.clearActionNotice()
        }
    }

    // GC-22：图片选择器——读流→base64→ViewModel 上传拿 @ref（内容物化 PC 端，无手机路径外泄）
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val base64 = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("无法读取图片")
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }.getOrNull()
                }
                if (base64 != null) {
                    val mime = context.contentResolver.getType(uri) ?: "image/png"
                    viewModel.attachImage(base64, mime)
                } else {
                    Toast.makeText(context, "读取图片失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // tl2340：配置已修改 → 断开此前的会话连接并按新配置重连（文案=CONFIG_RECONNECTING_NOTICE）
    LaunchedEffect(reconnectProfile) {
        reconnectProfile?.let { newProfile ->
            viewModel.reconnectOnProfileChange(newProfile)
            onReconnectConsumed(newProfile)
        }
    }

    // GC-22：附件上传失败提示（成功提示走 statusText），消费后清空
    LaunchedEffect(state.attachmentError) {
        state.attachmentError?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearAttachmentNotice()
        }
    }

    // 工作中滚动展示（聊天滚动跟随修复指导）：snapshotFlow 持续监听可见项——
    // 推理/工具/文本任何更新都触发判定；生成中 + 用户未滚动 + 底部附近 +
    // 距上次用户滚动 > 1.5s 才瞬时 scrollToItem；生成结束不强制拉回
    val autoScrollEnabled by prefs.autoScroll.collectAsState(initial = true)
    rememberAutoScrollFollower(
        listState = listState,
        loading = state.running,
        enabled = autoScrollEnabled,
    )
    // 自己发送消息后滚到底（用户主动行为，独立于跟随开关）
    LaunchedEffect(state.messages.size) {
        if (state.messages.lastOrNull()?.role == Role.USER) {
            val count = grouped.size + if (state.streaming != null) 1 else 0
            if (count > 0) listState.scrollToItem(count - 1)
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(actionNoticeHost) },
        topBar = { null }, // tl2335：合并双顶栏——标题与设备/项目信息由 MainScreen 主顶栏承载
        // tl2475 Q5：内层 Scaffold 关掉 contentWindowInsets——外层 MainScreen Scaffold 的 topBar
        // 已吃掉状态栏/systemBars 顶内边距，内层再默认叠一层 systemBars 顶 inset = 标题与工具行之间
        // 多出一块空白（用户报障「标题中间有一块空出来的区域」）。置零即干掉该空白。
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column {
                // T7 上下文用量条（used/window token，进度条 + 颜色随占比）
                val used = state.contextUsed
                val window = state.contextWindow
                if (used != null && window != null && window > 0) {
                    val pct = (used * 100 / window).coerceIn(0, 100)
                    val barColor = when {
                        pct > 85 -> MaterialTheme.colorScheme.error
                        pct > 60 -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "上下文 ${pct}%（${used / 1000f}k / ${window / 1000f}k tokens）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            progress = { pct / 100f },
                            color = barColor,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp, bottom = 3.dp)
                                .height(3.dp),
                        )
                    }
                }
                if (state.running) {
                    Text(
                        state.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // tl2340：配置修改即时生效——断开重连期间的状态条（不依赖 running，配置改动时
                // 未必在生成中；文案单一真相源=CONFIG_RECONNECTING_NOTICE）
                if (state.statusText == CONFIG_RECONNECTING_NOTICE) {
                    Text(
                        state.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f))
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // tl2222 代理模式：disposition 驱动的状态条（「已排队，回合结束后发送」）
                if (state.inboxDisposition != null && !state.running) {
                    val dispositionLabel = when (state.inboxDisposition) {
                        "followup" -> "已排队，回合结束后发送"
                        "immediate" -> "已发送，桌面正在处理…"
                        else -> "已提交"
                    }
                    Text(
                        dispositionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f))
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // Suggestion 胶囊（本地规则；非生成中显示，点击直接发送）
                val suggestions = remember(state.messages, state.streaming) {
                    if (state.streaming != null) emptyList()
                    else localSuggestions(state.messages)
                }
                if (suggestions.isNotEmpty()) {
                    SuggestionRow(
                        suggestions = suggestions,
                        onPick = { s ->
                            // 建议文本来自本地规则，不在输入框里；被拦下时把它放进输入框，
                            // 这样用户能看到是什么被拦了、原因提示也对得上（而不是一条没有来源的报错）
                            if (!viewModel.send(s)) {
                                setInput(state.restoreInput ?: s)
                            }
                        },
                    )
                }
                // tl2372: takeoverPending/waitingDesktopConfirm 横幅已删除（接管模式全面移除）
                InputBar(
                    input = input,
                    running = state.running,
                    // tl2372: 恒代理——无 readOnly/takeoverThenSend 路径
                    readOnly = readOnly,
                    onInput = { setInput(it) },
                    onSend = {
                        // 受理才清空输入框。被前置检查拦下时（图片上传中等），文字留在原地。
                        if (viewModel.send(input)) {
                            setInput("")
                        }
                    },
                    onStop = { viewModel.cancel() },
                    // tl2375：联网开关已移除（用户 20261219 判断实际不需要）
                    effortLabel = effortLabel(state.effortLevel),
                    effortUnsupported = state.effortUnsupported,
                    onOpenEffort = { effortSheetOpen = true },
                    currentModel = state.currentModel,
                    defaultModel = state.defaultModel,  // B+C：新会话默认模型（用于标注）
                    availableModels = state.availableModels,
                    onSelectModel = { viewModel.selectModel(it) },
                    approvalMode = state.approvalMode,
                    onApprovalModeChange = { viewModel.setApprovalMode(it) },
                    collaborationMode = state.collaborationMode,
                    goal = state.goal,
                    onSelectCollaboration = { mode, goalText, autopilot ->
                        viewModel.setCollaborationMode(mode, goalText, autopilot)
                    },
                    // GC-22 远程附件：上传中禁发（fail-closed）；就绪后 @ref 随下条消息发送
                    attachmentUploading = state.attachmentUploading,
                    attachmentRef = state.attachmentRef,
                    onPickImage = {
                        pickImageLauncher.launch(
                            androidx.activity.result.PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                .build(),
                        )
                    },
                    voiceSlot = {
                        VoiceInputButton(
                            onResult = { text -> setInput(if (input.isBlank()) text else "$input $text") },
                            readOnly = readOnly,
                        )
                    },
                )
                if (effortSheetOpen) {
                    EffortSheet(
                        current = state.effortLevel,
                        levels = state.effortLevels,  // tl2375：按当前模型动态候选
                        onSelect = { level ->
                            viewModel.setEffort(level)
                            effortSheetOpen = false
                        },
                        onDismiss = { effortSheetOpen = false },
                    )
                }
                // tl2475 Q6：待办列表底部弹层（只读查看）
                if (todosSheetOpen) {
                    TodosSheet(
                        todos = state.todos,
                        loading = state.todosLoading,
                        error = state.todosError,
                        onRetry = { viewModel.loadTodos() },
                        onDismiss = { todosSheetOpen = false },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // tl2335：紧凑工具行（关闭tab/新建/派生/预览/导出）——tl2372: 只读标识/交还按钮已删除（接管模式全面移除）
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.tabEntry?.remoteOpened == true) {
                    IconButton(
                        onClick = {
                            viewModel.closeRemoteTab { success ->
                                if (success) {
                                    Toast.makeText(context, "已关闭桌面标签页", Toast.LENGTH_SHORT).show()
                                    onNewChat(null)  // 关闭标签页后无新会话，传 null
                                }
                            }
                        },
                        enabled = !state.remoteClosing && !state.running,
                    ) {
                        if (state.remoteClosing) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text("✕", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (session != null && !state.newSessionBusy) {
                    IconButton(
                        onClick = { viewModel.newSession { tabEntry -> onNewChat(tabEntry) } },
                        // 20261220 修复问题 4b：允许在会话运行时新建对话（原来 enabled=!state.running 导致无反应）
                        enabled = true,
                    ) {
                        Text("💬＋", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (session != null && state.childSessionAvailable && !state.spawnChildBusy) {
                    IconButton(
                        onClick = {
                            viewModel.spawnChildSession { created ->
                                if (created != null) {
                                    Toast.makeText(context, "子会话已派生", Toast.LENGTH_SHORT).show()
                                    onOpenSession(created)
                                } else {
                                    Toast.makeText(context, "子会话已创建，可从会话列表进入", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = !state.running,
                    ) {
                        Text("🌱", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val hasUserMessages = state.messages.any { it.role == Role.USER }
                if (hasUserMessages) {
                    IconButton(onClick = { previewMode = !previewMode }) {
                        Icon(
                            if (previewMode) Icons.Filled.Close else Icons.Filled.List,
                            contentDescription = if (previewMode) "退出预览" else "查看用户输入",
                        )
                    }
                }
                // tl2475 Q6：待办列表入口（⋮ 菜单项之外的工具栏键，只读查看）
                IconButton(onClick = {
                    todosSheetOpen = true
                    viewModel.loadTodos()
                }) {
                    Text("☑", style = MaterialTheme.typography.bodyMedium)
                }
                val canExport = profile.let { p ->
                    runCatching { AgentAdapterFactory.create(p).supports(Feature.EXPORT) }.getOrDefault(false)
                }
                if (canExport && state.messages.isNotEmpty()) {
                    var exportMenuOpen by remember { mutableStateOf(false) }
                    fun writeExport(uri: android.net.Uri, content: String) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(content.toByteArray(Charsets.UTF_8))
                            } ?: throw IllegalStateException("无法打开输出流")
                        }.onSuccess {
                            Toast.makeText(context, "已导出", Toast.LENGTH_SHORT).show()
                        }.onFailure { e ->
                            Toast.makeText(context, "导出失败：${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    val mdLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.CreateDocument("text/markdown"),
                    ) { uri -> uri?.let { writeExport(it, SessionExporter.toMarkdown(session, state.messages)) } }
                    val jsonLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.CreateDocument("application/json"),
                    ) { uri -> uri?.let { writeExport(it, SessionExporter.toJson(session, state.messages)) } }
                    Box {
                        IconButton(onClick = { exportMenuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(expanded = exportMenuOpen, onDismissRequest = { exportMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("导出 Markdown") },
                                onClick = {
                                    exportMenuOpen = false
                                    mdLauncher.launch("${session?.title?.take(24) ?: "会话"}.md")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("导出 JSON") },
                                onClick = {
                                    exportMenuOpen = false
                                    jsonLauncher.launch("${session?.title?.take(24) ?: "会话"}.json")
                                },
                            )
                        }
                    }
                }
            }
            // tl2372: 桌面使用中只读态横幅已删除（接管模式全面移除，恒代理无只读态）
            when {
                state.loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(48.dp),
                                strokeWidth = 4.dp,
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                "正在加载对话内容…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                state.error != null && state.messages.isEmpty() && state.streaming == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            // 原先直接显示异常原文（如「HTTP 400 Bad Request」），用户看不懂。
                            Text(
                                loadFailureText(state.error!!),
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            )
                            TextButton(onClick = { viewModel.load() }) { Text("重试") }
                        }
                    }
                }

                else -> {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // 用户输入预览模式（右上角 📋）：搜索 + 列表 + 跳转
                        if (previewMode) {
                            UserInputPreview(
                                messages = state.messages,
                                grouped = grouped,
                                onJumpTo = { groupIndex ->
                                    scope.launch { listState.scrollToItem(groupIndex) }
                                    previewMode = false
                                },
                                onClose = { previewMode = false },
                            )
                            return@Box
                        }
                        // tl2352: 新消息到达时自动滚动到底部（如果用户在底部）
                        LaunchedEffect(grouped.size) {
                            if (shouldAutoScroll && grouped.isNotEmpty()) {
                                listState.animateScrollToItem(grouped.size - 1)
                            }
                        }
                        // 历史消息按 turn 聚合（grouped 在顶部计算，供滚动逻辑复用）
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                // 点击非输入区域收起软键盘（clearFocus + hide）
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = {
                                            focusManager.clearFocus()
                                            keyboardController?.hide()
                                        },
                                    )
                                },
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 10.dp),
                        ) {
                            grouped.forEach { group ->
                                when (group) {
                                    is MessageGroup.Single -> item(key = "m-${group.message.id}") {
                                        MessageItem(
                                            group.message,
                                            // 生成中不显示操作行（避免按钮跳动）
                                            showActions = state.streaming == null,
                                        )
                                    }
                                    is MessageGroup.Process -> item(key = group.key) {
                                        ProcessHistoryCard(group)
                                    }
                                }
                            }
                        state.streaming?.let { streaming ->
                            if (!streaming.isEmpty) {
                                item(key = "streaming") {
                                    StreamingItem(streaming, density)
                                }
                            }
                        }
                        state.pendingApproval?.let { approval ->
                            item(key = "approval") {
                                ApprovalCard(
                                    approval = approval,
                                    viewModel = viewModel,
                                    submitting = state.approvalSubmitting,
                                    retryable = state.approvalRetryable,
                                )
                            }
                        }
                        // tl2497: ask 待答卡片（agent 提问；超时/取消后 pendingAsk 清空，
                        // 提问内容仍以消息形式保留在列表里不丢上下文）
                        state.pendingAsk?.let { ask ->
                            item(key = "ask-${ask.id}") {
                                AskCard(
                                    ask = ask,
                                    viewModel = viewModel,
                                    submitting = state.askSubmitting,
                                    retryable = state.askRetryable,
                                )
                            }
                        }
                    }
                        // T6 回到底部：离开底部（约 3 条）时右下角悬浮 ↓
                        val totalCount = grouped.size + if (state.streaming != null) 1 else 0
                        val awayFromBottom by remember {
                            derivedStateOf {
                                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                                totalCount > 1 && last < totalCount - 3
                            }
                        }
                        if (awayFromBottom) {
                            androidx.compose.material3.FloatingActionButton(
                                onClick = {
                                    scope.launch { listState.animateScrollToItem((totalCount - 1).coerceAtLeast(0)) }
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(14.dp),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ) {
                                Text("↓")
                            }
                        }
                        // tl2372: 中心所有权卡片已删除（接管模式全面移除，恒代理无所有权转移）
                    }
                }
            }
        }
    }
}

/**
 * T8 语音听写按钮：SpeechRecognizer 识别结果回调 onResult（听写→编辑→发送两级）。
 * 点击开始/结束听写；RECORD_AUDIO 未授权时先请求。
 */
@Composable
private fun VoiceInputButton(
    onResult: (String) -> Unit,
    readOnly: Boolean,
) {
    val context = LocalContext.current
    var listening by remember { mutableStateOf(false) }

    val recognizer = remember {
        android.speech.SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) { listening = false }
                override fun onResults(results: android.os.Bundle?) {
                    listening = false
                    val text = results?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!text.isNullOrBlank()) onResult(text)
                }
                override fun onPartialResults(partialResults: android.os.Bundle?) {}
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            })
        }
    }

    fun start() {
        listening = true
        runCatching {
            recognizer.startListening(
                android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                },
            )
        }.onFailure { listening = false }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) start() }
    DisposableEffect(Unit) { onDispose { recognizer.destroy() } }

    IconButton(
        onClick = {
            if (readOnly) return@IconButton
            if (listening) {
                recognizer.cancel()
                listening = false
            } else if (
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            } else {
                start()
            }
        },
        modifier = Modifier.background(
            if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceVariant,
            CircleShape,
        ),
    ) {
        Text(
            if (listening) "⏹" else "🎤",
            color = if (listening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 输入栏工具行的小按钮（联网 / 思考档位 / 审批模式 / 图片）。
 *
 * 原先这四个是 `Box(pointerInput { detectTapGestures(...) }) { Text("🌐") }`：语义树里只是
 * 一个不可点击的 TextView，读屏软件读不出「按钮」、也无法操作；触控区只有 30dp。
 * 这里统一成带语义的按钮——[emoji] 照旧显示，外层保证 48dp 触控区（与同行的语音按钮一致），
 * 并向无障碍服务描述「是什么 + 当前状态」。点击 / 长按行为与原来相同。
 *
 * @param emoji 显示用的字符
 * @param label 无障碍名称，如「联网搜索」
 * @param stateDescription 当前状态，如「已开启」；为空则不附加
 * @param enabled 为 false 时按钮不可点（仍可见）
 * @param background 圆形底色的颜色，透明表示无底色
 * @param contentColor emoji 的颜色（联网开关开启时会变成主题色，保留这个效果）
 * @param contentAlpha emoji 的不透明度
 * @param content 可选，替换 emoji 的自定义内容（图片按钮上传中显示转圈用）
 * @param onClick 点击
 * @param onLongClick 长按
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolEmojiButton(
    emoji: String,
    label: String,
    stateDescription: String,
    enabled: Boolean,
    background: Color,
    contentColor: Color = Color.Unspecified,
    contentAlpha: Float,
    content: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // 顺序有讲究：48dp 的最小触控区在最外层，点击与语义紧跟其后——这样可点击、可被读屏识别的
    // 节点就是 48dp 那一层；30dp 的圆底色放在内层子节点上，只管外观。
    // （如果写成 minimumInteractiveComponentSize().size(30.dp).combinedClickable()，
    //   可点击的仍是内层 30dp，外面那圈点不到。）
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .semantics {
                // 文件里的 Role 是消息角色枚举（model.Role），这里的按钮角色用全限定名，避免撞名
                role = androidx.compose.ui.semantics.Role.Button
                contentDescription = if (stateDescription.isEmpty()) label else "$label，$stateDescription"
                if (!enabled) disabled()
            }
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(30.dp).background(background, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (content != null) {
                content()
            } else {
                Text(
                    emoji,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    modifier = Modifier.alpha(contentAlpha),
                )
            }
        }
    }
}

/**
 * 输入栏（两行，用户拍板）：
 * 工具行 = 🌐 联网 + 💭 思考 + ⚡ 审批模式（权限控制）+ 🎤 语音；
 * 输入行 = 输入框 + 发送/Stop 键独立占一行。
 * 质感：半透明圆角容器 + 1dp 描边 + 阴影；键盘弹出时底部两角变直角贴合 IME。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputBar(
    input: String,
    running: Boolean,
    readOnly: Boolean,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    // tl2375：联网开关已移除（用户 20261219 判断实际不需要）
    effortLabel: String,
    effortUnsupported: Boolean,
    onOpenEffort: () -> Unit,
    currentModel: String,
    defaultModel: String? = null,  // B+C：新会话默认模型（用于标注）
    availableModels: List<ModelOption>,
    onSelectModel: (String) -> Unit,
    approvalMode: String?,
    onApprovalModeChange: (ApprovalMode) -> Unit,
    /** tl2380：协作模式（normal/plan/goal/autopilot，合成标签 plan>goal>autopilot>normal） */
    collaborationMode: String,
    goal: String,
    onSelectCollaboration: (CollaborationMode, String, Boolean) -> Unit,  // (mode, goalText, autopilot)
    /** GC-22 远程附件：上传中（fail-closed 禁发）/ 已就绪 @ref / 选图回调 */
    attachmentUploading: Boolean,
    attachmentRef: String?,
    onPickImage: () -> Unit,
    voiceSlot: @Composable () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val imeVisible = WindowInsets.isImeVisible
    // IME 弹出时底部两角变直角（贴合键盘）；否则大圆角悬浮容器
    val containerShape = if (imeVisible) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    } else {
        RoundedCornerShape(20.dp)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = containerShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            // ---- 工具行：思考档位 / 审批模式 / 语音 ----
            // tl2375：移除联网开关（用户 20261219 判断实际不需要）——配色变量随按钮删除
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // tl2380：协作模式选择器（normal/plan/goal/autopilot，合成标签 plan>goal>autopilot>normal）
                var collabMenu by remember { mutableStateOf(false) }
                val currentCollab = CollaborationMode.entries.firstOrNull { it.wire == collaborationMode }
                    ?: CollaborationMode.NORMAL
                Box {
                    ToolEmojiButton(
                        emoji = "🎯",
                        label = "协作模式",
                        stateDescription = currentCollab.label,
                        enabled = !readOnly,
                        background = if (collaborationMode != CollaborationMode.NORMAL.wire)
                            MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent,
                        contentAlpha = if (readOnly) 0.4f else 1f,
                        onClick = { collabMenu = true },
                        onLongClick = {
                            Toast.makeText(context, "协作模式：${currentCollab.label}", Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenu(expanded = collabMenu, onDismissRequest = { collabMenu = false }) {
                        CollaborationMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(mode.label)
                                        Text(
                                            when (mode) {
                                                CollaborationMode.NORMAL -> "普通模式"
                                                CollaborationMode.PLAN -> "计划模式（执行-规划）"
                                                CollaborationMode.GOAL -> "目标模式（带目标文本）"
                                                CollaborationMode.AUTOPILOT -> "自动驾驶（无人值守，偏好未开静默回落）"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                onClick = {
                                    onSelectCollaboration(mode, goal, mode == CollaborationMode.AUTOPILOT)
                                    collabMenu = false
                                },
                                trailingIcon = {
                                    if (mode.wire == collaborationMode) {
                                        Icon(Icons.Default.Check, contentDescription = "当前")
                                    }
                                },
                            )
                        }
                    }
                }
                // 思考档位（文档 §2.4）：只留图标，长按提示当前档位；服务不支持时置灰
                ToolEmojiButton(
                    emoji = "💭",
                    label = "思考档位",
                    stateDescription = if (effortUnsupported) "此服务不支持" else effortLabel,
                    enabled = !readOnly && !effortUnsupported,
                    background = when {
                        effortUnsupported -> MaterialTheme.colorScheme.surfaceVariant
                        effortLabel != "自动" -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> Color.Transparent
                    },
                    contentAlpha = if (effortUnsupported) 0.4f else 1f,
                    onClick = { onOpenEffort() },
                    onLongClick = {
                        Toast.makeText(
                            context,
                            if (effortUnsupported) "此服务不支持思考档位" else "思考档位：$effortLabel（轻/高/超重）",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
                // tl2353: 模型选择
                var modelMenu by remember { mutableStateOf(false) }
                val currentModelOption = availableModels.find { it.id == currentModel } ?: availableModels.firstOrNull()
                Box {
                    // B+C（20261220）：标注「当前选中」vs「新会话默认」
                    val stateDesc = buildString {
                        append(currentModelOption?.name ?: "未知模型")
                        if (defaultModel != null && currentModel != defaultModel) {
                            append("（新会话默认：${availableModels.find { it.id == defaultModel }?.name ?: defaultModel}）")
                        }
                    }
                    ToolEmojiButton(
                        emoji = "🤖",
                        label = "模型",
                        stateDescription = stateDesc,
                        enabled = !readOnly,
                        background = if (currentModel != "mimo-v2.6-pro") MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent,
                        contentAlpha = if (readOnly) 0.4f else 1f,
                        onClick = { modelMenu = true },
                        onLongClick = {
                            Toast.makeText(context, "模型：${currentModelOption?.name ?: currentModel}", Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenu(
                        expanded = modelMenu,
                        onDismissRequest = { modelMenu = false },
                        modifier = Modifier.heightIn(max = 400.dp),  // tl2383: 限高，模型多时滚动
                    ) {
                        // tl2383: 按 provider 二级展开（provider 标题 + 该 provider 的模型列表）
                        val modelsByProvider = availableModels.groupBy { it.description }
                        modelsByProvider.forEach { (provider, models) ->
                            // provider 标题（二级分组头）
                            Text(
                                provider,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                            )
                            models.forEach { model ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(model.name)
                                        }
                                    },
                                    onClick = {
                                        onSelectModel(model.id)
                                        modelMenu = false
                                    },
                                    trailingIcon = {
                                        if (model.id == currentModel) {
                                            Icon(Icons.Default.Check, contentDescription = "当前模型")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                // 审批模式（权限控制）：⚡ 只留图标，长按提示当前档位，点击弹菜单
                val currentMode = ApprovalMode.entries.firstOrNull { it.wire == approvalMode } ?: ApprovalMode.ASK
                var modeMenu by remember { mutableStateOf(false) }
                // 外层 Box 是 DropdownMenu 的锚点，保留
                Box {
                    ToolEmojiButton(
                        emoji = "⚡",
                        label = "审批模式",
                        // 把档位说成用户能懂的话，而不是内部叫法
                        stateDescription = when (currentMode) {
                            ApprovalMode.ASK -> "询问，每个操作先征求允许"
                            ApprovalMode.AUTO -> "自动，工具调用自动批准"
                            ApprovalMode.YOLO -> "放行，全部自动通过不再询问"
                            ApprovalMode.AUTOPILOT -> "自动驾驶，无人值守"
                        },
                        enabled = !readOnly,
                        background = when (currentMode) {
                            ApprovalMode.YOLO -> MaterialTheme.colorScheme.errorContainer
                            ApprovalMode.AUTO -> MaterialTheme.colorScheme.secondaryContainer
                            else -> Color.Transparent
                        },
                        contentAlpha = if (readOnly) 0.4f else 1f,
                        onClick = { modeMenu = true },
                        onLongClick = {
                            Toast.makeText(
                                context,
                                "审批模式：${currentMode.label}",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                    DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                        ApprovalMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        buildString {
                                            append(mode.label)
                                            append(
                                                when (mode) {
                                                    ApprovalMode.ASK -> " · 逐个征求允许"
                                                    ApprovalMode.AUTO -> " · 自动批准工具"
                                                    ApprovalMode.YOLO -> " · 全速放行不询问"
                                                    ApprovalMode.AUTOPILOT -> " · 无人值守自动驾驶"
                                                },
                                            )
                                        },
                                    )
                                },
                                onClick = {
                                    onApprovalModeChange(mode)
                                    modeMenu = false
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                // GC-22 图片附件：📷 选图→上传拿 @ref；上传中转圈，就绪后高亮
                ToolEmojiButton(
                    emoji = "📷",
                    label = "添加图片",
                    stateDescription = when {
                        attachmentUploading -> "上传中"
                        attachmentRef != null -> "已就绪，随下一条消息发送"
                        else -> ""
                    },
                    enabled = !readOnly && !attachmentUploading,
                    background = when {
                        attachmentUploading -> Color.Transparent
                        attachmentRef != null -> MaterialTheme.colorScheme.primaryContainer
                        else -> Color.Transparent
                    },
                    contentAlpha = if (attachmentRef != null) 1f else if (readOnly) 0.4f else 0.7f,
                    content = if (attachmentUploading) {
                        {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else null,
                    onClick = { onPickImage() },
                    onLongClick = {
                        Toast.makeText(
                            context,
                            when {
                                attachmentUploading -> "图片上传中…"
                                attachmentRef != null -> "图片已就绪，随下条消息发送"
                                else -> "选择图片（上传后随消息发送）"
                            },
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
                // 语音听写（工具行右侧）
                voiceSlot()
            }
            // ---- 输入行：输入框 + 发送/Stop ----
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInput,
                    placeholder = {
                        Text(
                            when {
                                readOnly -> "点右侧「接管」后即可在此输入"
                                else -> "回复或输入指令…"
                            },
                        )
                    },
                    enabled = !readOnly,
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                    ),
                )
                if (running && input.isBlank()) {
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.background(MaterialTheme.colorScheme.error, CircleShape),
                    ) {
                        Text("■", color = MaterialTheme.colorScheme.onError)
                    }
                } else {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSend()
                        },
                        // 只读态按钮是接管入口（输入为空=仅接管，非空=接管并发送），
                        // 因此保持可点；可写态仍需有内容才发。
                        enabled = readOnly || input.isNotBlank(),
                        modifier = Modifier.background(MaterialTheme.colorScheme.primary, CircleShape),
                    ) {
                        Text(
                            if (readOnly) "接管" else "↑",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = if (readOnly) MaterialTheme.typography.labelMedium
                            else MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageItem(
    message: RemoteMessage,
    showActions: Boolean = false,
    context: Context = LocalContext.current,
    prefs: AppPreferences = remember { AppPreferences(context) },
) {
    when (message.role) {
        Role.NOTICE -> Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            Text(
                message.content,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp),
            )
        }

        Role.TOOL -> ToolCard(
            id = message.toolCalls.firstOrNull()?.id ?: "",
            name = message.toolCalls.firstOrNull()?.name ?: "工具",
            args = message.toolCalls.firstOrNull()?.arguments ?: "",
            output = message.content,
            error = "",
            durationMs = 0,
            status = ToolCallStatus.DONE,
        )

        else -> {
            val isUser = message.role == Role.USER
            // 20261214 平板横屏宽度修复（对齐桌面规格）：user 气泡上限 80% 窗口宽
            //（本项目 Compose 的 fillMaxWidth 无 fill 参数，用 screenWidthDp 折算）
            val userBubbleMaxWidth = (LocalConfiguration.current.screenWidthDp * 0.8f).dp
            // 头像分列：assistant 左（🤖 圆底）、user 右（🧑）；NOTICE/TOOL 无头像
            val avatar = @Composable {
                Box(
                    Modifier
                        .size(30.dp)
                        .background(
                            if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (isUser) "🧑" else "🤖",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.Bottom,
            ) {
                if (!isUser) {
                    avatar()
                    Spacer(Modifier.width(6.dp))
                }
                Surface(
                    color = if (isUser) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.large,
                    // 20261214 平板横屏宽度修复（对齐桌面规格）：agent 消息接近窗口全宽
                    // （原硬顶 320dp 在宽屏成窄条）；user 消息最大 80% 窗口宽（贴内容）
                    modifier = if (isUser) Modifier.widthIn(max = userBubbleMaxWidth)
                    else Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        if (!isUser && !message.reasoning.isNullOrBlank()) {
                            // 推理摘要：默认首行 80 字，点击展开完整推理（复用 StreamingItem 交互）
                            var reasonExpanded by remember { mutableStateOf(false) }
                            Text(
                                buildString {
                                    append("🤔 ")
                                    if (reasonExpanded) {
                                        append(message.reasoning.trim())
                                    } else {
                                        append(message.reasoning.trim().lineSequence().first().take(80))
                                        if (message.reasoning.trim().length > 80) append("…")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isUser) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (reasonExpanded) Int.MAX_VALUE else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable { reasonExpanded = !reasonExpanded }
                                    .padding(vertical = 2.dp),
                            )
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        }
                        if (!isUser) {
                            MessageContent(
                                content = message.content.ifBlank { "…" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            Text(
                                message.content.ifBlank { "…" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 15,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (message.toolCalls.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            // 历史消息工具区：默认折叠为尾部 2 步 + 控制条（对标 ChainOfThought）
                            ProcessCard(
                                steps = message.toolCalls.map {
                                    ToolProcessStep(
                                        id = it.id,
                                        name = it.name,
                                        args = it.arguments,
                                        output = message.content,
                                        error = "",
                                        durationMs = 0,
                                        status = ToolCallStatus.DONE,
                                    )
                                },
                                stepContent = { step ->
                                    // 可展开的工具行（与过程段同一套步骤行）
                                    if (step is ToolProcessStep) ToolStepRow(step)
                                },
                            )
                        }
                        // tl2478：消息时间戳（三档分层，对齐桌面 messageTimestamp.ts）。
                        // 数据源 RemoteMessage.timestamp 已下发；null/0 不渲染（不显示 1970）。
                        messageTimestamp(message.timestamp)?.let { ts ->
                            Text(
                                ts,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .align(if (isUser) Alignment.End else Alignment.Start),
                            )
                        }
                    }
                }
                if (isUser) {
                    Spacer(Modifier.width(6.dp))
                    avatar()
                }
            }
            // 消息操作行（assistant 消息下方：复制/朗读/收藏/更多；生成中不显示避免跳动）
            if (!isUser && showActions) {
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                ) {
                    MessageActionRow(
                        message = message,
                        context = context,
                        prefs = prefs,
                    )
                }
            }
            }
        }
    }
}

/** 流式中的 assistant 消息（过程默认折叠 + 文本；推理/工具合并进 ProcessCard） */
@Composable
private fun StreamingItem(streaming: StreamingMessage, density: DensityPreset = DensityPreset.COMFORTABLE) {
    // 过程步骤：推理（一步）+ 工具（每工具一步），合并进 ProcessCard 默认折叠
    val processSteps = remember(streaming) {
        buildList {
            if (streaming.reasoning.isNotEmpty()) add(ReasoningProcessStep(streaming.reasoning))
            streaming.tools.forEach { t ->
                add(ToolProcessStep(t.id, t.name, t.args, t.output, t.error, t.durationMs, t.status))
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (processSteps.isNotEmpty()) {
            ProcessCard(
                steps = processSteps,
                stepContent = { step ->
                    when (step) {
                        is ReasoningProcessStep -> ReasoningStepRow(step)
                        is ToolProcessStep -> ToolStepRow(step, density)
                        is TextProcessStep -> TextStepRow(step)
                    }
                },
            )
        }
        if (streaming.text.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
                // 平板横屏宽度修复（对齐桌面规格）：流式 agent 文本同 MessageItem 全宽
                modifier = Modifier.fillMaxWidth(),
            ) {
                // 流式光标（文档 §1.2）：生成中文本末尾 ▍ 闪烁（500ms）
                val cursorAlpha = rememberInfiniteTransition(label = "cursor").animateFloat(
                    initialValue = 1f,
                    targetValue = 0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(500),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "cursorAlpha",
                )
                Row(Modifier.padding(12.dp)) {
                    MessageContent(
                        content = streaming.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        "▍",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = cursorAlpha.value),
                    )
                }
            }
        } else if (streaming.isEmpty) {
            // 思考中占位（文档 §1.2）：推理/工具阶段尚无文本时，三点动画提示"正在思考"
            ThinkingDots()
        }
    }
}

/** 思考中三点动画（文档 §1.2 加载指示，等效 rikkahub DotLoading） */
@Composable
private fun ThinkingDots() {
    val transition = rememberInfiniteTransition(label = "thinking")
    val dot1 = transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(400), RepeatMode.Reverse), label = "d1")
    val dot2 = transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(400, delayMillis = 150), RepeatMode.Reverse), label = "d2")
    val dot3 = transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(400, delayMillis = 300), RepeatMode.Reverse), label = "d3")
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.widthIn(max = 340.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("思考中", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("●", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dot1.value))
            Text("●", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dot2.value))
            Text("●", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dot3.value))
        }
    }
}

/** 过程单步：推理行（点击展开/收起，展开看推理全文，限高内滚） */
@Composable
private fun ReasoningStepRow(step: ReasoningProcessStep) {
    var expanded by remember { mutableStateOf(false) }
    ProcessStepRow(
        icon = { Text("💡", style = MaterialTheme.typography.labelSmall) },
        label = {
            Text(
                "推理过程",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        },
        expanded = expanded,
        onToggle = { expanded = !expanded },
        content = {
            Text(
                step.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
    )
}

/** 过程单步：阶段说明行（工具调用之间 agent 边做边说的文字；展开看全文） */
@Composable
private fun TextStepRow(step: TextProcessStep) {
    var expanded by remember { mutableStateOf(false) }
    ProcessStepRow(
        icon = { Text("💬", style = MaterialTheme.typography.labelSmall) },
        label = {
            Text(
                step.text.trim().lineSequence().firstOrNull().orEmpty().ifBlank { "阶段说明" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        expanded = expanded,
        onToggle = { expanded = !expanded },
        content = {
            MessageContent(
                content = step.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
    )
}

/** 过程单步：工具行（状态图标 + 名称 + 时长 + 展开箭头；展开后参数与输出给全文，限高内滚） */
@Composable
private fun ToolStepRow(step: ToolProcessStep, density: DensityPreset = DensityPreset.COMFORTABLE) {
    var expanded by remember { mutableStateOf(false) }
    val compact = density == DensityPreset.COMPACT
    val statusColor = when {
        step.isError -> ReasonixColors.err
        step.isRunning -> ReasonixColors.warn
        else -> ReasonixColors.success
    }
    val duration: (@Composable () -> Unit)? =
        if (step.durationMs > 0 && !compact) {
            {
                Text(
                    "${step.durationMs / 1000.0}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        } else {
            null
        }
    ProcessStepRow(
        icon = {
            if (step.isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = statusColor,
                )
            } else {
                Text(
                    if (step.isError) "✗" else "✓",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                )
            }
        },
        label = {
            Text(
                "🔧 ${step.label}",
                style = MaterialTheme.typography.labelSmall,
                color = if (step.isError) ReasonixColors.err else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        extra = duration,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        content = {
            // 展开区限高 240dp + 内部滚动。参数与输出给全文——此前截成 4 行 / 500 字，
            // 展开后仍看不全（20261214 实测反馈「无法进一步展开」）
            Column(
                Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (step.args.isNotBlank()) {
                    Text(
                        step.args,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (step.output.isNotEmpty()) {
                    if (step.args.isNotBlank()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(
                        step.output,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (step.isError) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(
                        "✗ ${step.error}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ReasonixColors.err,
                    )
                }
            }
        },
    )
}

/**
 * tl2501: 处理 tool 输出中的 <compaction-summary> 标签。
 *
 * 问题：tool 输出含 <compaction-summary> 标签文本原样显示，导致用户看到「重复摘要」。
 * 修复：识别并特殊渲染（折叠/高亮/忽略标签，只显示摘要内容）。
 */
private fun processCompactionSummary(output: String): String {
    val regex = Regex("<compaction-summary>(.*?)</compaction-summary>", RegexOption.DOT_MATCHES_ALL)
    val matches = regex.findAll(output)
    if (matches.isEmpty()) return output
    val summaries = matches.map { it.groupValues[1].trim() }.toList()
    return if (summaries.size == 1) summaries[0] else summaries.joinToString("
---
")
}

/** 工具卡片（紧凑版：labelSmall 工具名 + 图标折叠 + 限高内滚；状态色：运行=琥珀/完成=绿/错误=红） */
@Composable
private fun ToolCard(
    id: String,
    name: String,
    args: String,
    output: String,
    error: String,
    durationMs: Long,
    status: ToolCallStatus,
    density: DensityPreset = DensityPreset.COMFORTABLE,
) {
    var expanded by remember { mutableStateOf(false) }
    val compact = density == DensityPreset.COMPACT
    val statusColor = when {
        error.isNotEmpty() -> ReasonixColors.err
        status == ToolCallStatus.RUNNING -> ReasonixColors.warn
        else -> ReasonixColors.success
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = if (compact) 2.dp else 4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (status == ToolCallStatus.RUNNING) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 6.dp),
                        strokeWidth = 2.dp,
                        color = statusColor,
                    )
                } else {
                    Text("✓", color = statusColor, modifier = Modifier.padding(end = 6.dp))
                }
                Text(
                    name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (error.isNotEmpty()) ReasonixColors.err else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (durationMs > 0 && !compact) {
                    Text(
                        "${durationMs / 1000.0}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                Text(
                    if (expanded) "▴ 收起" else "▾ 详情",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (error.isNotEmpty()) ReasonixColors.err else MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable { expanded = !expanded }
                        .padding(4.dp),
                )
            }
            if (expanded) {
                // 展开限高 200dp + 内部滚动，避免长输出撑屏
                Column(
                    Modifier
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (args.isNotBlank()) {
                        Text(
                            args,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (output.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text(
                            processCompactionSummary(output).take(500),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (error.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text(
                            "✗ $error",
                            style = MaterialTheme.typography.bodySmall,
                            color = ReasonixColors.err,
                        )
                    }
                }
            }
        }
    }
}

/** 敏感工具集合（serve RequiresFreshHumanApprovalTool：YOLO 模式也强制显式审批） */
private val SENSITIVE_TOOLS = setOf(
    "memory_remember", "memory_forget", "plan", "sandbox_escape", "managed_config_write",
)

/** 审批卡片（紧凑版；Ask 与 YOLO 敏感工具都会触发）。
 *  tl2334：提交中原卡保留+按钮禁用；失败后原卡保留+允许重试（approvalRetryable）。 */
@Composable
private fun ApprovalCard(approval: ApprovalEventDto, viewModel: SessionDetailViewModel, submitting: Boolean = false, retryable: Boolean = false) {
    val sensitive = approval.tool in SENSITIVE_TOOLS
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (sensitive) "⚠️" else "🛡",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(end = 6.dp),
                )
                Text(
                    buildString {
                        append(approval.tool)
                        if (approval.subject.isNotEmpty()) append(" — ${approval.subject}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (sensitive) ReasonixColors.err else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (sensitive) {
                Text(
                    "敏感操作（涉及记忆 / 计划 / 沙箱）始终需要你确认，不受审批模式影响",
                    style = MaterialTheme.typography.labelSmall,
                    color = ReasonixColors.err,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (retryable) {
                Text(
                    "上次提交未成功，这一步可能仍在等待你的决定",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (submitting) {
                    // tl2334：提交中原卡保留+按钮禁用（防重复点击）
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("提交中…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    CompactApprovalButton("✕ 拒绝", ReasonixColors.err, haptic = HapticFeedbackType.LongPress) {
                        viewModel.approve(approval, allow = false)
                    }
                    CompactApprovalButton("★ 总是", haptic = HapticFeedbackType.Confirm) {
                        viewModel.approve(approval, allow = true, persist = true)
                    }
                    CompactApprovalButton("✓ 允许", MaterialTheme.colorScheme.primary, haptic = HapticFeedbackType.Confirm) {
                        viewModel.approve(approval, allow = true)
                    }
                }
            }
        }
    }
}

/**
 * tl2497：ask 待答卡片（agent 结构化提问）。
 * 每个问题一行（header+prompt+选项按钮），多选问题选项可切多选；
 * 提交后整卡发送 answers（模式对齐 ApprovalCard：提交中保留原卡、失败可重试）。
 * 超时/取消后 pendingAsk 清空，提问内容仍以消息形式保留在列表（C 兜底）。
 */
@Composable
private fun AskCard(ask: AskEventDto, viewModel: SessionDetailViewModel, submitting: Boolean = false, retryable: Boolean = false) {
    // 每题的已选选项（questionId → selected labels）
    val selections = remember(ask.id) {
        mutableStateOf(ask.questions.associate { it.id to mutableListOf<String>() })
    }
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("💬", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 6.dp))
                Text(
                    "agent 提问",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (ask.autoDecideWaitMs > 0) {
                    Text(
                        "限时 ${ask.autoDecideWaitMs / 1000}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            ask.questions.forEach { q ->
                Column(Modifier.padding(top = 6.dp)) {
                    if (q.header.isNotBlank()) {
                        Text(q.header, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(q.prompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    q.options.forEach { o ->
                        val selected = selections.value[q.id]?.contains(o.label) == true
                        CompactApprovalButton(
                            label = if (selected) "● ${o.label}" else "○ ${o.label}",
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            haptic = HapticFeedbackType.Confirm,
                        ) {
                            // 单选=替换，多选=切换
                            val list = selections.value[q.id] ?: mutableListOf()
                            if (q.multi) {
                                if (selected) list.remove(o.label) else list.add(o.label)
                            } else {
                                list.clear()
                                list.add(o.label)
                            }
                            selections.value = selections.value.toMutableMap().apply { put(q.id, list) }
                        }
                    }
                }
            }
            if (retryable) {
                Text(
                    "回答没有提交成功，请重试",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (submitting) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("提交中…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val allAnswered = ask.questions.all { selections.value[it.id]?.isNotEmpty() == true }
                    CompactApprovalButton(
                        label = "提交回答",
                        color = MaterialTheme.colorScheme.primary,
                        haptic = HapticFeedbackType.Confirm,
                    ) {
                        viewModel.answerAsk(ask, selections.value.mapValues { it.value.toList() })
                    }
                    if (!allAnswered) {
                        Text("有题目未选", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 紧凑审批按钮（小圆角、小高度，行内右对齐；可带触觉反馈） */
@Composable
private fun CompactApprovalButton(
    label: String,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    haptic: HapticFeedbackType? = null,
    onClick: () -> Unit,
) {
    val feedback = LocalHapticFeedback.current
    TextButton(
        onClick = {
            haptic?.let { feedback.performHapticFeedback(it) }
            onClick()
        },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = Modifier.padding(0.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

/** ViewModel 工厂（携带 profile/session 参数） */
class SessionDetailViewModelFactory(
    private val profile: ConnectionProfile,
    private val session: RemoteSession?,
    private val appContext: android.content.Context,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        SessionDetailViewModel(
            session = session,
            repository = SessionRepository(),
            prefs = AppPreferences(appContext),
            initialProfile = profile,
        ) as T
}

/** 历史过程段渲染：ProcessCard（默认折叠全部步骤；步骤按时间顺序、可逐个展开）+ 最终文本气泡 */
@Composable
private fun ProcessHistoryCard(group: MessageGroup.Process) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ProcessCard(
            steps = group.steps,
            stepContent = { step ->
                // 与流式态同一套步骤行（推理全文 / 阶段说明 / 工具参数与输出均可展开）；
                // 此前这里只渲染一行静态文字，步骤点不开（20261214 实测反馈）
                when (step) {
                    is ReasoningProcessStep -> ReasoningStepRow(step)
                    is ToolProcessStep -> ToolStepRow(step)
                    is TextProcessStep -> TextStepRow(step)
                }
            },
        )
        if (group.finalText.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
                // 完成总结全宽（对齐桌面规格；此前 widthIn(max = 340.dp) 在平板横屏成窄条）
                modifier = Modifier.fillMaxWidth(),
            ) {
                MessageContent(
                    content = group.finalText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

// ========== 工作中自动滚动跟随（聊天滚动跟随修复指导） ==========

/**
 * 生成中自动滚动跟随：snapshotFlow 持续监听可见项变化（推理/工具/文本任何
 * 更新都会重新发射），满足全部条件才瞬时滚动到底：
 * 生成中(loading) + 用户未在滚动(isScrollInProgress=false) +
 * 距上次用户主动滚动 > 1.5s + 位于底部附近（最后可见项 ≥ 总项数-2 或内容不满一屏）。
 * 生成结束（loading=false）不强制拉回。
 */
@Composable
private fun rememberAutoScrollFollower(
    listState: LazyListState,
    loading: Boolean,
    enabled: Boolean,
) {
    var lastUserScrollAt by remember { mutableStateOf(0L) }
    // 记录用户滚动：滚动动作开始时打点
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) lastUserScrollAt = System.currentTimeMillis()
    }
    LaunchedEffect(listState, loading, enabled) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo }.collect { visible ->
            if (!loading) return@collect
            if (listState.isScrollInProgress) return@collect
            val now = System.currentTimeMillis()
            if (now - lastUserScrollAt < 1500) return@collect
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = visible.lastOrNull()?.index ?: -1
            // 底部附近：最后可见项在最后 2 项内；内容不满一屏天然在底部
            val atBottom = total <= 0 || lastVisible >= total - 2
            // 节流：已经在最后一项就不重复滚动（流式高频下避免无谓布局）
            if (atBottom && lastVisible != total - 1) {
                listState.scrollToItem(total - 1) // 瞬时，无动画（流式高频下避免动画排队）
            }
        }
    }
}

// ========== 思考档位（文档 §3.2，对标 desktop /effort） ==========

/** 档位 → 按钮标签（auto 显示"自动"） */
/**
 * tl2383: effort 档位标签——统一英文（除「自动」），对齐 rx levels 原样
 * （rx levels: auto/none/minimal/low/medium/high/xhigh/max/ultra 等，GC 不硬编码翻译）
 */
private fun effortLabel(level: String): String = when (level) {
    "disabled" -> "关闭"
    "auto" -> "自动"
    "low" -> "轻"
    "high" -> "高"
    "max" -> "超重"
    else -> level.replaceFirstChar { it.uppercase() }  // 兜底英文原样（首字母大写）
}

/**
 * 思考档位底部弹层（上拉菜单，对标 rikkahub ReasoningPicker）：
 * 标题 + 提示 + 当前档位名 + 滑杆（松手生效）+ 刻度行（点击直接生效，双向同步）。
 * 档位：disabled(关闭) / auto(自动) / low(轻) / high(高) / max(超重)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EffortSheet(
    current: String,
    levels: List<String>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // tl2375：levels 按当前模型动态（entry.effort.levels，auto 先行）；空则回退默认档位
    // tl2381 稳定性：兜底防 crash——levels 空/单元素时 Slider steps 负值崩溃，改用 coerceAtLeast(0)+单元素直显
    val effectiveLevels = if (levels.isEmpty()) listOf("auto") else levels.distinct()
    val labels = mapOf(
        "disabled" to "关闭",
        "auto" to "自动",
        "low" to "轻",
        "medium" to "中",
        "high" to "高",
        "max" to "超重",
    )
    var sliderIndex by remember(current) {
        mutableStateOf(effectiveLevels.indexOf(current).coerceAtLeast(0))
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(
                "思考档位",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Text(
                "调整模型思考深度，档位越高思考越充分、耗时越长",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            // 当前档位名（选中高亮）
            Text(
                labels[effectiveLevels[sliderIndex.coerceIn(effectiveLevels.indices)]] ?: "",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            // 滑杆：拖动即时预览，松手吸附并生效
            // tl2381 稳定性：steps 负值会 crash（size=1 时 steps=-1），coerceAtLeast(0) 兜底；
            // 单元素（size=1）时滑杆无意义但也不该崩，靠 valueRange=0..0 + steps=0 自然退化
            Slider(
                value = sliderIndex.toFloat(),
                onValueChange = { sliderIndex = it.roundToInt() },
                onValueChangeFinished = { onSelect(effectiveLevels[sliderIndex.coerceIn(effectiveLevels.indices)]) },
                valueRange = 0f..(effectiveLevels.size - 1).coerceAtLeast(1).toFloat(),
                steps = (effectiveLevels.size - 2).coerceAtLeast(0),
            )
            Spacer(Modifier.height(4.dp))
            // 刻度行：每档一列，点击直接生效，与滑杆双向同步
            Row(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                effectiveLevels.forEachIndexed { i, level ->
                    val selected = i == sliderIndex
                    Column(
                        Modifier
                            .weight(1f)
                            .clickable {
                                sliderIndex = i
                                onSelect(level)
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .width(if (selected) 20.dp else 16.dp)
                                .height(if (selected) 6.dp else 4.dp)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(50),
                                ),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            labels[level] ?: level,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

// ========== 用户输入预览（右上角 📋，对标 rikkahub Chat Options） ==========

/**
 * tl2475 Q6：待办列表底部弹层（只读查看，不做勾选编辑——N1 non-goal）。
 * 空态「当前对话暂无待办」；404/501（网关未升级/旧电脑端）→ 「版本不支持」降级文案（A5）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodosSheet(
    todos: List<com.grandcouncil.remote.api.dto.TodoItemDto>?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(
                "待办列表",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            when {
                loading -> {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                error != null -> {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                        TextButton(onClick = onRetry) { Text("重试") }
                    }
                }
                todos.isNullOrEmpty() -> {
                    Text(
                        "当前对话暂无待办",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
                else -> {
                    // 按 status 分组；level 缩进（1 起）
                    val statusLabel = mapOf(
                        "pending" to "待办",
                        "in_progress" to "进行中",
                        "completed" to "已完成",
                    )
                    listOf("in_progress", "pending", "completed").forEach { status ->
                        val group = todos.filter { it.status == status }
                        if (group.isNotEmpty()) {
                            Text(
                                statusLabel[status] ?: status,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                            )
                            group.forEach { todo ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp * (todo.level.coerceAtLeast(1) - 1), top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        if (status == "completed") "✓ " else if (status == "in_progress") "▶ " else "○ ",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        if (status == "in_progress" && !todo.activeForm.isNullOrBlank()) {
                                            todo.activeForm
                                        } else {
                                            todo.content
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (status == "completed") {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 用户输入预览：搜索框 + 全部用户消息（截断）；点击跳转到正文对应分组并退出预览 */
@Composable
private fun UserInputPreview(
    messages: List<RemoteMessage>,
    grouped: List<MessageGroup>,
    onJumpTo: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    // 用户消息 → 其在分组中的索引（Single 直接命中；Process 组取组内该消息）
    val userEntries = remember(messages, grouped) {
        messages.mapIndexedNotNull { index, m ->
            if (m.role != Role.USER) return@mapIndexedNotNull null
            val groupIndex = grouped.indexOfFirst { g -> g is MessageGroup.Single && g.message === m }
            if (groupIndex < 0) null else Triple(index, m, groupIndex)
        }
    }
    val filtered = remember(query, userEntries) {
        if (query.isBlank()) userEntries
        else userEntries.filter { (_, m, _) -> m.content.contains(query, ignoreCase = true) }
    }
    Column(Modifier.fillMaxSize()) {
        // 顶部搜索框
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜索用户消息…") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Text("🔍", style = MaterialTheme.typography.bodySmall) },
        )
        HorizontalDivider()
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (query.isBlank()) "本会话还没有用户消息" else "没有匹配「$query」的消息",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(filtered.size) { i ->
                    val (index, m, groupIndex) = filtered[i]
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onJumpTo(groupIndex) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "#$index",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            m.content.replace(Regex("\\s+"), " ").take(80),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

// ========== 消息操作行（文档《消息操作与建议指导》§1.2 A 级） ==========

/** assistant 消息下方操作行：复制 | 朗读 | 收藏 | 更多（网页渲染/翻译占位） */
@Composable
private fun MessageActionRow(
    message: RemoteMessage,
    context: Context,
    prefs: AppPreferences,
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var moreOpen by remember { mutableStateOf(false) }
    var webPreview by remember { mutableStateOf(false) }
    // 收藏状态（DataStore 持久化，重启保留）
    var favorites by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) {
        prefs.favoriteMessages.collect { favorites = it }
    }
    val favKey = "fav-${message.id}"
    val isFav = favKey in favorites
    // TTS 朗读状态（Compose state）
    val ttsSpeaking by MessageTts.speaking

    Row(
        Modifier.padding(start = 4.dp, top = 2.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIconButton("📋") {
            clipboard.setText(AnnotatedString(message.content))
            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
        }
        // 朗读（TTS 不可用时半透明禁用）
        val ttsOk = MessageTts.isAvailable()
        ActionIconButton(if (ttsSpeaking) "⏹" else "🔊", enabled = ttsOk) {
            if (ttsSpeaking) {
                MessageTts.stop()
            } else {
                MessageTts.ensureInit(context)
                MessageTts.speak(message.content)
            }
        }
        // 收藏
        ActionIconButton(if (isFav) "⭐" else "☆") {
            scope.launch { prefs.toggleFavoriteMessage(favKey, !isFav) }
        }
        // 更多
        Box {
            ActionIconButton("⋯") { moreOpen = true }
            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                DropdownMenuItem(
                    text = { Text("🖥 网页视图渲染") },
                    onClick = {
                        moreOpen = false
                        webPreview = true
                    },
                )
                DropdownMenuItem(
                    text = { Text("🌐 翻译（复制原文）") },
                    onClick = {
                        moreOpen = false
                        clipboard.setText(AnnotatedString(message.content))
                        Toast.makeText(context, "已复制原文，粘贴到输入框让 agent 翻译", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }
    }

    // 网页视图渲染：markdown → 自包含 HTML → WebView 对话框
    if (webPreview) {
        AlertDialog(
            onDismissRequest = { webPreview = false },
            title = { Text("网页视图预览") },
            text = {
                val html = remember(message.content) { markdownToHtml(message.content) }
                android.webkit.WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        520,
                    )
                    settings.javaScriptEnabled = false
                    loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                }
            },
            confirmButton = {
                TextButton(onClick = { webPreview = false }) { Text("关闭") }
            },
        )
    }
}

/** 操作行小图标按钮（24dp、onSurfaceVariant、半透明禁用） */
@Composable
private fun ActionIconButton(
    icon: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(28.dp),
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Text(
            icon,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.alpha(if (enabled) 0.85f else 0.38f),
        )
    }
}

/** 简易 markdown → 自包含 HTML（代码块/标题/粗体/行内码/表格/换行） */
private fun markdownToHtml(md: String): String {
    val sb = StringBuilder()
    sb.append(
        "<html><head><meta charset='utf-8'><style>" +
            "body{font-family:sans-serif;font-size:14px;line-height:1.6;padding:8px;color:#1a1a1a}" +
            "pre{background:#f4f4f4;border-radius:8px;padding:10px;overflow-x:auto;font-size:12.5px}" +
            "code{background:#f0f0f0;border-radius:4px;padding:1px 4px}" +
            "pre code{background:none;padding:0}" +
            "table{border-collapse:collapse;margin:8px 0}td,th{border:1px solid #ccc;padding:4px 8px}" +
            "blockquote{border-left:3px solid #ccc;margin:4px 0;padding:2px 8px;color:#555}" +
            "</style></head><body>",
    )
    // 按行处理：代码块状态机
    var inCode = false
    md.lineSequence().forEach { line ->
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> {
                if (inCode) sb.append("</code></pre>") else sb.append("<pre><code>")
                inCode = !inCode
            }
            inCode -> sb.append(escapedHtml(line)).append('\n')
            trimmed.isEmpty() -> sb.append("<br>")
            trimmed.startsWith("# ") -> sb.append("<h3>").append(escapedHtml(trimmed.removePrefix("# "))).append("</h3>")
            trimmed.startsWith("## ") -> sb.append("<h4>").append(escapedHtml(trimmed.removePrefix("## "))).append("</h4>")
            trimmed.startsWith("### ") -> sb.append("<h5>").append(escapedHtml(trimmed.removePrefix("### "))).append("</h5>")
            trimmed.startsWith("> ") -> sb.append("<blockquote>").append(escapedHtml(trimmed.removePrefix("> "))).append("</blockquote>")
            trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.contains("---") -> { /* 表格分隔行跳过 */ }
            trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                val cells = trimmed.trim('|').split("|").map { escapedHtml(it.trim()) }
                sb.append("<table><tr>").append(cells.joinToString("") { "<td>$it</td>" }).append("</tr></table>")
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") ->
                sb.append("• ").append(escapedHtml(trimmed.drop(2))).append("<br>")
            else -> {
                // 行内格式化：**bold**、`code`
                var s = escapedHtml(line)
                s = s.replace(Regex("\\*\\*(.+?)\\*\\*"), "<b>$1</b>")
                s = s.replace(Regex("`([^`]+)`"), "<code>$1</code>")
                sb.append(s).append("<br>")
            }
        }
    }
    if (inCode) sb.append("</code></pre>")
    sb.append("</body></html>")
    return sb.toString()
}

private fun escapedHtml(s: String): String = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")

// ========== Suggestion 胶囊（文档《消息操作与建议指导》§2.2 路径二：本地规则） ==========

/** 本地规则建议生成器：按最后一条 assistant 消息内容给出 2-4 条下一步建议（0 成本） */
private fun localSuggestions(messages: List<RemoteMessage>): List<String> {
    val last = messages.lastOrNull { it.role == Role.ASSISTANT } ?: return emptyList()
    val content = last.content
    val out = mutableListOf<String>()
    if ("```" in content) {
        out += "解释一下这段代码"
        out += "指出潜在问题"
    }
    if (Regex("\\|.*\\|.*\\|").containsMatchIn(content)) {
        out += "用表格对比更多方案"
    }
    val trimmed = content.trim()
    if (trimmed.endsWith("?") || trimmed.endsWith("？") || trimmed.endsWith("吗")) {
        out += "继续深入这个话题"
        out += "换个角度回答"
    }
    out += "总结要点"
    out += "列出下一步计划"
    out += "重新生成"
    return out.distinct().take(4)
}

/** 建议胶囊行：横向 LazyRow，全圆角胶囊，点击直接发送（对标 rikkahub chatSuggestions） */
@Composable
private fun SuggestionRow(
    suggestions: List<String>,
    onPick: (String) -> Unit,
) {
    LazyRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(suggestions.size) { i ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .clickable { onPick(suggestions[i]) }
                    .padding(horizontal = 2.dp, vertical = 1.dp),
            ) {
                Text(
                    suggestions[i],
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    maxLines = 1,
                )
            }
        }
    }
}
