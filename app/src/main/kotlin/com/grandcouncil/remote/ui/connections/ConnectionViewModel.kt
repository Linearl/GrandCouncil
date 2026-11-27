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
        )
    }

    fun closeEditor() {
        _uiState.value = _uiState.value.copy(editing = null, isNewEditor = false)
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
            closeEditor()
        }
    }

    /** C3 保存前必测：自动跑完整诊断，全部通过才保存；失败阻止保存并给出失败原因 */
    fun saveWithTest(profile: ConnectionProfile) {
        if (_uiState.value.saving) return
        // tl1539：scheme 归一化放在测试之前——测的就是归一化后的 URL，和连接卡展示一致
        val normalized = profile.copy(baseUrl = ConnectionProfile.normalizeScheme(profile.baseUrl))
        _uiState.value = _uiState.value.copy(saving = true, editorError = null)
        viewModelScope.launch {
            val results = mutableListOf<ConnectionTester.TestResult>()
            tester.test(normalized) { results += it }
            val ok = results.isNotEmpty() && results.all { it.success }
            if (ok) {
                // 任务 542：按 URL 身份键合并（同 saveProfile）
                val updated = ConnectionProfile.mergeByIdentity(_uiState.value.profiles, normalized)
                connectionStore.save(updated)
                // GC-20：保存成功记最近链接（供新建表单快捷复用）
                connectionStore.recordRecent(normalized.baseUrl)
                _uiState.value = _uiState.value.copy(saving = false)
                closeEditor()
            } else {
                val reason = results.lastOrNull()?.message ?: "未知错误"
                _uiState.value = _uiState.value.copy(
                    saving = false,
                    editorError = "测试未通过：$reason",
                )
            }
        }
    }

    fun deleteProfile(profile: ConnectionProfile) {
        viewModelScope.launch {
            connectionStore.save(_uiState.value.profiles.filter { it.id != profile.id })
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
