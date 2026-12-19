package com.grandcouncil.remote.ui.connections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.grandcouncil.remote.R
import com.grandcouncil.remote.connection.ConnectionGuide
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.connection.ConnectionStore
import com.grandcouncil.remote.connection.ConnectionTester
import com.grandcouncil.remote.connection.LocalNetworkPermission
import com.grandcouncil.remote.connection.RecentLinksStore
import com.grandcouncil.remote.scan.ScannerActivity
import com.grandcouncil.remote.scan.isValidPairUrl
import com.grandcouncil.remote.scan.splitScannedUrl
import kotlinx.coroutines.launch

/**
 * 连接管理（M1 验收：增/删/改 + 连接诊断测试；任务 7 起含 /capabilities 能力探测层）。
 * embedded=true 时由外层（ConfigScreen）提供 Scaffold 顶栏，本组件只渲染内容。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(
    embedded: Boolean = false,
    padding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(),
    viewModel: ConnectionViewModel = viewModel(
        factory = ConnectionViewModelFactory(LocalContext.current.applicationContext),
    ),
) {
    val state by viewModel.uiState.collectAsState()

    if (embedded) {
        ConnectionContent(state, viewModel, padding)
    } else {
        Scaffold(
            topBar = { TopAppBar(title = { Text(stringResource(R.string.connections_title)) }) },
            floatingActionButton = {
                FloatingActionButton(onClick = { viewModel.openEditor() }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.connections_add))
                }
            },
        ) { p ->
            ConnectionContent(state, viewModel, p)
        }
    }

    state.editing?.let { profile ->
        ProfileEditorDialog(
            initial = if (state.isNewEditor) null else profile,
            onDismiss = { viewModel.closeEditor() },
            onTest = { viewModel.testDraft(it) },
            onSave = { viewModel.saveDraft(it) },
            onDraftEdited = { viewModel.onDraftEdited() },
            saving = state.saving,
            editorError = state.editorError,
            editorTestResults = state.editorTestResults,
            testPassed = state.editorTestPassed,
            isNewEditor = state.isNewEditor,
        )
    }
}

@Composable
private fun ConnectionContent(
    state: ConnectionUiState,
    viewModel: ConnectionViewModel,
    padding: androidx.compose.foundation.layout.PaddingValues,
) {
    // tl2338：装新包丢连接配置——导出/导入备份（卸载重装后导入即恢复，不再丢配置）
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            }.onSuccess {
                android.widget.Toast.makeText(ctx, "已导出连接配置备份", android.widget.Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                android.widget.Toast.makeText(ctx, "导出失败：${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) viewModel.importConnections(text)
            }.onFailure { e ->
                android.widget.Toast.makeText(ctx, "读取备份失败：${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    // 导出/导入反馈条（消费后清空）
    LaunchedEffect(state.transferNotice) {
        state.transferNotice?.let { msg ->
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
            viewModel.clearTransferNotice()
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.openEditor() }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.connections_add))
            }
        },
    ) { p ->
        val contentModifier = Modifier.padding(padding)
        if (state.profiles.isEmpty()) {
            Box(contentModifier.fillMaxSize().padding(p), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.connections_empty))
            }
        } else {
            LazyColumn(contentModifier.fillMaxSize().padding(p)) {
                // tl2338：备份/恢复入口——装新包（签名不匹配被迫卸载重装）前备份，重装后导入恢复
                item(key = "transfer-actions") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "连接配置备份",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            scope.launch {
                                viewModel.exportConnections { json ->
                                    pendingExportJson = json
                                    exportLauncher.launch("grandcouncil-connections.json")
                                }
                            }
                        }) { Text("导出") }
                        TextButton(onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }) { Text("导入") }
                    }
                }
                items(state.profiles, key = { "${it.id}-${it.identityKey()}" }) { profile ->
                    ProfileItem(
                        profile = profile,
                        testing = profile.id in state.testingIds,
                        results = state.testResults[profile.id].orEmpty(),
                        onTest = { viewModel.testProfile(profile) },
                        onEdit = { viewModel.openEditor(profile) },
                        onDelete = { viewModel.deleteProfile(profile) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileItem(
    profile: ConnectionProfile,
    testing: Boolean,
    results: List<ConnectionTester.TestResult>,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    // 名称空值回退：向导保存的连接 name=baseUrl，编辑器允许留空——
                    // 留空时标题是一行空白；名称就是地址时副标题不再把地址重复一遍
                    val displayName = profile.name.trim()
                    val nameIsUrl = displayName == profile.baseUrl.trim()
                    Text(
                        displayName.ifBlank { stringResource(R.string.connections_unnamed) },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        buildString {
                            append(profile.agentType.label)
                            append(" · ")
                            append(profile.type?.label ?: stringResource(R.string.connections_custom_address))
                            if (!nameIsUrl && profile.baseUrl.isNotBlank()) {
                                append(" · ")
                                append(profile.baseUrl)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onTest, enabled = !testing) {
                    if (testing) {
                        CircularProgressIndicator(Modifier.padding(4.dp))
                    } else {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = stringResource(R.string.connections_test),
                        )
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.connections_edit))
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.connections_delete))
                }
            }
            results.forEach { result ->
                // 任务 7：warn=连接可用但能力受限（旧版/能力探测未完成），警示色与纯通过区分
                val mark = if (result.success) if (result.warn) "△" else "✓" else "✗"
                val color = when {
                    !result.success -> MaterialTheme.colorScheme.error
                    result.warn -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                }
                Text(
                    "$mark ${result.step.title}：${result.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                )
            }
            // 连接失败的排查提示。原先这里写的是 GC 开发仓里的脚本命令
            // （bash scripts/serve-manager.sh start …）——用户电脑上没有这个脚本，
            // 且把连接名当成了项目名。改为用户实际能照着做的排查步骤。
            if (results.any { !it.success }) {
                Text(
                    stringResource(R.string.connections_fail_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除连接") },
            text = { Text("确定删除「${profile.name}」？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.connections_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.connections_cancel))
                }
            },
        )
    }
}

/** 连接编辑/新建对话框（含向导文案；C2 宿主命令 + C3 保存前必测）。
 *  tl2336：首次添加（isNewEditor=true）直达扫码/粘贴，跳过表单；已有连接仍走完整表单。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditorDialog(
    initial: ConnectionProfile?,
    onDismiss: () -> Unit,
    onTest: (ConnectionProfile) -> Unit,
    onSave: (ConnectionProfile) -> Unit,
    onDraftEdited: () -> Unit,
    saving: Boolean = false,
    editorError: String? = null,
    editorTestResults: List<ConnectionTester.TestResult> = emptyList(),
    testPassed: Boolean = false,
    isNewEditor: Boolean = false,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "") }
    var token by remember { mutableStateOf(initial?.token ?: "") }
    var timeout by remember { mutableStateOf((initial?.timeoutMs ?: 20_000L).toString()) }
    var agentType by remember { mutableStateOf(initial?.agentType ?: com.grandcouncil.remote.model.AgentType.REASONIX) }
    var connectionType by remember { mutableStateOf<com.grandcouncil.remote.connection.ConnectionType?>(initial?.type) }
    var projectId by remember { mutableStateOf(initial?.projectId ?: "") }
    // tl2222 代理模式开关（默认开；向后兼容旧配置默认直连行为不变）
    var desktopProxyMode by remember { mutableStateOf(initial?.desktopProxyMode ?: true) }
    // Android 17+ 本地网络权限：目标是局域网地址且未授权时，点「测试」先拉系统授权弹窗
    val requestLocalNetwork = rememberLocalNetworkPermissionRequest()
    // tl1539 简化：认证固定 TOKEN（不再提供无 token/密码方式），authMode 选择器与密码框移除
    // GC-20：扫码配对 launcher（扫到 http(s) 地址回填；tl1539②：query 拆两字段——
    // Base URL 只收干净地址，token 拆进 token 字段并切 TOKEN 模式）
    val scanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val url = result.data?.getStringExtra(ScannerActivity.EXTRA_URL)
        if (!url.isNullOrBlank()) {
            // tl1539②：query 拆两字段（含桌面 encodeURIComponent 的防御 decode，9 测试钉住）。
            // tl1552 分支的 parseServePairingUrl 与此功能重叠，合并取 splitScannedUrl（SSOT）
            val (clean, scannedToken) = splitScannedUrl(url)
            baseUrl = clean
            if (scannedToken != null) {
                token = scannedToken
            }
            onDraftEdited()
        }
    }
    // tl1552 子项A：最近链接（地址+时间，一键回填含 token 拆分；带清空入口）
    val editorContext = LocalContext.current
    val recentStore = remember(editorContext) { RecentLinksStore(editorContext) }
    var recentLinks by remember(editorContext) { mutableStateOf(recentStore.list()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) stringResource(R.string.connections_add) else "编辑连接") },
        text = {
            // tl1552：内容可滚动——最近链接行加入后对话框固定高度装不下，不滚动会把
            // 其后所有行整体裁掉不可见（顺带修复旧版帮助文案被裁）。
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // tl2336：首次添加直达扫码/粘贴（跳过表单），已有连接仍走完整表单
                if (isNewEditor && baseUrl.isBlank()) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Text(
                            "快速添加连接",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        Text(
                            "扫码或粘贴连接串，自动填入地址和令牌",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                onClick = { scanLauncher.launch(Intent(editorContext, ScannerActivity::class.java)) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("📷 扫码", style = MaterialTheme.typography.labelMedium)
                            }
                            val pasteClipboard = LocalClipboardManager.current
                            TextButton(
                                onClick = {
                                    val text = pasteClipboard.getText()?.toString()?.trim() ?: ""
                                    val (clean, scanned) = splitScannedUrl(text)
                                    if (text.isNotEmpty() && isValidPairUrl(clean)) {
                                        baseUrl = clean
                                        if (scanned != null) token = scanned
                                        onDraftEdited()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("📋 粘贴", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text(
                            "也可以手动输入 ↓",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
                // C3 体验强化（20261213）：保存前测试的逐层实时结果放表单顶部——
                // 「测试中」期间同向导式逐层出现 ✓/✗，用户能看到进行到哪一层、卡在哪层，
                // 不再是只变按钮的 12s 黑等待；测试/保存分离后通过态也有明确提示。
                if (saving || editorTestResults.isNotEmpty() || editorError != null || testPassed) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        if (saving) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                Text(
                                    "正在测试连接…",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        editorTestResults.forEach { result ->
                            val mark = if (result.success) "✓" else "✗"
                            val color = if (result.success) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                            Text(
                                "$mark ${result.step.title}：${result.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = color,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (editorError != null) {
                            Text(
                                editorError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (testPassed && !saving) {
                            Text(
                                "✓ 测试通过，可以保存",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (!saving && !testPassed && editorError == null && baseUrl.isNotBlank() && token.isNotBlank()) {
                            Text(
                                "先点「测试」，通过后才能保存",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        // 20261213 公网诊断版：一键复制逐层诊断结果（含版本/时间/目标），
                        // 供把读数原样回传——导出日志功能的第一片（剪贴板），文件导出下轮
                        if (!saving && editorTestResults.isNotEmpty()) {
                            val diagClipboard = LocalClipboardManager.current
                            val diagVersion = remember(editorContext) {
                                try {
                                    editorContext.packageManager
                                        .getPackageInfo(editorContext.packageName, 0).versionName
                                } catch (e: Exception) {
                                    "?"
                                }
                            }
                            TextButton(onClick = {
                                val text = buildString {
                                    appendLine(
                                        "GC 连接诊断 v$diagVersion " + java.text.SimpleDateFormat(
                                            "MM-dd HH:mm:ss",
                                            java.util.Locale.getDefault(),
                                        ).format(java.util.Date()),
                                    )
                                    appendLine("目标: $baseUrl")
                                    editorTestResults.forEach { r ->
                                        val mark = if (r.success) (if (r.warn) "△" else "✓") else "✗"
                                        appendLine("$mark ${r.step.title}：${r.message}")
                                    }
                                }
                                diagClipboard.setText(AnnotatedString(text))
                                android.widget.Toast.makeText(editorContext, "已复制诊断结果", android.widget.Toast.LENGTH_SHORT).show()
                            }) {
                                Text("复制诊断结果", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                // tl1539 简化：接入方式科普——本质都是「地址+访问令牌」两样，三种填法殊途同归
                // 文案与「使用指南」对齐：地址和令牌都在电脑端 Reasonix 桌面版的同一个页面获取
                Text(
                    "地址和令牌都在电脑端获取：Reasonix 桌面版 → 设置 → 集成与连接 → 本地服务。\n" +
                        "（设置里没有「本地服务」？先到 设置 → 实验室，在「资源治理」里把「本地服务」打开。）\n\n" +
                        "三种填法任选：\n" +
                        "· 剪贴板：电脑端点「复制连接」，再点下方「剪贴板」自动填入（最省事）\n" +
                        "· 扫码：电脑端同一页面出示二维码，用下方「扫码」拍摄或从相册选图\n" +
                        "· 手动输入：把地址和令牌分别填进下面两个框",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                OutlinedField(stringResource(R.string.field_name), name) { name = it }
                // 核心两框（tl1539 简化：只此两样必填）；连接字段变更 → 已通过的测试作废须重测
                OutlinedField(stringResource(R.string.field_base_url), baseUrl) {
                    baseUrl = it
                    onDraftEdited()
                }
                OutlinedField(stringResource(R.string.field_token), token) {
                    token = it
                    onDraftEdited()
                }
                // 三入口：剪贴板解析 / 扫码（扫码页内含相册选图）
                val entryScope = rememberCoroutineScope()
                val entryContext = LocalContext.current
                val entryClipboard = LocalClipboardManager.current
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "快速填入：",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        entryScope.launch {
                            val text = entryClipboard.getText()?.toString()?.trim() ?: ""
                            val (clean, scanned) = splitScannedUrl(text)
                            if (text.isNotEmpty() && isValidPairUrl(clean)) {
                                baseUrl = clean
                                if (scanned != null) token = scanned
                                onDraftEdited()
                                android.widget.Toast.makeText(entryContext, "已从剪贴板填入地址与令牌", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                android.widget.Toast.makeText(entryContext, "剪贴板无有效连接（先在电脑端点「复制连接」）", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) {
                        Text("📋 剪贴板", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = {
                        scanLauncher.launch(Intent(entryContext, ScannerActivity::class.java))
                    }) {
                        Text("📷 扫码", style = MaterialTheme.typography.labelMedium)
                    }
                }
                // tl1552 子项A：最近链接（仅新建时展示；地址+时间，一键回填含 token 拆分；可清空）
                // C2 宿主侧命令：按表单值生成 serve 启动命令（端口取 baseUrl，默认 18789）。
                // 这是给「电脑上没装桌面版、用命令行」的人用的进阶方式——加一句说明，
                // 否则普通用户看到一串命令不知道是什么、该不该管。
                // 高级可选项（网关/超时）——普通直连无需动；agent 类型固定 REASONIX 不再暴露
                OutlinedField("项目（连的是多项目网关时可选，平时留空）", projectId) { projectId = it }
                OutlinedField(stringResource(R.string.field_timeout), timeout) { timeout = it }
                // tl2222 代理模式开关（默认开）；tl2365 阶段1：代理模式=推荐默认，直连/接管=兼容保留
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "桌面代理模式（推荐）",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = desktopProxyMode,
                        onCheckedChange = { desktopProxyMode = it },
                    )
                }
                Text(
                    if (desktopProxyMode) {
                        "推荐：走桌面代理数据流（/tabs 列表 + inbox 发送 + /tabs/events 流式）——启动快、无需授权、功能完整。"
                    } else {
                        "兼容保留：直连/接管模式（/sessions + /submit）——需接管授权、功能受限，新功能不再更新。建议开启代理模式。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                // C2 宿主侧命令：按表单值生成 serve 启动命令（端口取 baseUrl，默认 18789）。
                // 这是给「电脑上没装桌面版、用命令行」的人用的进阶方式——加一句说明，
                // 否则普通用户看到一串命令不知道是什么、该不该管。
                val port = Regex(":(\\d+)").find(baseUrl)?.groupValues?.get(1) ?: "18789"
                val cmd = "reasonix serve --addr 0.0.0.0:$port --auth token"
                var copied by remember { mutableStateOf(false) }
                val clipboard = LocalClipboardManager.current
                val scope = rememberCoroutineScope()
                Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp)) {
                        Text(
                            "进阶：电脑上没有桌面版时，可以在命令行运行下面这条命令来启动服务（装了桌面版可忽略）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            Modifier.padding(top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                cmd,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(cmd))
                                copied = true
                                scope.launch {
                                    kotlinx.coroutines.delay(2000)
                                    copied = false
                                }
                            }) {
                                Text(if (copied) "已复制 ✓" else "复制命令")
                            }
                        }
                    }
                }
                // tl1552 子项A：最近链接（仅新建时展示；地址+时间，一键回填含 token 拆分；可清空）
                if (initial == null && recentLinks.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "最近链接：",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            recentStore.clear()
                            recentLinks = emptyList()
                        }) {
                            Text("清空", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        recentLinks.forEach { link ->
                            AssistChip(
                                onClick = {
                                    baseUrl = link.url
                                    if (link.token.isNotBlank()) {
                                        token = link.token
                                    }
                                    onDraftEdited()
                                },
                                label = {
                                    Text(
                                        "${link.url.removePrefix("http://").removePrefix("https://").take(24)}" +
                                            " · ${formatRecentTime(link.savedAt)}",
                                    )
                                },
                            )
                        }
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    com.grandcouncil.remote.connection.ConnectionType.entries.forEach { option ->
                        AssistChip(
                            onClick = {
                                connectionType = option
                                // 地址为空或仍是模板地址时才填入，避免覆盖用户手填
                                val isTemplate =
                                    com.grandcouncil.remote.connection.ConnectionType.entries.any { it.exampleUrl == baseUrl }
                                if (baseUrl.isBlank() || isTemplate) {
                                    baseUrl = option.exampleUrl
                                    onDraftEdited()
                                }
                            },
                            label = { Text(option.label) },
                        )
                    }
                }
                // 组网帮助文案（未选预设时显示通用建议）
                Text(
                    ConnectionGuide.stepsFor(connectionType).joinToString("\n") { "· $it" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    ConnectionGuide.RECOMMENDATION,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                // C3 失败原因已移至表单顶部（editorTestResults 区），此处不再重复
            }
        },
        confirmButton = {
            // 测试/保存分离（20261213 用户规格）：「测试」显式跑诊断给结果提醒，
            // 通过后才放行「保存」；保存时不再重复测试
            Row {
                val draftReady = baseUrl.isNotBlank() && token.isNotBlank() && !saving
                TextButton(
                    enabled = draftReady,
                    onClick = {
                        val draft = ConnectionProfile(
                            id = initial?.id ?: ConnectionProfile.newId(),
                            name = name.ifBlank { baseUrl },
                            agentType = agentType,
                            type = connectionType,
                            baseUrl = baseUrl,
                            authMode = com.grandcouncil.remote.connection.AuthMode.TOKEN,
                            projectId = projectId.trim().ifBlank { null },
                            token = token.trim(),
                            password = "",
                            timeoutMs = timeout.toLongOrNull() ?: 20_000L,
                            desktopProxyMode = desktopProxyMode,
                        )
                        // Android 17+：局域网目标未授权时先走系统授权弹窗，结果回来再测
                        val launched = requestLocalNetwork(draft.baseUrl) { onTest(draft) }
                        if (!launched) onTest(draft)
                    },
                ) { Text(if (saving) "测试中…" else "测试") }
                TextButton(
                    modifier = Modifier.padding(start = 4.dp),
                    onClick = {
                        onSave(
                            ConnectionProfile(
                                id = initial?.id ?: ConnectionProfile.newId(),
                                name = name.ifBlank { baseUrl },
                                agentType = agentType,
                                type = connectionType,
                                baseUrl = baseUrl,
                                authMode = com.grandcouncil.remote.connection.AuthMode.TOKEN,
                                projectId = projectId.trim().ifBlank { null },
                                token = token.trim(),
                                password = "",
                                timeoutMs = timeout.toLongOrNull() ?: 20_000L,
                                desktopProxyMode = desktopProxyMode,
                            )
                        )
                    },
                    // 测试通过才放行保存（VM 侧 saveDraft 再做一道防御校验）
                    enabled = draftReady && testPassed,
                ) { Text(stringResource(R.string.connections_save)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.connections_cancel)) }
        },
    )
}

// 简化表单组件（M1 不引入额外输入框依赖）
@Composable
private fun OutlinedField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

/** tl1552 子项A：最近链接时间展示（老数据/无时间为"—"） */
private fun formatRecentTime(savedAt: Long): String {
    if (savedAt <= 0) return "—"
    return java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(savedAt))
}

