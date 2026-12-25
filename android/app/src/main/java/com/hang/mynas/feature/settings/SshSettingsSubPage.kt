package com.hang.mynas.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hang.mynas.R
import com.hang.mynas.core.designsystem.LanStashCard
import com.hang.mynas.core.designsystem.LanStashDestructiveConfirmDialog
import com.hang.mynas.core.designsystem.LanStashFormGroup
import com.hang.mynas.core.designsystem.LanStashFormSwitchRow
import com.hang.mynas.core.designsystem.LanStashStatusBanner
import com.hang.mynas.core.designsystem.LanStashSubPage
import com.hang.mynas.core.designsystem.LocalToastController
import com.hang.mynas.core.session.ConnectedWorkspace
import com.hang.mynas.ui.theme.LanStashTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive

/** 4.8：SSH 开关，复用 DSM 会话，二次确认并提示公网暴露风险。 */
@Composable
fun SshSettingsSubPage(workspace: ConnectedWorkspace, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val toast = LocalToastController.current
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    var port by remember { mutableStateOf(22) }
    var isBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var pendingEnable by remember { mutableStateOf<Boolean?>(null) }
    val savedLabel = stringResource(R.string.ssh_saved)

    suspend fun load() {
        val data = runCatching {
            workspace.api.call(
                workspace.resolvedProfile,
                workspace.session,
                "SYNO.Core.Terminal",
                1,
                "get",
            )
        }.getOrNull()
        if (data == null) {
            error = true
            return
        }
        enabled = listOf("enable_ssh", "ssh_enable", "enabled")
            .firstNotNullOfOrNull { data[it]?.jsonPrimitive?.content }
            ?.let { it == "true" || it == "1" } ?: false
        port = data["ssh_port"]?.jsonPrimitive?.content?.toIntOrNull() ?: port
        error = false
    }

    LaunchedEffect(workspace) { load() }

    LanStashSubPage(title = stringResource(R.string.ssh_title), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (error) {
                LanStashStatusBanner(
                    message = stringResource(R.string.ssh_error),
                    recovery = stringResource(R.string.ssh_admin_hint),
                    isError = true,
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = { scope.launch { load() } },
                )
            }
            LanStashFormGroup(title = stringResource(R.string.ssh_status)) {
                LanStashCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.ssh_status), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(if (enabled == true) R.string.ssh_on else R.string.ssh_off),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (enabled == true) LanStashTheme.palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.ssh_port), style = MaterialTheme.typography.bodyMedium)
                        Text("$port", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                LanStashFormSwitchRow(
                    title = stringResource(R.string.ssh_enable),
                    subtitle = stringResource(R.string.ssh_admin_hint),
                    checked = enabled == true,
                    onCheckedChange = { target -> pendingEnable = target },
                )
            }
            if (enabled == true) {
                LanStashStatusBanner(
                    message = stringResource(R.string.ssh_warning),
                    isError = true,
                )
            }
            Text(
                stringResource(R.string.ssh_admin_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    pendingEnable?.let { target ->
        LanStashDestructiveConfirmDialog(
            title = stringResource(if (target) R.string.ssh_confirm_enable_title else R.string.ssh_confirm_disable_title),
            message = stringResource(if (target) R.string.ssh_confirm_enable_msg else R.string.ssh_confirm_disable_msg),
            confirmLabel = stringResource(if (target) R.string.ssh_enable else R.string.ssh_disable),
            onConfirm = {
                pendingEnable = null
                if (isBusy) return@LanStashDestructiveConfirmDialog
                isBusy = true
                scope.launch {
                    val ok = runCatching {
                        workspace.api.call(
                            workspace.resolvedProfile,
                            workspace.session,
                            "SYNO.Core.Terminal",
                            1,
                            "set",
                            mapOf("enable_ssh" to target.toString()),
                        )
                    }.isSuccess
                    if (ok) {
                        enabled = target
                        error = false
                        toast.showSuccess(savedLabel)
                    } else {
                        error = true
                    }
                    isBusy = false
                }
            },
            onDismiss = { pendingEnable = null },
        )
    }
}
