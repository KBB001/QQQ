package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.core.common.ApkInstaller
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.components.SonoraSettingsActionRow
import com.example.ui.components.SonoraSettingsDivider
import com.example.ui.components.SonoraSettingsSwitchRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityScreen(
    onBack: () -> Unit,
    onOpenAppUpdate: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: SecurityViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showWipeDialog by remember { mutableStateOf(false) }

    val signatureFingerprint = remember(context) {
        ApkInstaller.getInstalledSignatureFingerprint(context)
    }

    val notCheckedYetLabel = stringResource(R.string.security_not_checked_yet)
    val lastUpdateCheckLabel = remember(uiState.settings.lastUpdateCheckAtMs, notCheckedYetLabel) {
        val ts = uiState.settings.lastUpdateCheckAtMs
        if (ts > 0L) {
            SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ts))
        } else {
            notCheckedYetLabel
        }
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text(stringResource(R.string.security_clear_personal_title)) },
            text = {
                Text(
                    text = stringResource(R.string.security_clear_personal_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeDialog = false
                        viewModel.wipeSensitiveData(onShowMessage)
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_security_wipe_button")
                ) {
                    Text(stringResource(R.string.action_clear), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = stringResource(R.string.security_screen_title),
            onBack = onBack,
            backTestTag = "security_screen_back_button"
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = SonoraIcons.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.security_shield_active),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.security_shield_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SecurityStatusPill(
                                label = stringResource(
                                    if (uiState.databaseEncrypted) R.string.security_db_aes
                                    else R.string.security_db_protected
                                ),
                                active = uiState.databaseEncrypted,
                                modifier = Modifier.weight(1f)
                            )
                            SecurityStatusPill(
                                label = stringResource(
                                    if (uiState.keystoreBacked) R.string.security_keystore_active
                                    else R.string.security_key_isolated
                                ),
                                active = uiState.keystoreBacked,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = stringResource(R.string.security_section_encryption))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.security_db_and_sessions),
                            subtitle = stringResource(
                                if (uiState.keystoreBacked) R.string.security_keys_keystore
                                else R.string.security_aes_gcm
                            ),
                            valueText = if (uiState.databaseEncrypted) "SQLCipher" else "AES-256",
                            icon = SonoraIcons.Lock,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                onShowMessage(context.getString(R.string.security_db_encrypted_sub))
                            }
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsSwitchRow(
                            title = stringResource(R.string.security_encrypt_backups),
                            subtitle = stringResource(R.string.security_encrypt_backups_sub),
                            icon = SonoraIcons.Key,
                            checked = uiState.settings.encryptBackupsEnabled,
                            onCheckedChange = viewModel::setEncryptBackupsEnabled,
                            testTag = "toggle_encrypt_backups"
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsSwitchRow(
                            title = stringResource(R.string.security_screen_protection),
                            subtitle = stringResource(R.string.security_screen_protection_sub),
                            icon = SonoraIcons.VisibilityOff,
                            checked = uiState.settings.screenSecurityEnabled,
                            onCheckedChange = viewModel::setScreenSecurityEnabled,
                            testTag = "toggle_screen_security"
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = stringResource(R.string.security_section_network))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.security_https_title),
                            subtitle = stringResource(R.string.security_https_sub),
                            valueText = "TLS 1.2+",
                            icon = SonoraIcons.Shield,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                onShowMessage(context.getString(R.string.security_https_all_ok))
                            }
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.security_blocked_http_title),
                            subtitle = uiState.lastBlockedHost?.let { host ->
                                stringResource(R.string.security_last_blocked_host, host)
                            } ?: stringResource(R.string.security_no_insecure_session),
                            valueText = uiState.blockedInsecureCount.toString(),
                            icon = SonoraIcons.WifiOff,
                            iconTint = if (uiState.blockedInsecureCount > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            onClick = {
                                val message = uiState.lastBlockedHost?.let { host ->
                                    context.getString(
                                        R.string.security_blocked_http_full,
                                        uiState.blockedInsecureCount,
                                        host
                                    )
                                } ?: context.getString(R.string.security_no_http_found)
                                onShowMessage(message)
                            }
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = stringResource(R.string.security_section_updates))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsSwitchRow(
                            title = stringResource(R.string.security_auto_updates),
                            subtitle = stringResource(R.string.security_auto_updates_sub),
                            icon = Icons.Rounded.Refresh,
                            checked = uiState.settings.autoCheckUpdatesEnabled,
                            onCheckedChange = viewModel::setAutoCheckUpdatesEnabled,
                            testTag = "toggle_auto_check_updates"
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.security_apk_sig_title),
                            subtitle = stringResource(R.string.security_last_check, lastUpdateCheckLabel),
                            valueText = signatureFingerprint ?: "v${BuildConfig.VERSION_NAME}",
                            icon = SonoraIcons.Key,
                            onClick = onOpenAppUpdate
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = stringResource(
                                if (uiState.isCheckingUpdates) R.string.security_checking_releases
                                else R.string.security_check_updates_now
                            ),
                            subtitle = stringResource(R.string.security_go_to_updates),
                            valueText = if (uiState.isCheckingUpdates) "..." else stringResource(R.string.action_check),
                            icon = Icons.Rounded.Refresh,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                viewModel.checkForUpdatesNow(
                                    onUpToDateOrError = onShowMessage,
                                    onUpdateAvailable = { version ->
                                        onShowMessage(
                                            context.getString(R.string.security_update_available_banner, version)
                                        )
                                        onOpenAppUpdate()
                                    }
                                )
                            },
                            modifier = Modifier.testTag("security_check_updates_button")
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = stringResource(R.string.security_section_data))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsActionRow(
                            title = stringResource(
                                if (uiState.isWipingData) R.string.security_clearing_data
                                else R.string.security_clear_personal_row
                            ),
                            subtitle = stringResource(R.string.security_clear_personal_row_sub),
                            valueText = stringResource(R.string.action_reset),
                            icon = SonoraIcons.DeleteOutline,
                            iconTint = MaterialTheme.colorScheme.error,
                            onClick = {
                                if (!uiState.isWipingData) {
                                    showWipeDialog = true
                                }
                            },
                            modifier = Modifier.testTag("security_wipe_data_button")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityStatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}
