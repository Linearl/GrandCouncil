package com.grandcouncil.remote.ui.connections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grandcouncil.remote.connection.ConnectionProfile
import com.grandcouncil.remote.connection.ConnectionStore
import com.grandcouncil.remote.connection.ConnectionTester
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ConnectionUiState(
    val profiles: List<ConnectionProfile> = emptyList(),
    /** 正在测试的连接 id → 测试结果序列 */
    val testResults: Map<String, List<ConnectionTester.TestResult>> = emptyMap(),
    val testingIds: Set<String> = emptySet(),
    /** 正在编辑的连接（null 表示未打开编辑器） */
    val editing: ConnectionProfile? = null,
    val isNewEditor: Boolean = false,
    /** C3 保存前必测：测试中 / 编辑器内错误提示 */
    val saving: Boolean = false,
    val editorError: String? = null,
    /** C3 体验强化（20261213 实测缺口：测试中只变按钮、结果只有末尾一行红字，用户
     *  等待时零反馈以为卡死）：保存前测试的逐层实时结果——编辑器顶部同向导式展示 */
    val editorTestResults: List<ConnectionTester.TestResult> = emptyList(),
    /** 测试/保存分离（20261213 用户规格）：「测试」显式跑诊断，通过后「保存」才放行。
     *  编辑器内连接字段（地址/令牌/超时/项目）任一变更即重置为 false，须重测。 */
    val editorTestPassed: Boolean = false,
    /** tl2338：导出/导入连接配置的反馈（成功/失败文案，UI 消费后清空） */
    val transferNotice: String? = null,
)