@Composable
private fun DropdownField(
    label: String,
    value: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    menu: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        ListItem(
            headlineContent = { Text(value) },
            overlineContent = { Text(label) },
            // 点击整行展开菜单（修复：此前无 clickable，菜单永远打不开）
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = onToggle) { menu() }
    }
}

/**
 * Android 17 起，应用访问局域网地址需要运行时权限 ACCESS_LOCAL_NETWORK（「附近设备」权限组）；
 * 未授权时连接表现为超时而不是报错（见 LocalNetworkPermission.kt）。
 * 返回 ensure(baseUrl, then)：需要授权时拉起系统弹窗、结果回来后调用 then 并返回 true；
 * 不需要或已授权时返回 false，由调用方直接继续。
 */
@Composable
private fun rememberLocalNetworkPermissionRequest(): (String, () -> Unit) -> Boolean {
    val context = LocalContext.current
    var afterResult by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 授权与否都继续测试：未授权时测试会给出精确指引（去系统设置开启「附近设备」）
        afterResult?.invoke()
        afterResult = null
    }
    return remember(launcher) {
        { baseUrl, then ->
            if (!LocalNetworkPermission.requiredFor(context, baseUrl)) {
                false
            } else {
                android.widget.Toast.makeText(
                    context,
                    "Android 17 起访问局域网设备需要「附近设备」权限，请在弹窗中允许",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
                afterResult = then
                launcher.launch(LocalNetworkPermission.PERMISSION)
                true
            }
        }
    }
}

/** ViewModel 工厂 */
class ConnectionViewModelFactory(private val appContext: android.content.Context) :
    androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        return ConnectionViewModel(
            ConnectionStore(appContext),
            // Android 17+：局域网目标缺 ACCESS_LOCAL_NETWORK 时连接只会超时，测试层据此给精确指引
            ConnectionTester(localNetworkGranted = { LocalNetworkPermission.isGranted(appContext) }),
        ) as T
    }
}
