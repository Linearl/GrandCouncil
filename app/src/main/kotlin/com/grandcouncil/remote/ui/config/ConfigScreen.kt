package com.grandcouncil.remote.ui.config

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.grandcouncil.remote.R
import com.grandcouncil.remote.ui.connections.ConnectionScreen
import com.grandcouncil.remote.ui.settings.SettingsScreen

/**
 * 配置页（三栏之「配置」）：连接管理（默认）+ 设置（主题/密度）。
 * tl2335：移除内层顶栏（合并到 MainScreen 主顶栏），设置入口移到内容区顶部。
 */
@Composable
fun ConfigScreen(modifier: Modifier = Modifier) {
    var showSettings by remember { mutableStateOf(false) }

    if (showSettings) {
        SettingsScreen(onBack = { showSettings = false })
        return
    }

    Column(modifier.fillMaxSize()) {
        // 设置入口（移到内容区顶部，不再占独立顶栏）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showSettings = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 4.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(stringResource(R.string.settings_title))
                }
            }
        }
        ConnectionScreen(embedded = true, padding = androidx.compose.foundation.layout.PaddingValues())
    }
}
