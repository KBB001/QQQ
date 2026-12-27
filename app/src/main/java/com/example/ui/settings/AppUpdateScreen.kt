package com.example.ui.settings

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.core.common.ApkInstallCompatibility
import com.example.core.common.ApkInstaller
import com.example.domain.model.AppUpdateUiState
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.components.SonoraSettingsDivider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AppUpdateScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingInstallFile by remember { mutableStateOf<File?>(null) }
    var didAutoCheck by remember { mutableStateOf(false) }
    val isRepoConfigured = remember { viewModel.isUpdateSourceConfigured() }

    val signatureFingerprint = remember(context) {
        ApkInstaller.getInstalledSignatureFingerprint(context)
    }

    LaunchedEffect(isRepoConfigured) {
        if (isRepoConfigured && !didAutoCheck && uiState.updateState is AppUpdateUiState.Idle) {
            didAutoCheck = true
            viewModel.checkForUpdates(onMessage = onShowMessage, silentIfUpToDate = true)
        }
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val file = pendingInstallFile
        if (file != null && file.exists() && ApkInstaller.canRequestPackageInstalls(context)) {
            ApkInstaller.launchApkInstaller(context, file).onFailure { err ->
                onShowMessage(
                    context.getString(
                        R.string.update_installer_open_error,
                        err.localizedMessage ?: ""
                    )
                )
            }
            pendingInstallFile = null
        } else if (file != null && !ApkInstaller.canRequestPackageInstalls(context)) {
            onShowMessage(context.getString(R.string.update_allow_install_source))
        }
    }

    fun triggerInstall(file: File, bypassCompatibility: Boolean = false) {
        if (!bypassCompatibility) {
            when (val check = ApkInstaller.checkInstallCompatibility(context, file)) {
                is ApkInstallCompatibility.InvalidArchive -> {
                    onShowMessage(context.getString(R.string.update_apk_corrupted))
                    return
                }
                is ApkInstallCompatibility.PackageMismatch -> {
                    onShowMessage(
                        context.getString(R.string.update_apk_other_package, check.archivePackage)
                    )
                    return
                }
                is ApkInstallCompatibility.SignatureMismatch -> {
                    onShowMessage(context.getString(R.string.update_sig_mismatch_toast))
                    return
                }
                is ApkInstallCompatibility.VersionDowngrade -> {
                    onShowMessage(context.getString(R.string.update_downgrade_toast))
                    return
                }
                ApkInstallCompatibility.Compatible -> Unit
            }
        }
        if (ApkInstaller.canRequestPackageInstalls(context)) {
            ApkInstaller.launchApkInstaller(context, file).onFailure { err ->
                onShowMessage(
                    context.getString(
                        R.string.update_installer_open_error,
                        err.localizedMessage ?: ""
                    )
                )
            }
        } else {
            pendingInstallFile = file
            onShowMessage(context.getString(R.string.update_allow_unknown_sources))
            installPermissionLauncher.launch(ApkInstaller.createUnknownSourcesSettingsIntent(context))
        }
    }

    val updateState = uiState.updateState
    val isChecking = updateState is AppUpdateUiState.Checking
    val isDownloading = updateState is AppUpdateUiState.Downloading

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = stringResource(R.string.update_screen_title),
            onBack = onBack,
            backTestTag = "update_screen_back_button"
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val headlineVersion = when (updateState) {
                        is AppUpdateUiState.Available -> updateState.info.tagName
                        is AppUpdateUiState.Downloading -> updateState.info.tagName
                        is AppUpdateUiState.ReadyToInstall -> updateState.info.tagName
                        is AppUpdateUiState.UpToDate -> "v${updateState.currentVersion}"
                        else -> "v${BuildConfig.VERSION_NAME}"
                    }
                    val statusSubtitle = when (updateState) {
                        AppUpdateUiState.Idle -> if (isRepoConfigured) {
                            stringResource(R.string.update_build_autobackup, BuildConfig.VERSION_CODE)
                        } else {
                            stringResource(R.string.update_build_no_github, BuildConfig.VERSION_CODE)
                        }
                        AppUpdateUiState.Checking -> stringResource(R.string.update_checking_github)
                        is AppUpdateUiState.UpToDate -> stringResource(
                            R.string.update_up_to_date_build,
                            BuildConfig.VERSION_CODE
                        )
                        is AppUpdateUiState.CheckFailed -> updateState.message
                        is AppUpdateUiState.Available -> stringResource(
                            R.string.update_available_banner,
                            BuildConfig.VERSION_NAME
                        )
                        is AppUpdateUiState.Downloading -> stringResource(R.string.update_downloading_pkg)
                        is AppUpdateUiState.ReadyToInstall -> stringResource(
                            R.string.update_ready_pkg,
                            updateState.info.tagName
                        )
                    }

                    Text(
                        text = headlineVersion,
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = statusSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = when (updateState) {
                            is AppUpdateUiState.Available,
                            is AppUpdateUiState.ReadyToInstall,
                            is AppUpdateUiState.UpToDate -> MaterialTheme.colorScheme.primary
                            is AppUpdateUiState.CheckFailed -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    val keyLabel = if (!signatureFingerprint.isNullOrBlank()) {
                        stringResource(R.string.update_key_fingerprint, signatureFingerprint)
                    } else {
                        null
                    }
                    val metaParts = buildList {
                        if (isRepoConfigured) {
                            add(BuildConfig.GITHUB_REPOSITORY)
                        }
                        if (keyLabel != null) {
                            add(keyLabel)
                        }
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                when (updateState) {
                    is AppUpdateUiState.Downloading -> {
                        SonoraCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (updateState.progress >= 0f) {
                                    LinearProgressIndicator(
                                        progress = { updateState.progress },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                    val pct = (updateState.progress * 100).toInt()
                                    val downloadedMb = updateState.downloadedBytes / (1024f * 1024f)
                                    val totalMb = updateState.totalBytes / (1024f * 1024f)
                                    Text(
                                        text = stringResource(
                                            R.string.unit_download_progress_mb,
                                            pct,
                                            downloadedMb,
                                            totalMb
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                }
                                OutlinedButton(
                                    onClick = viewModel::dismissUpdateDialog,
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.update_cancel_download))
                                }
                            }
                        }
                    }

                    is AppUpdateUiState.ReadyToInstall -> {
                        val compatibility = remember(updateState.apkFile) {
                            ApkInstaller.checkInstallCompatibility(context, updateState.apkFile)
                        }
                        val hasConflict = compatibility is ApkInstallCompatibility.SignatureMismatch ||
                            compatibility is ApkInstallCompatibility.VersionDowngrade ||
                            compatibility is ApkInstallCompatibility.PackageMismatch
                        val savedName = updateState.savedToDownloadsName

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (compatibility is ApkInstallCompatibility.SignatureMismatch) {
                                val unknownLabel = stringResource(R.string.update_unknown_fingerprint)
                                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.update_sig_diff_title),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.update_sig_diff_body,
                                                compatibility.installedCertFingerprint.ifBlank { unknownLabel },
                                                compatibility.archiveCertFingerprint.ifBlank { unknownLabel }
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else if (compatibility is ApkInstallCompatibility.VersionDowngrade) {
                                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.update_downgrade_title),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.update_downgrade_body,
                                                compatibility.installedVersionCode,
                                                compatibility.archiveVersionCode
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else if (compatibility is ApkInstallCompatibility.PackageMismatch) {
                                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = stringResource(
                                            R.string.update_package_mismatch_body,
                                            compatibility.archivePackage,
                                            compatibility.expectedPackage
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }

                            if (!hasConflict) {
                                Button(
                                    onClick = { triggerInstall(updateState.apkFile) },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("update_install_apk_button")
                                ) {
                                    Text(stringResource(R.string.update_install_btn), fontWeight = FontWeight.Bold)
                                }
                            } else if (compatibility !is ApkInstallCompatibility.PackageMismatch) {
                                if (savedName != null) {
                                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = stringResource(R.string.update_saved_with_backup, savedName),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val directDelete = runCatching {
                                                context.startActivity(ApkInstaller.createUninstallIntent(context))
                                            }
                                            if (directDelete.isFailure) {
                                                runCatching {
                                                    context.startActivity(ApkInstaller.createAppDetailsSettingsIntent(context))
                                                }.onFailure {
                                                    onShowMessage(context.getString(R.string.update_step_2_desc))
                                                }
                                            }
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp)
                                            .testTag("update_uninstall_old_button")
                                    ) {
                                        Text(stringResource(R.string.update_step_2_btn), fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(ApkInstaller.createViewDownloadsIntent())
                                            }.onFailure {
                                                onShowMessage(
                                                    context.getString(R.string.update_step_3_desc, savedName)
                                                )
                                            }
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("update_open_downloads_button")
                                    ) {
                                        Text(stringResource(R.string.update_step_3_btn), fontWeight = FontWeight.SemiBold)
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                val backupRes = viewModel.savePreUpdateBackupSnapshot()
                                                val displayName = updateState.info.assetName.ifBlank {
                                                    "sonora-${updateState.info.tagName}.apk"
                                                }
                                                val res = withContext(Dispatchers.IO) {
                                                    ApkInstaller.saveApkToDownloads(
                                                        context = context,
                                                        apkFile = updateState.apkFile,
                                                        displayName = displayName
                                                    )
                                                }
                                                res.onSuccess { savedFileName ->
                                                    viewModel.markUpdateSavedToDownloads(savedFileName)
                                                    if (backupRes.isSuccess) {
                                                        onShowMessage(context.getString(R.string.update_backup_and_apk_saved))
                                                    } else {
                                                        onShowMessage(context.getString(R.string.update_apk_saved))
                                                    }
                                                }.onFailure {
                                                    onShowMessage(
                                                        it.localizedMessage ?: context.getString(R.string.update_save_error)
                                                    )
                                                }
                                            }
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp)
                                            .testTag("update_save_downloads_button")
                                    ) {
                                        Text(stringResource(R.string.update_step_1_btn), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    is AppUpdateUiState.Available -> {
                        Button(
                            onClick = {
                                viewModel.startUpdateDownload(
                                    info = updateState.info,
                                    onReadyToInstall = { downloadedFile ->
                                        when (val check = ApkInstaller.checkInstallCompatibility(context, downloadedFile)) {
                                            is ApkInstallCompatibility.Compatible -> triggerInstall(downloadedFile)
                                            is ApkInstallCompatibility.SignatureMismatch -> {
                                                onShowMessage(context.getString(R.string.update_sig_diff_inline))
                                            }
                                            is ApkInstallCompatibility.VersionDowngrade -> {
                                                onShowMessage(context.getString(R.string.update_downgrade_inline))
                                            }
                                            is ApkInstallCompatibility.PackageMismatch -> {
                                                onShowMessage(
                                                    context.getString(
                                                        R.string.update_apk_other_package,
                                                        check.archivePackage
                                                    )
                                                )
                                            }
                                            ApkInstallCompatibility.InvalidArchive -> {
                                                onShowMessage(context.getString(R.string.update_apk_corrupted))
                                            }
                                        }
                                    },
                                    onError = onShowMessage,
                                    onBackupWarning = onShowMessage
                                )
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("update_download_install_button")
                        ) {
                            Text(stringResource(R.string.update_install_btn), fontWeight = FontWeight.Bold)
                        }
                    }

                    is AppUpdateUiState.UpToDate -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = stringResource(
                                        R.string.update_latest_installed,
                                        updateState.currentVersion
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.checkForUpdates(onShowMessage, silentIfUpToDate = false) },
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("update_screen_recheck_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.update_check_again), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    is AppUpdateUiState.CheckFailed -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = updateState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                            Button(
                                onClick = { viewModel.checkForUpdates(onShowMessage, silentIfUpToDate = false) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("update_screen_retry_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.update_retry_check), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    else -> {
                        if (!isRepoConfigured) {
                            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = stringResource(R.string.update_disabled_local),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        } else {
                            Button(
                                onClick = { viewModel.checkForUpdates(onShowMessage, silentIfUpToDate = false) },
                                enabled = !isChecking && !isDownloading,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("update_screen_check_button")
                            ) {
                                if (isChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.update_checking_btn), fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.update_check_btn), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            item {
                val notesItems = remember(updateState, context) {
                    val rawNotes = when (updateState) {
                        is AppUpdateUiState.Available -> updateState.info.releaseNotes
                        is AppUpdateUiState.Downloading -> updateState.info.releaseNotes
                        is AppUpdateUiState.ReadyToInstall -> updateState.info.releaseNotes
                        else -> ""
                    }
                    formatReleaseNotes(context, rawNotes)
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SonoraSectionTitle(title = stringResource(R.string.update_whats_new_header))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        notesItems.forEachIndexed { index, (label, detail) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(96.dp)
                                )
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (index < notesItems.lastIndex) {
                                SonoraSettingsDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun formatReleaseNotes(context: Context, rawNotes: String): List<Pair<String, String>> {
    if (rawNotes.isBlank()) {
        return listOf(
            context.getString(R.string.update_fallback_note_audio_title) to
                context.getString(R.string.update_fallback_note_audio_body),
            context.getString(R.string.update_fallback_note_offline_title) to
                context.getString(R.string.update_fallback_note_offline_body),
            context.getString(R.string.update_fallback_note_sync_title) to
                context.getString(R.string.update_fallback_note_sync_body)
        )
    }
    val mainChangesLabel = context.getString(R.string.update_notes_main_changes)
    val comparePrefixToken = "__SONORA_COMPARE__:"
    val cleanedLines = rawNotes.lines()
        .map { raw ->
            var line = raw.trim()
                .replace(Regex("^#+\\s*"), "")
                .replace(Regex("^[-*•]+\\s*"), "")
                .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .trim()
            val changelogMatch = Regex(
                "(?i)^full\\s+changelog:?\\s+https?://\\S+/compare/(\\S+)$"
            ).find(line)
            if (changelogMatch != null) {
                val range = changelogMatch.groupValues[1].replace("...", " → ")
                line = "$comparePrefixToken$range"
            } else if (line.equals("What's Changed", ignoreCase = true)) {
                line = mainChangesLabel
            }
            line
        }
        .filter { it.isNotBlank() }
        .take(6)

    if (cleanedLines.isEmpty()) {
        return listOf(
            context.getString(R.string.update_notes_update) to
                context.getString(R.string.update_notes_stability)
        )
    }
    val historyLabel = context.getString(R.string.update_notes_history)
    val mapped = cleanedLines.mapIndexed { idx, line ->
        if (line.startsWith(comparePrefixToken)) {
            historyLabel to line.removePrefix(comparePrefixToken).trim()
        } else {
            context.getString(R.string.update_notes_change_idx, idx + 1) to line
        }
    }
    return if (mapped.size == 1 && mapped.first().first == historyLabel) {
        mapped + (
            context.getString(R.string.update_notes_release_content) to
                context.getString(R.string.update_notes_release_summary)
            )
    } else {
        mapped
    }
}

internal fun formatReleaseNotes(rawNotes: String): List<Pair<String, String>> {
    if (rawNotes.isBlank()) {
        return listOf(
            "Аудио движок" to "5-полосный эквалайзер с усилением баса и Spatial Audio",
            "Офлайн-режим" to "Фоновая очередь загрузок с прогрессом и автозагрузкой избранного по Wi-Fi",
            "Синхронизация" to "Двусторонняя интеграция с аккаунтом YouTube Music и JSON-бэкапом"
        )
    }
    val cleanedLines = rawNotes.lines()
        .map { raw ->
            var line = raw.trim()
                .replace(Regex("^#+\\s*"), "")
                .replace(Regex("^[-*•]+\\s*"), "")
                .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .trim()
            val changelogMatch = Regex(
                "(?i)^full\\s+changelog:?\\s+https?://\\S+/compare/(\\S+)$"
            ).find(line)
            if (changelogMatch != null) {
                val range = changelogMatch.groupValues[1].replace("...", " → ")
                line = "Сравнение версий: $range"
            } else if (line.equals("What's Changed", ignoreCase = true)) {
                line = "Основные изменения"
            }
            line
        }
        .filter { it.isNotBlank() }
        .take(6)

    if (cleanedLines.isEmpty()) {
        return listOf("Обновление" to "Улучшения стабильности и безопасности приложения")
    }
    val mapped = cleanedLines.mapIndexed { idx, line ->
        if (line.startsWith("Сравнение версий:")) {
            "История" to line.removePrefix("Сравнение версий:").trim()
        } else {
            "Изменение ${idx + 1}" to line
        }
    }
    return if (mapped.size == 1 && mapped.first().first == "История") {
        mapped + ("Состав релиза" to "Обновления функций, рекомендаций вайба и стабильности работы")
    } else {
        mapped
    }
}
