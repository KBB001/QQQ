package com.example

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.NetworkMonitor
import com.example.data.remote.AppUpdateRepository
import com.example.data.remote.UpdateCheckOutcome
import com.example.domain.model.AppSettings
import com.example.domain.model.AppThemeMode
import com.example.domain.model.CookieConsentStatus
import com.example.domain.repository.SettingsRepository
import com.example.ui.legal.LegalConsentStartupFlow
import com.example.ui.navigation.SonoraNavHost
import com.example.ui.theme.SonoraTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PendingSearchRequest(
    val query: String,
    val autoPlayTopResult: Boolean = false
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var appUpdateRepository: AppUpdateRepository

    @Inject
    lateinit var networkMonitor: NetworkMonitor

    private val pendingSearchRequestFlow = MutableStateFlow<PendingSearchRequest?>(null)
    private var lastHandledIntentSignature: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastHandledIntentSignature = savedInstanceState?.getString(KEY_LAST_INTENT_SIG)
        handleIncomingIntent(intent)
        setContent {
            val loadedSettings by settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = null
            )
            val appSettings = loadedSettings ?: AppSettings()
            val pendingSearchRequest by pendingSearchRequestFlow.collectAsStateWithLifecycle()
            var startupAvailableVersion by remember { mutableStateOf<String?>(null) }
            var showNotificationRationale by remember { mutableStateOf(false) }
            val coroutineScope = rememberCoroutineScope()
            val legalConsentComplete = loadedSettings != null &&
                appSettings.legalTermsAccepted &&
                appSettings.cookieConsentStatus != CookieConsentStatus.UNDECIDED

            val isDark = when (appSettings.themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            LaunchedEffect(appSettings.screenSecurityEnabled) {
                if (appSettings.screenSecurityEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            SonoraTheme(
                themeMode = appSettings.themeMode,
                dynamicColor = appSettings.dynamicColorEnabled
            ) {
                val context = LocalContext.current
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = { }
                )

                LaunchedEffect(legalConsentComplete) {
                    if (!legalConsentComplete) return@LaunchedEffect
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        val prefs = context.getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                        val alreadyAsked = prefs.getBoolean(KEY_NOTIF_RATIONALE_SHOWN, false)
                        if (!granted && !alreadyAsked) {
                            showNotificationRationale = true
                        }
                    }

                    runCatching {
                        if (appUpdateRepository.isUpdateSourceConfigured()) {
                            val persisted = settingsRepository.settings.first()
                            val now = System.currentTimeMillis()
                            val due = persisted.autoCheckUpdatesEnabled &&
                                networkMonitor.isOnline.value &&
                                (now - persisted.lastUpdateCheckAtMs >= AUTO_UPDATE_INTERVAL_MS)
                            if (due) {
                                settingsRepository.setLastUpdateCheckAtMs(now)
                                val outcome = appUpdateRepository.checkForUpdate()
                                if (outcome is UpdateCheckOutcome.UpdateAvailable) {
                                    startupAvailableVersion = outcome.info.tagName
                                }
                            }
                        }
                    }
                }

                if (showNotificationRationale && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    AlertDialog(
                        onDismissRequest = {
                            context.getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                                .edit()
                                .putBoolean(KEY_NOTIF_RATIONALE_SHOWN, true)
                                .apply()
                            showNotificationRationale = false
                        },
                        title = { Text("Уведомления плеера и загрузок") },
                        text = { Text(stringResource(R.string.notification_permission_rationale)) },
                        confirmButton = {
                            Button(
                                onClick = {
                                    context.getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                                        .edit()
                                        .putBoolean(KEY_NOTIF_RATIONALE_SHOWN, true)
                                        .apply()
                                    showNotificationRationale = false
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                modifier = Modifier.testTag("notification_rationale_confirm")
                            ) {
                                Text("Разрешить")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    context.getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                                        .edit()
                                        .putBoolean(KEY_NOTIF_RATIONALE_SHOWN, true)
                                        .apply()
                                    showNotificationRationale = false
                                },
                                modifier = Modifier.testTag("notification_rationale_dismiss")
                            ) {
                                Text("Позже")
                            }
                        },
                        modifier = Modifier.testTag("notification_rationale_dialog")
                    )
                }

                SonoraNavHost(
                    pendingSearchQuery = pendingSearchRequest?.query,
                    pendingSearchAutoPlay = pendingSearchRequest?.autoPlayTopResult == true,
                    onConsumePendingSearchQuery = { pendingSearchRequestFlow.value = null },
                    startupUpdateTag = startupAvailableVersion,
                    onConsumeStartupUpdate = { startupAvailableVersion = null }
                )

                val readySettings = loadedSettings
                if (readySettings != null &&
                    (!readySettings.legalTermsAccepted || readySettings.cookieConsentStatus == CookieConsentStatus.UNDECIDED)
                ) {
                    LegalConsentStartupFlow(
                        settings = readySettings,
                        onAcceptLegalTerms = {
                            coroutineScope.launch {
                                settingsRepository.setLegalTermsAccepted(true)
                            }
                        },
                        onCookieDecision = { status ->
                            coroutineScope.launch {
                                settingsRepository.setCookieConsentStatus(status)
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_LAST_INTENT_SIG, lastHandledIntentSignature)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action.orEmpty()
        val isVoicePlayAction = action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ||
            action == "android.media.action.MEDIA_PLAY_FROM_SEARCH"

        val rawQuery = intent.getStringExtra(SearchManager.QUERY)
            ?: intent.getStringExtra(MediaStore.EXTRA_MEDIA_TITLE)
            ?: intent.getStringExtra(MediaStore.EXTRA_MEDIA_ARTIST)
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.dataString

        val extractedUrl = rawQuery?.let { text ->
            YOUTUBE_URL_REGEX.find(text)?.value
        }

        val finalQuery = (extractedUrl ?: rawQuery)?.trim().orEmpty()
        if (finalQuery.isNotEmpty()) {
            val signature = "$action|$finalQuery"
            if (signature == lastHandledIntentSignature) return
            lastHandledIntentSignature = signature
            val autoPlaySingleUrl = extractedUrl != null && !finalQuery.contains("list=", ignoreCase = true)
            pendingSearchRequestFlow.value = PendingSearchRequest(
                query = finalQuery,
                autoPlayTopResult = isVoicePlayAction || autoPlaySingleUrl
            )
        }
    }

    private companion object {
        const val AUTO_UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
        const val PREFS_UI = "sonora_ui_prefs"
        const val KEY_NOTIF_RATIONALE_SHOWN = "notif_rationale_shown"
        const val KEY_LAST_INTENT_SIG = "last_handled_intent_sig"
        val YOUTUBE_URL_REGEX = Regex(
            "https?://(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be)/\\S+",
            RegexOption.IGNORE_CASE
        )
    }
}