class ConnectionViewModel(
    private val connectionStore: ConnectionStore,
    private val tester: ConnectionTester,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConnectionUiState())
    val uiState: StateFlow<ConnectionUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            connectionStore.profiles.collect { profiles ->
                _uiState.value = _uiState.value.copy(profiles = profiles)
            }
        }
        // 任务 542：历史重复条目（同 URL 不同 id，如尾斜杠差异）启动时落盘收敛一次
        viewModelScope.launch { connectionStore.convergeDuplicates() }
    }

    fun openEditor(profile: ConnectionProfile? = null) {
        _uiState.value = _uiState.value.copy(
            // 新建（无参）时用空草稿，否则 editing=null 导致对话框不渲染
            editing = profile ?: ConnectionProfile(
                id = ConnectionProfile.newId(),
                name = "",
                baseUrl = "",
            ),
            isNewEditor = profile == null,
            editorError = null,
            editorTestResults = emptyList(),
            editorTestPassed = false,
        )
    }

    fun closeEditor() {
        _uiState.value = _uiState.value.copy(
            editing = null,
            isNewEditor = false,
            editorError = null,
            editorTestResults = emptyList(),
            editorTestPassed = false,
        )
    }

    /** 编辑器内连接字段变更 → 已通过的测试作废，须重测（20261213 测试/保存分离规格） */
    fun onDraftEdited() {
        if (_uiState.value.editorTestPassed || _uiState.value.editorError != null) {
            _uiState.value = _uiState.value.copy(editorTestPassed = false, editorError = null)
        }
    }

    /** 「测试」按钮（只测不保存）：跑完整诊断，逐层实时回传；通过置 editorTestPassed 放行保存 */
    fun testDraft(profile: ConnectionProfile) {
        if (_uiState.value.saving) return
        val normalized = profile.copy(baseUrl = ConnectionProfile.normalizeScheme(profile.baseUrl))
        _uiState.value = _uiState.value.copy(
            saving = true,
            editorError = null,
            editorTestResults = emptyList(),
            editorTestPassed = false,
        )
        viewModelScope.launch {
            val results = mutableListOf<ConnectionTester.TestResult>()
            tester.test(normalized) { result ->
                results += result
                _uiState.value = _uiState.value.copy(editorTestResults = results.toList())
            }
            // 20261213 公网诊断版：信息层（blocking=false，公网对照/路由出口）如实显示
            // 但不计入保存门——手机没公网不该拦一个局域网连接的保存
            val firstBlockFail = results.firstOrNull { it.blocking && !it.success }
            val ok = results.isNotEmpty() && firstBlockFail == null
            _uiState.value = _uiState.value.copy(
                saving = false,
                editorTestPassed = ok,
                editorError = if (ok) null else "测试未通过：${firstBlockFail?.message ?: "未知错误"}——调整地址或网络后点「测试」重测",
            )
        }
    }

    /** 「保存」按钮：仅在 editorTestPassed（本次编辑会话内测试通过）后放行——测试/保存分离的最后闸口 */
    fun saveDraft(profile: ConnectionProfile) {
        if (_uiState.value.saving) return
        if (!_uiState.value.editorTestPassed) {
            _uiState.value = _uiState.value.copy(editorError = "请先点「测试」，通过后才能保存")
            return
        }
        saveProfile(profile)
    }

    fun saveProfile(profile: ConnectionProfile) {
        // 任务 542：按 URL 身份键合并——同一 serve 更新原条目（保留原 id），不再新增重复设备。
        // tl1539：保存时归一化 scheme（裸公网域名 → https）——连接卡、身份键、请求三方看到同一个 URL；
        // 只在请求时归一化的话，卡片上永远是手填原值，用户无法确认连接会走 https。
        val updated = ConnectionProfile.mergeByIdentity(
            _uiState.value.profiles,
            profile.copy(baseUrl = ConnectionProfile.normalizeScheme(profile.baseUrl)),
        )
        viewModelScope.launch {
            connectionStore.save(updated)
            // GC-20：保存成功记最近链接（供新建表单快捷复用）
            connectionStore.recordRecent(profile.baseUrl)
            closeEditor()
        }
    }

    /**
     * tl2338：导出连接配置 JSON（含 token 明文）——调用方 SAF 落盘。
     * 卸载重装/换机前备份；重装后用 [importConnections] 恢复，配置不再丢。
     */
    fun exportConnections(onReady: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { connectionStore.exportConnections() }
                .onSuccess { json ->
                    onReady(json)
                    _uiState.value = _uiState.value.copy(transferNotice = "已导出 ${uiState.value.profiles.size} 条连接配置（含令牌明文，请妥善保管备份文件）")
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(transferNotice = "导出失败：${e.message ?: "未知错误"}")
                }
        }
    }

    /**
     * tl2338：导入连接配置（与现存条目按身份键合并，不整表覆盖）。
     * 重装后导入即恢复连接；token/password 重新走 Keystore 加密落盘。
     */
    fun importConnections(jsonText: String) {
        viewModelScope.launch {
            runCatching { connectionStore.importConnections(jsonText) }
                .onSuccess { count ->
                    _uiState.value = _uiState.value.copy(
                        transferNotice = if (count == 0) "导入内容为空或无有效连接" else "已导入，现有 $count 条连接",
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(transferNotice = "导入失败：${e.message ?: "未知错误"}")
                }
        }
    }

    /** UI 消费完导出/导入反馈后清空 */
    fun clearTransferNotice() {
        if (_uiState.value.transferNotice != null) {
            _uiState.value = _uiState.value.copy(transferNotice = null)
        }
    }

    fun deleteProfile(profile: ConnectionProfile) {
        viewModelScope.launch {
            connectionStore.save(_uiState.value.profiles.filter { it.id != profile.id })
        }
    }

    /**
     * tl2476：启用/禁用连接配置（用户点名缺口）。
     * 禁用后配置行灰显标注「已禁用」，不参与刷新/新建会话/设备下拉——
     * 坏配置可临时禁用规避（否则任一配置失败即聚合 error 挡死好配置数据）。
     */
    fun toggleEnabled(profile: ConnectionProfile) {
        viewModelScope.launch {
            connectionStore.save(
                _uiState.value.profiles.map {
                    if (it.id == profile.id) it.copy(enabled = !it.enabled) else it
                },
            )
        }
    }

    /** 连接诊断（网络可达 → 认证 → 协议握手 → 能力探测），逐层回传结果 */
    fun testProfile(profile: ConnectionProfile) {
        if (profile.id in _uiState.value.testingIds) return
        _uiState.value = _uiState.value.copy(
            testingIds = _uiState.value.testingIds + profile.id,
            testResults = _uiState.value.testResults - profile.id,
        )
        viewModelScope.launch {
            val results = mutableListOf<ConnectionTester.TestResult>()
            tester.test(profile) { result ->
                results += result
                _uiState.value = _uiState.value.copy(
                    testResults = _uiState.value.testResults + (profile.id to results.toList()),
                )
            }
            _uiState.value = _uiState.value.copy(
                testingIds = _uiState.value.testingIds - profile.id,
            )
        }
    }
}
