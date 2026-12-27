package com.example.domain.repository

import com.example.domain.model.AppSettings
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AudioQuality
import com.example.domain.model.CookieConsentStatus
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setAudioQuality(quality: AudioQuality)
    suspend fun setThemeMode(themeMode: AppThemeMode)
    suspend fun setDynamicColorEnabled(enabled: Boolean)
    suspend fun setVinylModeEnabled(enabled: Boolean)
    suspend fun setSkipSilenceEnabled(enabled: Boolean)
    suspend fun setAutoplayEnabled(enabled: Boolean)
    suspend fun setGaplessPlaybackEnabled(enabled: Boolean)
    suspend fun setAutoDownloadFavoritesWifi(enabled: Boolean)
    suspend fun setScreenSecurityEnabled(enabled: Boolean)
    suspend fun setEncryptBackupsEnabled(enabled: Boolean)
    suspend fun setAutoCheckUpdatesEnabled(enabled: Boolean)
    suspend fun setLastUpdateCheckAtMs(timestampMs: Long)
    suspend fun setLegalTermsAccepted(accepted: Boolean, timestampMs: Long = System.currentTimeMillis())
    suspend fun setCookieConsentStatus(status: CookieConsentStatus, timestampMs: Long = System.currentTimeMillis())
}
