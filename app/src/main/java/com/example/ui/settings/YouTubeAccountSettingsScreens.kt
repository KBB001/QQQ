package com.example.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.DurationFormatter
import com.example.domain.model.AccountSyncState
import com.example.ui.account.YouTubeAccountViewModel
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.components.SonoraSettingsActionRow
import com.example.ui.components.SonoraSettingsDivider
import com.example.ui.components.SonoraSettingsSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YouTubeAccountScreen(
    onBack: () -> Unit,
    onOpenLogin: (resetSession: Boolean) -> Unit,
    onOpenSignOutConfirm: () -> Unit,
    onShowMessage: (String) -> Unit,
    accountViewModel: YouTubeAccountViewModel = hiltViewModel()
) {
    val uiState by accountViewModel.uiState.collectAsStateWithLifecycle()
    val active = uiState.activeAccount
    val isSyncing = uiState.syncState is AccountSyncState.Syncing
    var showCookieDialog by remember { mutableStateOf(false) }

    if (showCookieDialog) {
        var cookieInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!uiState.isSigningIn) showCookieDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Вход через Cookie YouTube") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Вставьте Cookie с music.youtube.com (SAPISID и SID).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = cookieInput,
                        onValueChange = { cookieInput = it },
                        label = { Text("Cookie / cookies.txt") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        accountViewModel.signInWithSession(
                            cookieHeader = cookieInput,
                            onSuccess = { acc ->
                                showCookieDialog = false
                                onShowMessage("Подключён аккаунт: ${acc.name}")
                            },
                            onError = onShowMessage
                        )
                    },
                    enabled = cookieInput.isNotBlank() && !uiState.isSigningIn,
                    shape = CircleShape
                ) {
                    Text("Подключить", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCookieDialog = false }, enabled = !uiState.isSigningIn) {
                    Text("Отмена")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Аккаунт YouTube Music",
            onBack = onBack,
            backTestTag = "yt_account_screen_back_button"
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!uiState.sessionExpiredMessage.isNullOrBlank()) {
                item {
                    SonoraCard(
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("yt_session_expired_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Сессия YouTube устарела",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = uiState.sessionExpiredMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { onOpenLogin(true) },
                                shape = CircleShape,
                                modifier = Modifier.testTag("yt_session_relogin_button")
                            ) {
                                Text("Войти заново", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (active == null) {
                item {
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = SonoraIcons.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            Text(
                                text = "Войдите в YouTube Music",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Импортируйте любимые треки, плейлисты и историю прослушиваний с автоматической двусторонней синхронизацией.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { onOpenLogin(false) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("yt_account_signin_button")
                            ) {
                                Text("Войти в аккаунт YouTube", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { showCookieDialog = true },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("yt_account_cookie_signin_button")
                            ) {
                                Text("Войти через Cookie браузера")
                            }
                        }
                    }
                }
            } else {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(76.dp)
                                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                if (active.avatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = active.avatarUrl,
                                        contentDescription = active.name,
                                        placeholder = painterResource(R.drawable.img_default_cover),
                                        error = painterResource(R.drawable.img_default_cover),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = SonoraIcons.AccountCircle,
                                            contentDescription = active.name,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(38.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = active.email.ifBlank { active.name },
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            val secondaryLine = if (active.email.isNotBlank()) active.name else active.handle
                            if (secondaryLine.isNotBlank()) {
                                Text(
                                    text = secondaryLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val syncText = remember(active.lastSyncTimestamp, uiState.isOnline) {
                                when {
                                    !uiState.isOnline -> "Офлайн • Ожидание сети"
                                    active.lastSyncTimestamp > 0L -> {
                                        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault())
                                        "Синхронизировано • ${fmt.format(Date(active.lastSyncTimestamp))}"
                                    }
                                    else -> "Готов к синхронизации"
                                }
                            }
                            Text(
                                text = syncText,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (uiState.isOnline) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        Button(
                            onClick = { accountViewModel.syncAndMergeActiveAccount(onShowMessage) },
                            enabled = !isSyncing,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("yt_account_sync_pill_button")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Синхронизация...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(
                                    imageVector = SonoraIcons.Sync,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Синхронизировать", fontWeight = FontWeight.Bold)
                            }
                        }

                        when (val s = uiState.syncState) {
                            is AccountSyncState.Syncing -> {
                                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LinearProgressIndicator(
                                            progress = { s.progress.coerceIn(0.05f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                        Text(
                                            text = s.stage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            is AccountSyncState.Completed -> {
                                SonoraCard(
                                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Импортировано: +${s.summary.importedLiked} избр., +${s.summary.importedPlaylists} пл., +${s.summary.importedHistory} ист.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = accountViewModel::clearSyncState,
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Скрыть",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            is AccountSyncState.Error -> {
                                SonoraCard(
                                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = s.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { accountViewModel.syncAndMergeActiveAccount(onShowMessage) }
                                        ) {
                                            Text("Повторить")
                                        }
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }

                item {
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AccountStatColumn(
                                value = uiState.favoriteCount.toString(),
                                label = "Избранное",
                                modifier = Modifier.weight(1f)
                            )
                            AccountStatColumn(
                                value = uiState.playlistCount.toString(),
                                label = "Плейлисты",
                                modifier = Modifier.weight(1f)
                            )
                            AccountStatColumn(
                                value = uiState.historyCount.toString(),
                                label = "История",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (uiState.accounts.size > 1) {
                    item {
                        SonoraCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Профили (${uiState.accounts.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    uiState.accounts.forEach { acc ->
                                        val selected = acc.id == active.id
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                if (!selected) accountViewModel.switchActiveAccount(acc.id, onShowMessage)
                                            },
                                            shape = CircleShape,
                                            label = { Text(acc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            trailingIcon = if (!selected) {
                                                {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .minimumInteractiveComponentSize()
                                                            .clickable { accountViewModel.removeAccount(acc.id, onShowMessage) }
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Close,
                                                            contentDescription = "Удалить",
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            } else null,
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                                selectedLabelColor = MaterialTheme.colorScheme.background,
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                labelColor = MaterialTheme.colorScheme.onSurface
                                            ),
                                            border = null
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { accountViewModel.unifyAllAccountsIntoActive(onShowMessage) },
                                    enabled = !isSyncing,
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(SonoraIcons.MergeType, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Объединить все аккаунты")
                                }
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SonoraSectionTitle(title = "НАСТРОЙКИ СИНХРОНИЗАЦИИ")
                        SonoraCard(modifier = Modifier.fillMaxWidth()) {
                            SonoraSettingsSwitchRow(
                                title = "Автосинхронизация плейлистов",
                                subtitle = "Обновлять треки и лайки при каждом запуске",
                                icon = SonoraIcons.Sync,
                                checked = uiState.autoSyncEnabled,
                                onCheckedChange = accountViewModel::setAutoSyncEnabled,
                                testTag = "yt_account_autosync_switch"
                            )
                            SonoraSettingsDivider()
                            SonoraSettingsActionRow(
                                title = "Импорт из YouTube Music",
                                subtitle = "Перенести историю и сохранённые плейлисты",
                                valueText = if (isSyncing) "Идёт..." else "Обновить",
                                icon = SonoraIcons.CloudDownload,
                                onClick = {
                                    if (!isSyncing) accountViewModel.syncAndMergeActiveAccount(onShowMessage)
                                }
                            )
                            SonoraSettingsDivider()
                            SonoraSettingsActionRow(
                                title = "Добавить ещё аккаунт",
                                subtitle = "Войти во второй профиль через браузер",
                                icon = Icons.Rounded.Add,
                                onClick = { if (!isSyncing) onOpenLogin(true) }
                            )
                            SonoraSettingsDivider()
                            SonoraSettingsActionRow(
                                title = "Обновить сессию по Cookie",
                                subtitle = "Импортировать SAPISID/SID вручную",
                                icon = SonoraIcons.Key,
                                onClick = { if (!isSyncing) showCookieDialog = true }
                            )
                            SonoraSettingsDivider()
                            SonoraSettingsActionRow(
                                title = "Отвязать аккаунт",
                                subtitle = "Выйти из учётной записи и очистить кэш",
                                icon = SonoraIcons.Logout,
                                iconTint = MaterialTheme.colorScheme.error,
                                onClick = onOpenSignOutConfirm,
                                modifier = Modifier.testTag("yt_account_unlink_button")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountStatColumn(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
fun YouTubeSignOutConfirmScreen(
    onBack: () -> Unit,
    onCompleted: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var unlinkAccount by remember { mutableStateOf(true) }
    var clearCache by remember { mutableStateOf(false) }
    var savePlaylistsJson by remember { mutableStateOf(true) }
    var isProcessing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    val manualJsonExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = viewModel.generateBackupJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } ?: error("Не удалось открыть файл")
                    }
                }.onSuccess {
                    onCompleted("Резервная копия JSON сохранена")
                }.onFailure { err ->
                    onCompleted("Ошибка экспорта: ${err.localizedMessage}")
                }
            }
        }
    }

    val cacheMb = DurationFormatter.formatBytes(uiState.cacheSizeBytes)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Подтверждение выхода",
            onBack = onBack,
            backTestTag = "sign_out_confirm_back_button"
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                SonoraSettingsSwitchRow(
                    title = "Отвязать аккаунт",
                    subtitle = "Сбросить подключение к YouTube Music",
                    icon = SonoraIcons.Logout,
                    checked = unlinkAccount,
                    onCheckedChange = { unlinkAccount = it },
                    iconTint = MaterialTheme.colorScheme.error,
                    testTag = "sign_out_option_unlink"
                )
                SonoraSettingsDivider()
                SonoraSettingsSwitchRow(
                    title = "Очистить локальный кэш",
                    subtitle = "Удалить загруженные потоки ($cacheMb)",
                    icon = SonoraIcons.CleaningServices,
                    checked = clearCache,
                    onCheckedChange = { clearCache = it },
                    testTag = "sign_out_option_clear_cache"
                )
                SonoraSettingsDivider()
                SonoraSettingsSwitchRow(
                    title = "Сохранить плейлисты в JSON",
                    subtitle = "Экспортировать медиатеку в Downloads/Sonora",
                    icon = SonoraIcons.FileUpload,
                    checked = savePlaylistsJson,
                    onCheckedChange = { savePlaylistsJson = it },
                    testTag = "sign_out_option_backup_json"
                )
                SonoraSettingsDivider()
                SonoraSettingsActionRow(
                    title = "Выбрать папку для JSON вручную",
                    subtitle = "Сохранить резервную копию в произвольное место",
                    valueText = "JSON",
                    icon = SonoraIcons.BookmarkAdd,
                    onClick = {
                        manualJsonExportLauncher.launch("sonora_library_backup.json")
                    },
                    modifier = Modifier.testTag("sign_out_manual_json_export")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onBack,
                    enabled = !isProcessing,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("sign_out_cancel_button")
                ) {
                    Text("Отмена", fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = {
                        if (isProcessing) return@Button
                        isProcessing = true
                        viewModel.executeSignOutWithOptions(
                            unlinkAccount = unlinkAccount,
                            clearCache = clearCache,
                            saveBackupToDownloads = savePlaylistsJson
                        ) { message ->
                            isProcessing = false
                            onCompleted(message)
                        }
                    },
                    enabled = !isProcessing && (unlinkAccount || clearCache || savePlaylistsJson),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (unlinkAccount) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        contentColor = if (unlinkAccount) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("sign_out_confirm_button")
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = if (unlinkAccount) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("Подтвердить", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
