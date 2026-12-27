package com.example.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.RadioButton
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.core.common.DurationFormatter
import com.example.domain.model.AccountSyncState
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AppUpdateUiState
import com.example.domain.model.AudioQuality
import com.example.domain.model.CookieConsentStatus
import com.example.playback.EqualizerState
import com.example.ui.account.YouTubeAccountViewModel
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraFilterPill
import com.example.ui.components.SonoraPillBadge
import com.example.ui.legal.CookieConsentModalSheet
import com.example.ui.legal.LegalDocumentSheet
import com.example.ui.legal.LegalDocumentType
import com.example.ui.legal.LegalDocuments
import com.example.ui.legal.LegalOverviewSheet
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.components.SonoraSettingsActionRow
import com.example.ui.components.SonoraSettingsDivider
import com.example.ui.components.SonoraSettingsSwitchRow
import com.example.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onOpenYouTubeLogin: (resetSession: Boolean) -> Unit,
    bottomContentPadding: PaddingValues,
    onShowMessage: (String) -> Unit,
    onOpenAppUpdate: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    onOpenCacheQuality: () -> Unit = {},
    onOpenYouTubeAccount: () -> Unit = {},
    onOpenSignOutConfirm: () -> Unit = {},
    onOpenSecuritySettings: () -> Unit = {},
    onOpenDownloadsQueue: () -> Unit = {},
    onOpenTasteProfile: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    accountViewModel: YouTubeAccountViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val accountUiState by accountViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var pendingEncryptedImportPayload by remember { mutableStateOf<String?>(null) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordConfirmInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var showLegalOverviewSheet by remember { mutableStateOf(false) }
    var showCookieConsentSheet by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var activeLegalDocument by remember { mutableStateOf<LegalDocumentType?>(null) }

    fun notifyRestoreSuccess(summary: com.example.data.repository.BackupRestoreSummary) {
        val parts = buildList {
            if (summary.accountsRestored > 0) add("аккаунт YouTube")
            if (summary.tracksRestored > 0) add("треков: ${summary.tracksRestored}")
            if (summary.playlistsRestored > 0) add("плейлистов: ${summary.playlistsRestored}")
            if (summary.searchQueriesRestored > 0) add("запросов: ${summary.searchQueriesRestored}")
            if (summary.settingsRestored) add("настройки")
            if (summary.playbackRestored) add("очередь")
            if (summary.equalizerRestored) add("эквалайзер")
        }
        val msg = if (parts.isEmpty()) {
            "Резервная копия применена"
        } else {
            "Восстановлено (${parts.joinToString(", ")})"
        }
        onShowMessage(msg)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val exportPwd = pendingExportPassword
        pendingExportPassword = null
        if (uri != null) {
            scope.launch {
                runCatching {
                    val payload = if (!exportPwd.isNullOrBlank()) {
                        viewModel.generateProtectedBackupJson(exportPwd)
                    } else {
                        viewModel.generateBackupJson()
                    }
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri)
                            ?: error("Не удалось открыть файл для записи")
                        stream.use { out ->
                            out.write(payload.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                }.onSuccess {
                    onShowMessage(
                        if (!exportPwd.isNullOrBlank()) {
                            "Зашифрованная резервная копия экспортирована"
                        } else {
                            "Резервная копия экспортирована"
                        }
                    )
                }.onFailure {
                    onShowMessage("Ошибка экспорта: ${it.localizedMessage}")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val payload = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val maxBytes = 10 * 1024 * 1024
                            val buffer = ByteArray(maxBytes + 1)
                            var totalRead = 0
                            while (totalRead < buffer.size) {
                                val count = stream.read(buffer, totalRead, buffer.size - totalRead)
                                if (count <= 0) break
                                totalRead += count
                            }
                            if (totalRead > maxBytes) {
                                throw IllegalArgumentException("Файл слишком большой")
                            }
                            String(buffer, 0, totalRead, Charsets.UTF_8)
                        }
                    }.getOrNull()
                }
                if (payload.isNullOrBlank()) {
                    onShowMessage("Не удалось прочитать файл или он слишком большой")
                } else if (viewModel.isEncryptedBackup(payload)) {
                    passwordInput = ""
                    passwordError = null
                    pendingEncryptedImportPayload = payload
                } else {
                    viewModel.restoreBackupPayload(payload, null) { result ->
                        result.fold(
                            onSuccess = ::notifyRestoreSuccess,
                            onFailure = {
                                onShowMessage("Некорректный файл резервной копии (.json / .sonoraenc)")
                            }
                        )
                    }
                }
            }
        }
    }

    if (showExportPasswordDialog) {
        AlertDialog(
            onDismissRequest = {
                showExportPasswordDialog = false
                passwordInput = ""
                passwordConfirmInput = ""
                passwordError = null
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Пароль для шифрования") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Архив будет зашифрован по стандарту AES-256-GCM. Запомните пароль — без него восстановление невозможно.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            passwordError = null
                        },
                        label = { Text("Пароль (мин. 6 символов)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_export_password_input")
                    )
                    OutlinedTextField(
                        value = passwordConfirmInput,
                        onValueChange = {
                            passwordConfirmInput = it
                            passwordError = null
                        },
                        label = { Text("Подтвердите пароль") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_export_password_confirm_input")
                    )
                    passwordError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            passwordInput.length < 6 -> {
                                passwordError = "Минимум 6 символов"
                            }
                            passwordInput != passwordConfirmInput -> {
                                passwordError = "Пароли не совпадают"
                            }
                            else -> {
                                pendingExportPassword = passwordInput
                                showExportPasswordDialog = false
                                passwordInput = ""
                                passwordConfirmInput = ""
                                passwordError = null
                                exportLauncher.launch("sonora_library_backup.sonoraenc")
                            }
                        }
                    },
                    modifier = Modifier.testTag("backup_export_password_confirm_button")
                ) {
                    Text("Продолжить", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showExportPasswordDialog = false
                        passwordInput = ""
                        passwordConfirmInput = ""
                        passwordError = null
                    }
                ) {
                    Text("Отмена")
                }
            }
        )
    }

    val encryptedPayload = pendingEncryptedImportPayload
    if (encryptedPayload != null) {
        AlertDialog(
            onDismissRequest = {
                pendingEncryptedImportPayload = null
                passwordInput = ""
                passwordError = null
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Расшифровка копии") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Введите пароль, заданный при экспорте зашифрованной резервной копии.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            passwordError = null
                        },
                        label = { Text("Пароль") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_import_password_input")
                    )
                    passwordError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val secret = passwordInput
                        if (secret.isBlank()) {
                            passwordError = "Введите пароль"
                            return@Button
                        }
                        viewModel.restoreBackupPayload(encryptedPayload, secret) { result ->
                            result.fold(
                                onSuccess = { summary ->
                                    pendingEncryptedImportPayload = null
                                    passwordInput = ""
                                    passwordError = null
                                    notifyRestoreSuccess(summary)
                                },
                                onFailure = {
                                    passwordError = "Неверный пароль или файл повреждён"
                                }
                            )
                        }
                    },
                    modifier = Modifier.testTag("backup_import_password_confirm_button")
                ) {
                    Text("Восстановить", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingEncryptedImportPayload = null
                        passwordInput = ""
                        passwordError = null
                    }
                ) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showSleepTimerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepTimerSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Таймер сна",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = uiState.playbackState.sleepTimerRemainingMs?.let { rem ->
                        "Остановка воспроизведения через ${DurationFormatter.formatMillis(rem)}"
                    } ?: "Плавное затухание громкости в последние 5 секунд перед паузой.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.playbackState.sleepTimerRemainingMs != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val remainingMs = uiState.playbackState.sleepTimerRemainingMs
                    val remainingMinutesCeil = remainingMs?.let { ((it + 59_999L) / 60_000L).toInt() }
                    val timerOptions = listOf(0 to "Выкл", 15 to "15 мин", 30 to "30 мин", 45 to "45 мин", 60 to "60 мин")
                    timerOptions.forEach { (mins, label) ->
                        val active = when {
                            mins == 0 -> remainingMs == null
                            remainingMinutesCeil == null -> false
                            else -> mins == timerOptions.filter { it.first > 0 }
                                .minByOrNull { kotlin.math.abs(it.first - remainingMinutesCeil) }?.first &&
                                remainingMinutesCeil <= mins
                        }
                        SonoraFilterPill(
                            label = label,
                            selected = active,
                            onClick = {
                                if (mins == 0) {
                                    viewModel.cancelSleepTimer()
                                    onShowMessage("Таймер сна отменён")
                                } else {
                                    viewModel.startSleepTimer(mins)
                                    onShowMessage("Таймер сна установлен на $mins мин")
                                }
                                showSleepTimerSheet = false
                            }
                        )
                    }
                }
            }
        }
    }

    if (showBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBackupSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Резервная копия",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Сохраняет аккаунт YouTube, избранное, плейлисты, историю, настройки аудио и активную очередь воспроизведения.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    SonoraSettingsActionRow(
                        title = if (uiState.settings.encryptBackupsEnabled) {
                            "Экспортировать зашифрованный архив"
                        } else {
                            "Экспортировать файл JSON"
                        },
                        subtitle = if (uiState.settings.encryptBackupsEnabled) {
                            "Защита AES-256 с паролем перед сохранением"
                        } else {
                            "Выбрать папку и имя архива вручную"
                        },
                        valueText = if (uiState.settings.encryptBackupsEnabled) "AES-256" else "Экспорт",
                        icon = SonoraIcons.FileUpload,
                        iconTint = MaterialTheme.colorScheme.primary,
                        onClick = {
                            showBackupSheet = false
                            if (uiState.settings.encryptBackupsEnabled) {
                                passwordInput = ""
                                passwordConfirmInput = ""
                                passwordError = null
                                showExportPasswordDialog = true
                            } else {
                                pendingExportPassword = null
                                exportLauncher.launch("sonora_library_backup.json")
                            }
                        },
                        modifier = Modifier.testTag("export_backup_button")
                    )
                    SonoraSettingsDivider()
                    SonoraSettingsActionRow(
                        title = "Сохранить в Загрузки/Sonora",
                        subtitle = "Быстрый снимок медиатеки на устройстве",
                        valueText = "Сохранить",
                        icon = SonoraIcons.BookmarkAdd,
                        onClick = {
                            showBackupSheet = false
                            viewModel.saveBackupToDownloadsSnapshot { res ->
                                res.onSuccess { path ->
                                    onShowMessage("Копия сохранена: $path")
                                }.onFailure { err ->
                                    onShowMessage(err.localizedMessage ?: "Не удалось сохранить копию")
                                }
                            }
                        },
                        modifier = Modifier.testTag("save_downloads_backup_button")
                    )
                    SonoraSettingsDivider()
                    SonoraSettingsActionRow(
                        title = "Восстановить из файла",
                        subtitle = "Поддерживаются .json и зашифрованные .sonoraenc",
                        valueText = "Импорт",
                        icon = SonoraIcons.FileDownload,
                        onClick = {
                            showBackupSheet = false
                            importLauncher.launch(arrayOf("application/json", "*/*"))
                        },
                        modifier = Modifier.testTag("import_backup_button")
                    )
                }
            }
        }
    }

    if (showThemeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showThemeSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Оформление интерфейса",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val themeLabel = when (mode) {
                            AppThemeMode.SYSTEM -> "Системная"
                            AppThemeMode.DARK -> "Тёмная (Obsidian)"
                            AppThemeMode.LIGHT -> "Светлая"
                        }
                        SonoraFilterPill(
                            label = themeLabel,
                            selected = uiState.settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) }
                        )
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsSwitchRow(
                            title = "Динамические цвета Material You",
                            subtitle = "Адаптировать акценты под обои Android",
                            icon = SonoraIcons.ColorLens,
                            checked = uiState.settings.dynamicColorEnabled,
                            onCheckedChange = viewModel::setDynamicColorEnabled,
                            testTag = "toggle_dynamic_color"
                        )
                    }
                }
            }
        }
    }

    if (showLegalOverviewSheet) {
        LegalOverviewSheet(
            termsAccepted = uiState.settings.legalTermsAccepted,
            cookieStatus = uiState.settings.cookieConsentStatus,
            onOpenDocument = { docType ->
                showLegalOverviewSheet = false
                activeLegalDocument = docType
            },
            onOpenCookieSettings = {
                showLegalOverviewSheet = false
                showCookieConsentSheet = true
            },
            onDismiss = { showLegalOverviewSheet = false }
        )
    }

    if (showCookieConsentSheet) {
        CookieConsentModalSheet(
            onAccept = {
                viewModel.setCookieConsentStatus(CookieConsentStatus.ACCEPTED)
                showCookieConsentSheet = false
                onShowMessage("Согласие на cookies сохранено: приняты")
            },
            onDecline = {
                viewModel.setCookieConsentStatus(CookieConsentStatus.DECLINED)
                showCookieConsentSheet = false
                onShowMessage("Согласие на cookies сохранено: отклонены")
            },
            onOpenPrivacyPolicy = {
                showCookieConsentSheet = false
                activeLegalDocument = LegalDocumentType.PRIVACY_POLICY
            },
            onDismiss = { showCookieConsentSheet = false }
        )
    }

    activeLegalDocument?.let { docType ->
        LegalDocumentSheet(
            document = LegalDocuments.get(docType),
            onDismiss = { activeLegalDocument = null }
        )
    }

    val activeAccount = accountUiState.activeAccount
    val isSyncing = accountUiState.syncState is AccountSyncState.Syncing
    val qualityShortLabel = when (uiState.settings.audioQuality) {
        AudioQuality.HIGH -> "320 kbps"
        AudioQuality.BALANCED -> "128 kbps"
        AudioQuality.DATA_SAVER -> "64 kbps"
    }
    val eqValueText = if (uiState.equalizerState.isEnabled) {
        uiState.equalizerState.activePresetLabel
    } else {
        "Выкл"
    }
    val timerLabel = uiState.playbackState.sleepTimerRemainingMs?.let {
        DurationFormatter.formatMillis(it)
    } ?: "Выкл"
    val themeShortLabel = when (uiState.settings.themeMode) {
        AppThemeMode.DARK -> "Obsidian"
        AppThemeMode.SYSTEM -> "Системная"
        AppThemeMode.LIGHT -> "Светлая"
    }
    val totalStorageLabel = DurationFormatter.formatBytes(uiState.totalStorageBytes)
    val streamCacheLabel = DurationFormatter.formatBytes(uiState.cacheSizeBytes)
    val backupValueLabel = if (uiState.favoritesCount > 0 || uiState.playlistsCount > 0) {
        "${uiState.favoritesCount} избр. • ${uiState.playlistsCount} пл."
    } else {
        "JSON"
    }
    val lastSyncShort = remember(activeAccount?.lastSyncTimestamp) {
        val ts = activeAccount?.lastSyncTimestamp ?: 0L
        if (ts > 0L) {
            SimpleDateFormat("d MMM, HH:mm", Locale.forLanguageTag("ru")).format(Date(ts))
        } else {
            null
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Настройки",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    modifier = Modifier.clickable { onOpenAppUpdate() }
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium.tabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // БЫСТРОЕ ВОССТАНОВЛЕНИЕ ПРИ ЧИСТОЙ УСТАНОВКЕ
        if (activeAccount == null && uiState.favoritesCount == 0 && uiState.playlistsCount == 0) {
            item {
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    SonoraSettingsActionRow(
                        title = "Есть резервная копия?",
                        subtitle = "Восстановите аккаунт YouTube, плейлисты и настройки в один тап",
                        valueText = "Восстановить",
                        icon = SonoraIcons.FileDownload,
                        iconTint = MaterialTheme.colorScheme.primary,
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.testTag("settings_quick_restore_banner")
                    )
                }
            }
        }

        // АККАУНТ YOUTUBE
        item {
            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenYouTubeAccount() }
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                        .testTag("youtube_account_hub_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.5.dp,
                            if (activeAccount != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        if (activeAccount != null && activeAccount.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = activeAccount.avatarUrl,
                                contentDescription = activeAccount.name,
                                placeholder = painterResource(R.drawable.img_default_cover),
                                error = painterResource(R.drawable.img_default_cover),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = SonoraIcons.AccountCircle,
                                    contentDescription = "YouTube",
                                    tint = if (activeAccount != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = activeAccount?.name?.ifBlank { activeAccount.email } ?: "YouTube Music",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            SonoraPillBadge(
                                text = "YouTube",
                                containerColor = if (activeAccount != null) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (activeAccount != null) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = when {
                                isSyncing -> (accountUiState.syncState as? AccountSyncState.Syncing)?.stage ?: "Синхронизация..."
                                activeAccount != null && accountUiState.autoSyncEnabled -> "Синхронизация активна"
                                activeAccount != null -> activeAccount.email.ifBlank { "Аккаунт подключён" }
                                else -> "Войдите для синхронизации плейлистов"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Switch(
                        checked = accountUiState.autoSyncEnabled,
                        onCheckedChange = accountViewModel::setAutoSyncEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            uncheckedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.testTag("toggle_youtube_autosync")
                    )
                }

                SonoraSettingsDivider()

                SonoraSettingsActionRow(
                    title = "Импорт истории и треков",
                    subtitle = when (val syncState = accountUiState.syncState) {
                        is AccountSyncState.Syncing -> syncState.stage
                        is AccountSyncState.Completed -> "+${syncState.summary.importedLiked} лайков, +${syncState.summary.importedPlaylists} плейлистов"
                        is AccountSyncState.Error -> syncState.message
                        else -> "Синхронизация с серверами YouTube Music"
                    },
                    valueText = when {
                        isSyncing -> "Синхр..."
                        lastSyncShort != null -> lastSyncShort
                        activeAccount != null -> "Обновить"
                        else -> "Открыть"
                    },
                    icon = SonoraIcons.CloudDownload,
                    iconTint = when {
                        isSyncing -> MaterialTheme.colorScheme.primary
                        accountUiState.syncState is AccountSyncState.Error -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    onClick = {
                        if (activeAccount != null) {
                            if (!isSyncing) accountViewModel.syncAndMergeActiveAccount(onShowMessage)
                        } else {
                            onOpenYouTubeAccount()
                        }
                    },
                    modifier = Modifier.testTag("youtube_sync_merge_button")
                )

                val currentSyncState = accountUiState.syncState
                if (currentSyncState is AccountSyncState.Syncing) {
                    LinearProgressIndicator(
                        progress = { currentSyncState.progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }
        }

        // ЗВУК И ВОСПРОИЗВЕДЕНИЕ
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SonoraSectionTitle(title = "ЗВУК И ВОСПРОИЗВЕДЕНИЕ")
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    SonoraSettingsActionRow(
                        title = "Эквалайзер и DSP",
                        subtitle = "LVNOX Studio · 5 полос · $eqValueText",
                        valueText = null,
                        icon = SonoraIcons.Equalizer,
                        iconTint = if (uiState.equalizerState.isEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        onClick = onOpenEqualizer,
                        modifier = Modifier.testTag("open_equalizer_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Качество кэша",
                        subtitle = if (uiState.totalStorageBytes > 0L) {
                            "$qualityShortLabel • $totalStorageLabel"
                        } else {
                            "$qualityShortLabel • Память и офлайн"
                        },
                        valueText = when (uiState.settings.audioQuality) {
                            AudioQuality.HIGH -> "HQ"
                            AudioQuality.BALANCED -> "128k"
                            AudioQuality.DATA_SAVER -> "64k"
                        },
                        icon = SonoraIcons.HighQuality,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onOpenCacheQuality,
                        modifier = Modifier.testTag("open_cache_quality_button")
                    )

                    SonoraSettingsDivider()

                    val remainingMs = uiState.playbackState.sleepTimerRemainingMs
                    val remainingMinutesCeil = remainingMs?.let { ((it + 59_999L) / 60_000L).toInt() }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showSleepTimerSheet = true }
                            .padding(horizontal = 14.dp, vertical = 13.dp)
                            .testTag("open_sleep_timer_button"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (remainingMs != null) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = SonoraIcons.Bedtime,
                                    contentDescription = "Таймер сна",
                                    tint = if (remainingMs != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Таймер сна",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (remainingMs != null) {
                                        "Пауза через $timerLabel"
                                    } else {
                                        "Автоматическая пауза"
                                    },
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                    color = if (remainingMs != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        FlowRow(
                            modifier = Modifier.padding(start = 50.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val quickTimers = listOf(0 to "Выкл", 15 to "15 мин", 30 to "30 мин", 60 to "60 мин")
                            quickTimers.forEach { (mins, label) ->
                                val active = when {
                                    mins == 0 -> remainingMs == null
                                    remainingMinutesCeil == null -> false
                                    else -> mins == quickTimers.filter { it.first > 0 }
                                        .minByOrNull { kotlin.math.abs(it.first - remainingMinutesCeil) }?.first &&
                                        remainingMinutesCeil <= mins
                                }
                                SonoraFilterPill(
                                    label = label,
                                    selected = active,
                                    onClick = {
                                        if (mins == 0) {
                                            viewModel.cancelSleepTimer()
                                            onShowMessage("Таймер сна отменён")
                                        } else {
                                            viewModel.startSleepTimer(mins)
                                            onShowMessage("Таймер сна установлен на $mins мин")
                                        }
                                    }
                                )
                            }
                        }
                    }

                    SonoraSettingsDivider()

                    SonoraSettingsSwitchRow(
                        title = "Плавный переход",
                        subtitle = "Gapless без пауз",
                        icon = SonoraIcons.GraphicEq,
                        checked = uiState.settings.gaplessPlaybackEnabled,
                        onCheckedChange = viewModel::setGaplessPlaybackEnabled,
                        testTag = "toggle_gapless_playback"
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsSwitchRow(
                        title = "Умная очередь",
                        subtitle = "Бесконечный автоподбор треков радио",
                        icon = SonoraIcons.AutoMode,
                        checked = uiState.settings.autoplayEnabled,
                        onCheckedChange = viewModel::setAutoplayEnabled,
                        testTag = "toggle_autoplay"
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsSwitchRow(
                        title = "Пропуск тишины",
                        subtitle = "Сокращать тихие паузы в треках и подкастах",
                        icon = SonoraIcons.Speed,
                        checked = uiState.settings.skipSilenceEnabled,
                        onCheckedChange = viewModel::setSkipSilenceEnabled,
                        testTag = "toggle_skip_silence"
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Очередь загрузок",
                        subtitle = "Статус, повторы и история офлайн-скачиваний",
                        valueText = if (uiState.offlineTracksCount > 0) {
                            DurationFormatter.formatTrackCount(uiState.offlineTracksCount)
                        } else {
                            "Открыть"
                        },
                        icon = SonoraIcons.FileDownload,
                        onClick = onOpenDownloadsQueue,
                        modifier = Modifier.testTag("open_downloads_queue_button")
                    )
                }
            }
        }

        // ОФОРМЛЕНИЕ И ЗАЩИТА
        item {
            val isCheckingUpdate = uiState.updateState is AppUpdateUiState.Checking
            val availableTag = when (val upd = uiState.updateState) {
                is AppUpdateUiState.Available -> upd.info.tagName
                is AppUpdateUiState.ReadyToInstall -> upd.info.tagName
                is AppUpdateUiState.Downloading -> upd.info.tagName
                else -> null
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SonoraSectionTitle(title = "ОФОРМЛЕНИЕ И ЗАЩИТА")
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    SonoraSettingsSwitchRow(
                        title = "Виниловый режим",
                        subtitle = "Кремовый винил и неон",
                        icon = SonoraIcons.Palette,
                        checked = uiState.settings.vinylModeEnabled,
                        onCheckedChange = viewModel::setVinylModeEnabled,
                        testTag = "toggle_vinyl_mode"
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Резервная копия",
                        subtitle = if (uiState.settings.encryptBackupsEnabled) {
                            "Защита AES-256 • $backupValueLabel"
                        } else {
                            "Сохранить или восстановить медиатеку ($backupValueLabel)"
                        },
                        valueText = if (uiState.settings.encryptBackupsEnabled) "AES-256" else "JSON",
                        icon = SonoraIcons.FileUpload,
                        onClick = { showBackupSheet = true },
                        modifier = Modifier.testTag("open_backup_sheet_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Оформление",
                        subtitle = "Тема интерфейса и Material You",
                        valueText = themeShortLabel,
                        icon = SonoraIcons.ColorLens,
                        onClick = { showThemeSheet = true },
                        modifier = Modifier.testTag("open_theme_sheet_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = stringResource(R.string.settings_language),
                        subtitle = "Қазақша, Русский, English",
                        valueText = when (LocaleListCompat.getDefault().get(0)?.language) {
                            "kk" -> "Қазақша"
                            "ru" -> "Русский"
                            else -> "English"
                        },
                        icon = SonoraIcons.Language,
                        onClick = { showLanguageDialog = true },
                        modifier = Modifier.testTag("open_language_dialog_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Безопасность и защита",
                        subtitle = "Шифрование, HTTPS (TLS 1.2+), целостность и приватность",
                        valueText = if (uiState.settings.encryptBackupsEnabled) "TLS • AES" else "TLS 1.2+",
                        icon = SonoraIcons.Shield,
                        iconTint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenSecuritySettings,
                        modifier = Modifier.testTag("open_security_settings_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Профиль вкусов и статистика",
                        subtitle = "Любимые настроения, темп и авторекомендации",
                        valueText = "Открыть",
                        icon = SonoraIcons.GraphicEq,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenTasteProfile,
                        modifier = Modifier.testTag("open_taste_profile_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Версия приложения",
                        subtitle = when {
                            isCheckingUpdate -> "Проверка обновлений Sonora..."
                            availableTag != null -> "Доступна новая версия $availableTag"
                            else -> "Обновления и список изменений Sonora"
                        },
                        valueText = if (availableTag != null) "Доступно $availableTag" else "v${BuildConfig.VERSION_NAME}",
                        icon = Icons.Rounded.Refresh,
                        iconTint = if (availableTag != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        onClick = onOpenAppUpdate,
                        modifier = Modifier.testTag("open_app_update_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Очистить потоковый кэш",
                        subtitle = "Временный буфер воспроизведения (офлайн-треки сохранятся)",
                        valueText = streamCacheLabel,
                        icon = SonoraIcons.CleaningServices,
                        onClick = {
                            viewModel.clearCache { onShowMessage("Потоковый кэш очищен") }
                        },
                        modifier = Modifier.testTag("clear_cache_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Правовая информация",
                        subtitle = "Условия, политика конфиденциальности и оферта",
                        valueText = if (uiState.settings.legalTermsAccepted) "Принято" else "Открыть",
                        icon = SonoraIcons.Shield,
                        onClick = { showLegalOverviewSheet = true },
                        modifier = Modifier.testTag("open_legal_overview_button")
                    )

                    SonoraSettingsDivider()

                    SonoraSettingsActionRow(
                        title = "Настройки cookies",
                        subtitle = "Управление согласием на функциональные cookies",
                        valueText = when (uiState.settings.cookieConsentStatus) {
                            CookieConsentStatus.ACCEPTED -> "Приняты"
                            CookieConsentStatus.DECLINED -> "Отклонены"
                            CookieConsentStatus.UNDECIDED -> "Не выбрано"
                        },
                        icon = SonoraIcons.Lock,
                        onClick = { showCookieConsentSheet = true },
                        modifier = Modifier.testTag("open_cookie_consent_button")
                    )
                }
            }
        }
    }

    if (showLanguageDialog) {
        val activity = context.findActivity()
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.language_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("kk" to "Қазақша", "ru" to "Русский", "en" to "English").forEach { (code, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    showLanguageDialog = false
                                    AppCompatDelegate.setApplicationLocales(
                                        LocaleListCompat.forLanguageTags(code)
                                    )
                                    activity?.recreate()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(
                                selected = LocaleListCompat.getDefault().get(0)?.language == code,
                                onClick = {
                                    showLanguageDialog = false
                                    AppCompatDelegate.setApplicationLocales(
                                        LocaleListCompat.forLanguageTags(code)
                                    )
                                    activity?.recreate()
                                }
                            )
                            Text(text = label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun EqualizerSheetContent(
    state: EqualizerState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onBandChange: (Int, Short) -> Unit,
    onBassBoostChange: (Int) -> Unit = {},
    onVirtualizerChange: (Boolean) -> Unit = {},
    onReset: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Эквалайзер",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            if (onReset != null) {
                TextButton(onClick = onReset) {
                    Text("Сброс", color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        EqualizerControlsCardAndSliders(
            state = state,
            onToggleEnabled = onToggleEnabled,
            onSelectPreset = onSelectPreset,
            onBassBoostChange = onBassBoostChange,
            onVirtualizerChange = onVirtualizerChange,
            onBandChange = onBandChange
        )
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
