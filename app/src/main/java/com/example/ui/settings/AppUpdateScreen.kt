package com.example.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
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
import java.util.Locale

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
                onShowMessage("Не удалось открыть установщик: ${err.localizedMessage}")
            }
            pendingInstallFile = null
        } else if (file != null && !ApkInstaller.canRequestPackageInstalls(context)) {
            onShowMessage("Разрешите установку из этого источника, чтобы обновить Sonora")
        }
    }

    fun triggerInstall(file: File, bypassCompatibility: Boolean = false) {
        if (!bypassCompatibility) {
            when (val check = ApkInstaller.checkInstallCompatibility(context, file)) {
                is ApkInstallCompatibility.InvalidArchive -> {
                    onShowMessage("APK-файл повреждён. Повторите загрузку.")
                    return
                }
                is ApkInstallCompatibility.PackageMismatch -> {
                    onShowMessage("Скачанный APK относится к другому пакету (${check.archivePackage}).")
                    return
                }
                is ApkInstallCompatibility.SignatureMismatch -> {
                    onShowMessage("Ключи подписи не совпадают — используйте сохранение с бэкапом и переустановку.")
                    return
                }
                is ApkInstallCompatibility.VersionDowngrade -> {
                    onShowMessage("Версия APK ниже установленной — используйте переустановку с бэкапом.")
                    return
                }
                ApkInstallCompatibility.Compatible -> Unit
            }
        }
        if (ApkInstaller.canRequestPackageInstalls(context)) {
            ApkInstaller.launchApkInstaller(context, file).onFailure { err ->
                onShowMessage("Не удалось открыть установщик: ${err.localizedMessage}")
            }
        } else {
            pendingInstallFile = file
            onShowMessage("Разрешите установку из неизвестных источников для Sonora")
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
            title = "Обновление",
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
                            "Текущая сборка ${BuildConfig.VERSION_CODE} • Автобэкап перед установкой"
                        } else {
                            "Текущая сборка ${BuildConfig.VERSION_CODE} • Сборка без привязанного репозитория GitHub"
                        }
                        AppUpdateUiState.Checking -> "Проверка новых релизов на GitHub..."
                        is AppUpdateUiState.UpToDate -> "Установлена актуальная версия (сборка ${BuildConfig.VERSION_CODE})"
                        is AppUpdateUiState.CheckFailed -> updateState.message
                        is AppUpdateUiState.Available -> "Доступно обновление приложения Sonora (у вас v${BuildConfig.VERSION_NAME})"
                        is AppUpdateUiState.Downloading -> "Загрузка пакета обновления..."
                        is AppUpdateUiState.ReadyToInstall -> "Пакет ${updateState.info.tagName} загружен и проверен"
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

                    val metaParts = buildList {
                        if (isRepoConfigured) {
                            add(BuildConfig.GITHUB_REPOSITORY)
                        }
                        if (!signatureFingerprint.isNullOrBlank()) {
                            add("Ключ: $signatureFingerprint")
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
                                        text = String.format(Locale.US, "%d%% (%.1f / %.1f МБ)", pct, downloadedMb, totalMb),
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
                                    Text("Отменить загрузку")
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
                                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Ключ подписи отличается от установленной сборки",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "Установлено: ${compatibility.installedCertFingerprint.ifBlank { "неизвестно" }} • Новый APK: ${compatibility.archiveCertFingerprint.ifBlank { "неизвестно" }}.\nAndroid разрешает прямое обновление только поверх того же ключа. После разового перехода все следующие релизы будут ставиться напрямую без удаления.\n\n1. Нажмите «Сохранить APK и бэкап» — сохранится аккаунт YouTube, медиатека и настройки.\n2. Удалите старую версию.\n3. Откройте «Загрузки», установите новый APK и восстановите копию в Настройках.",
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
                                            text = "Код версии нового APK ниже установленного",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "Установлен build ${compatibility.installedVersionCode}, в пакете ${compatibility.archiveVersionCode}.\n\n1. Сохраните APK и бэкап медиатеки.\n2. Удалите текущую сборку.\n3. Установите файл из папки «Загрузки».",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else if (compatibility is ApkInstallCompatibility.PackageMismatch) {
                                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Идентификатор пакета (${compatibility.archivePackage}) отличается от ${compatibility.expectedPackage}.",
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
                                    Text("Установить обновление", fontWeight = FontWeight.Bold)
                                }
                            } else if (compatibility !is ApkInstallCompatibility.PackageMismatch) {
                                if (savedName != null) {
                                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "Готово: «$savedName» и бэкап сохранены в «Загрузки». Удалите старую сборку и откройте сохранённый APK.",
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
                                                    onShowMessage("Откройте Настройки → Приложения → Sonora → Удалить")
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
                                        Text("2. Удалить старую версию", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(ApkInstaller.createViewDownloadsIntent())
                                            }.onFailure {
                                                onShowMessage("Откройте «Файлы» → Загрузки → $savedName")
                                            }
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("update_open_downloads_button")
                                    ) {
                                        Text("3. Открыть Загрузки", fontWeight = FontWeight.SemiBold)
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
                                                        onShowMessage("Бэкап и APK сохранены в Загрузки")
                                                    } else {
                                                        onShowMessage("APK сохранён в Загрузки")
                                                    }
                                                }.onFailure {
                                                    onShowMessage(it.localizedMessage ?: "Ошибка сохранения")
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
                                        Text("1. Сохранить APK и бэкап", fontWeight = FontWeight.Bold)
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
                                                onShowMessage("Ключ подписи отличается — следуйте инструкции на экране для переустановки с бэкапом")
                                            }
                                            is ApkInstallCompatibility.VersionDowngrade -> {
                                                onShowMessage("Версия APK ниже установленной — сохраните бэкап для переустановки")
                                            }
                                            is ApkInstallCompatibility.PackageMismatch -> {
                                                onShowMessage("Скачанный APK относится к другому пакету (${check.archivePackage})")
                                            }
                                            ApkInstallCompatibility.InvalidArchive -> {
                                                onShowMessage("APK-файл повреждён. Повторите загрузку.")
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
                            Text("Установить обновление", fontWeight = FontWeight.Bold)
                        }
                    }

                    is AppUpdateUiState.UpToDate -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "У вас уже установлена последняя версия Sonora (${updateState.currentVersion}).",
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
                                Text("Проверить снова", fontWeight = FontWeight.SemiBold)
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
                                Text("Повторить проверку", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    else -> {
                        if (!isRepoConfigured) {
                            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Автообновление с GitHub отключено для локальной сборки, так как не задан GITHUB_REPOSITORY.",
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
                                    Text("Проверка...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Проверить обновление", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            item {
                val notesItems = remember(updateState) {
                    val rawNotes = when (updateState) {
                        is AppUpdateUiState.Available -> updateState.info.releaseNotes
                        is AppUpdateUiState.Downloading -> updateState.info.releaseNotes
                        is AppUpdateUiState.ReadyToInstall -> updateState.info.releaseNotes
                        else -> ""
                    }
                    formatReleaseNotes(rawNotes)
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SonoraSectionTitle(title = "ЧТО НОВОГО В ВЕРСИИ")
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
