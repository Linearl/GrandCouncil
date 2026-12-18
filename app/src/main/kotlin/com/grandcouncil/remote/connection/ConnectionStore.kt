package com.grandcouncil.remote.connection

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.grandcouncil.remote.security.CredentialCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.connectionDataStore by preferencesDataStore(name = "connections")

/**
 * 连接配置持久化（DataStore Preferences，JSON 序列化）。
 * A4 安全基线：token/password 在 Store 边界用 Android Keystore AES/GCM 加密后落盘
 * （JSON 里只有密文）；读取时解密回明文。密钥随设备 Keystore，卸载重装自动清除。
 * 老版本明文数据：解密失败时保留原文（平滑迁移）。
 */
class ConnectionStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val profilesKey = stringPreferencesKey("connection_profiles")
    private val activeIdKey = stringPreferencesKey("active_connection_id")

    private val serializer = ListSerializer(ConnectionProfile.serializer())

    /** 连接列表流（token/password 已解密为明文；读取时按身份键去重——任务 542） */
    val profiles: Flow<List<ConnectionProfile>> = context.connectionDataStore.data.map { prefs ->
        val raw = prefs[profilesKey] ?: return@map emptyList()
        runCatching { json.decodeFromString(serializer, raw) }
            .getOrDefault(emptyList())
            .map { it.decryptCredentials() }
            .let { ConnectionProfile.dedupeByIdentity(it) }
    }

    /** 当前使用的连接 id 流 */
    val activeId: Flow<String?> = context.connectionDataStore.data.map { it[activeIdKey] }

    /**
     * 历史重复条目落盘收敛（任务 542 验收②）：同一 serve（URL 归一化后相同）
     * 只保留最早创建的一条。App 启动/进配置页时调用一次；无重复时不写盘。
     * @return 发生合并时为 true（被合并的条目数）。
     */
    suspend fun convergeDuplicates(): Int {
        val current = context.connectionDataStore.data.first()[profilesKey]
            ?.let { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList()) }
            ?.map { it.decryptCredentials() }
            ?: return 0
        val deduped = ConnectionProfile.dedupeByIdentity(current)
        if (deduped.size == current.size) return 0
        save(deduped)
        return current.size - deduped.size
    }

    suspend fun save(profiles: List<ConnectionProfile>) {
        val encrypted = profiles.map { it.encryptCredentials() }
        context.connectionDataStore.edit { prefs ->
            prefs[profilesKey] = json.encodeToString(serializer, encrypted)
        }
    }

    /** GC-20：记录最近链接（连接保存成功后调用；最多 5 条，私有 SharedPreferences） */
    fun recordRecent(url: String) {
        RecentLinksStore(context).add(url)
    }

    suspend fun setActive(id: String?) {
        context.connectionDataStore.edit { prefs ->
            if (id == null) prefs.remove(activeIdKey) else prefs[activeIdKey] = id
        }
    }

    /**
     * tl2338：导出连接配置（JSON，含 token 明文）——卸载重装/换机前备份用。
     *
     * 调用方负责把返回串安全落盘（SAF 写用户选的文件）。凭据是明文导出：备份文件
     * 本身是敏感数据，提示用户别放共享目录。Android Keystore 密钥随 App 卸载消失，
     * 重装后无法解密旧密文——所以导出走明文、导入时重新加密，这是唯一能让配置
     * 在「卸载→重装」后复活的路径（tl2338 根因：签名不匹配被迫卸载重装清 DataStore）。
     */
    suspend fun exportConnections(): String {
        val current = context.connectionDataStore.data.first()[profilesKey]
            ?.let { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList()) }
            ?.map { it.decryptCredentials() }
            .orEmpty()
        return json.encodeToString(serializer, current)
    }

    /**
     * tl2338：导入连接配置（[exportConnections] 的逆操作）。
     *
     * 与现存条目按身份键合并（[ConnectionProfile.mergeByIdentity]），不整表覆盖——
     * 重装后导入不会冲掉用户已重建的新连接。token/password 重新走 Keystore 加密落盘。
     * @return 合并后的条目总数。
     */
    suspend fun importConnections(jsonText: String): Int {
        val imported = runCatching { json.decodeFromString(serializer, jsonText) }
            .getOrDefault(emptyList())
            .map { it.decryptCredentials() }
        if (imported.isEmpty()) return 0
        val current = context.connectionDataStore.data.first()[profilesKey]
            ?.let { raw -> runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList()) }
            ?.map { it.decryptCredentials() }
            .orEmpty()
        var merged = current
        imported.forEach { merged = ConnectionProfile.mergeByIdentity(merged, it) }
        save(merged)
        return merged.size
    }

    /** 加密边界：明文 → 密文（空凭据跳过；加密失败保留原文避免数据丢失） */
    private fun ConnectionProfile.encryptCredentials(): ConnectionProfile = copy(
        token = if (token.isNotBlank()) CredentialCipher.encrypt(token) ?: token else token,
        password = if (password.isNotBlank()) CredentialCipher.encrypt(password) ?: password else password,
    )

    /** 解密边界：密文 → 明文（解密失败视为老明文，保留原文） */
    private fun ConnectionProfile.decryptCredentials(): ConnectionProfile = copy(
        token = if (token.isNotBlank()) CredentialCipher.decrypt(token) ?: token else token,
        password = if (password.isNotBlank()) CredentialCipher.decrypt(password) ?: password else password,
    )
}
