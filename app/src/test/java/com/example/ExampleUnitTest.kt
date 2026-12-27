package com.example

import com.example.core.common.DurationFormatter
import com.example.core.common.FriendlyErrorMapper
import com.example.core.common.SemverComparator
import com.example.data.remote.LyricsRepository
import com.example.data.remote.YouTubeMusicAccountApi
import com.example.data.remote.YouTubeRepositoryImpl
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class ExampleUnitTest {
    @Test
    fun durationFormatter_formatsMinutesAndHours() {
        assertEquals("0:00", DurationFormatter.formatSeconds(0))
        assertEquals("3:45", DurationFormatter.formatSeconds(225))
        assertEquals("1:02:05", DurationFormatter.formatSeconds(3725))
    }

    @Test
    fun semverComparator_comparesTagsAccurately() {
        assertTrue(SemverComparator.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(SemverComparator.isNewerVersion("v1.0.10", "1.0.2"))
        assertTrue(SemverComparator.isNewerVersion("2.0", "1.9.9"))
        assertTrue(SemverComparator.isNewerVersion("v1.2.0", "v1.2.0-beta.1"))
        assertFalse(SemverComparator.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(SemverComparator.isNewerVersion("v1.0", "1.0.0"))
        assertFalse(SemverComparator.isNewerVersion("v0.9.9", "1.0.0"))
        assertFalse(SemverComparator.isNewerVersion("invalid-tag", "1.0.0"))
    }

    @Test
    fun youtubeRepository_handlesEmptyInputGracefully() = runTest {
        val repo = YouTubeRepositoryImpl(OkHttpClient())
        val searchResult = repo.searchTracks("   ")
        assertTrue(searchResult.isSuccess)
        assertEquals(emptyList<Any>(), searchResult.getOrThrow())

        val streamResult = repo.getAudioStreamUrl("   ")
        assertTrue(streamResult.isFailure)

        val playlistResult = repo.getPlaylistTracks("")
        assertTrue(playlistResult.isFailure)
    }

    @Test
    fun youtubeAccountApi_validatesCookiesAndBuildsSapisidHash() {
        val validCookies = "SID=abc123; SAPISID=xyz789/hash; HSID=def456"
        assertTrue(YouTubeMusicAccountApi.hasAuthCookies(validCookies))
        assertEquals("xyz789/hash", YouTubeMusicAccountApi.extractSapisid(validCookies))

        val authHeader = YouTubeMusicAccountApi.buildSapisidHashHeader(
            sapisid = "xyz789/hash",
            origin = YouTubeMusicAccountApi.YOUTUBE_MUSIC_ORIGIN,
            timestampSeconds = 1700000000L
        )
        assertTrue(authHeader.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals(40, authHeader.substringAfter('_').length)

        val netscapeCookies = """
            # Netscape HTTP Cookie File
            .youtube.com	TRUE	/	TRUE	1800000000	__Secure-3PAPISID	sapi_val
            .youtube.com	TRUE	/	TRUE	1800000000	__Secure-3PSID	sid_val
        """.trimIndent()
        val normalized = YouTubeMusicAccountApi.normalizeCookieHeader(netscapeCookies)
        assertTrue(YouTubeMusicAccountApi.hasAuthCookies(normalized))
        assertEquals("sapi_val", YouTubeMusicAccountApi.extractSapisid(normalized))
        assertFalse(YouTubeMusicAccountApi.hasAuthCookies("VISITOR_INFO1_LIVE=only_guest"))

        // Personal account DATASYNC_ID ("112233||") must NOT produce a delegated Brand Page ID
        org.junit.Assert.assertNull(YouTubeMusicAccountApi.extractDelegatedBrandPageId("112233445566||"))
        org.junit.Assert.assertNull(YouTubeMusicAccountApi.extractDelegatedBrandPageId("112233445566||112233445566"))
        assertEquals("1099887766", YouTubeMusicAccountApi.extractDelegatedBrandPageId("1099887766||112233445566"))

        val multiAuth = YouTubeMusicAccountApi.buildSapisidAuthorizationHeader(
            cookieHeader = "SAPISID=a; __Secure-1PAPISID=b; __Secure-3PAPISID=c; SID=s",
            timestampSeconds = 1700000000L
        ).orEmpty()
        assertTrue(multiAuth.contains("SAPISIDHASH 1700000000_"))
        assertTrue(multiAuth.contains("SAPISID1PHASH 1700000000_"))
        assertTrue(multiAuth.contains("SAPISID3PHASH 1700000000_"))
    }

    @Test
    fun friendlyErrorMapper_mapsNetworkAndPreservesRussianErrors() {
        val fallback = "Резервное сообщение"
        assertTrue(
            FriendlyErrorMapper.map(UnknownHostException("Unable to resolve host"), fallback)
                .contains("Нет подключения к интернету")
        )
        assertTrue(
            FriendlyErrorMapper.map(SocketTimeoutException("timeout"), fallback)
                .contains("Сервер долго не отвечает")
        )
        assertTrue(
            FriendlyErrorMapper.map(SSLException("handshake"), fallback)
                .contains("SSL")
        )
        assertTrue(
            FriendlyErrorMapper.map(IllegalStateException("HTTP 403 Forbidden"), fallback)
                .contains("Доступ к потоку")
        )
        assertTrue(
            FriendlyErrorMapper.map(IllegalStateException("HTTP 429"), fallback)
                .contains("Слишком много запросов")
        )
        assertEquals(
            "Трек временно недоступен",
            FriendlyErrorMapper.map(IllegalStateException("Трек временно недоступен"), fallback)
        )
        assertEquals(
            fallback,
            FriendlyErrorMapper.map(NullPointerException("java.lang.NullPointerException"), fallback)
        )
    }

    @Test
    fun lyricsRepository_parsesMultiTimestampLrcAndHandlesBlankTitle() = runTest {
        val repo = LyricsRepository(OkHttpClient())
        val lrc = """
            [ti:Test Song]
            [00:12.00][00:45.5]Chorus line
            [00:20.123]Verse line
            [00:30.00]
        """.trimIndent()

        val lines = repo.parseLrcLines(lrc)
        assertEquals(3, lines.size)
        assertEquals(12_000L, lines[0].timeMs)
        assertEquals("Chorus line", lines[0].text)
        assertEquals(20_123L, lines[1].timeMs)
        assertEquals("Verse line", lines[1].text)
        assertEquals(45_500L, lines[2].timeMs)
        assertEquals("Chorus line", lines[2].text)

        val blankResult = repo.fetchLyrics("   ", "Artist", 180L)
        assertTrue(blankResult.isFailure)
        assertEquals("Текст песни не найден", blankResult.exceptionOrNull()?.message)
    }

    @Test
    fun trackMoodProfiler_classifiesMoodsTempoAndComputesSimilarity() {
        val profiler = com.example.domain.recommendation.TrackMoodProfiler()
        val phonk = com.example.domain.model.Track(
            id = "p1",
            title = "Midnight Drift Phonk Gym",
            artist = "FastArtist",
            durationSeconds = 140,
            thumbnailUrl = ""
        )
        val lofi1 = com.example.domain.model.Track(
            id = "l1",
            title = "Rainy Window Lofi Beats to Study",
            artist = "ChillArtist - Topic",
            durationSeconds = 190,
            thumbnailUrl = ""
        )
        val lofi2 = com.example.domain.model.Track(
            id = "l2",
            title = "Warm Coffee Chillhop Instrumental",
            artist = "OtherChill",
            durationSeconds = 210,
            thumbnailUrl = ""
        )

        val phonkProfile = profiler.profile(phonk)
        val lofi1Profile = profiler.profile(lofi1)
        val lofi2Profile = profiler.profile(lofi2)

        assertEquals(com.example.domain.model.MoodCategory.WORKOUT_DRIVE, phonkProfile.mood)
        assertEquals(com.example.domain.model.TempoTier.HIGH_ENERGY, phonkProfile.tempo)
        assertEquals(com.example.domain.model.MoodCategory.CHILL_FOCUS, lofi1Profile.mood)
        assertEquals("chillartist", lofi1Profile.normalizedArtist)

        val sameMoodSim = profiler.similarityScore(lofi1Profile, lofi2Profile)
        val crossMoodSim = profiler.similarityScore(lofi1Profile, phonkProfile)
        assertTrue("Expected chill tracks similarity ($sameMoodSim) > cross mood ($crossMoodSim)", sameMoodSim > crossMoodSim)

        val contrasting = profiler.contrastingMoodsFor(com.example.domain.model.MoodCategory.WORKOUT_DRIVE)
        assertTrue(com.example.domain.model.MoodCategory.CHILL_FOCUS in contrasting)
        assertFalse(com.example.domain.model.MoodCategory.WORKOUT_DRIVE in contrasting)
    }

    @Test
    fun equalizerState_activePresetLabelAndBackupSerializationWork() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        val eqCustom = com.example.playback.EqualizerState(
            selectedPresetIndex = 1,
            customBandsApplied = true
        )
        assertEquals("Пользовательский", eqCustom.activePresetLabel)

        val eqPreset = com.example.playback.EqualizerState(
            selectedPresetIndex = 1,
            customBandsApplied = false
        )
        assertEquals("Bass Boost", eqPreset.activePresetLabel)

        val legacyEqJson = """{"isEnabled":true,"selectedPresetIndex":2,"bandLevels":[100,200,0,-100,150],"customBandsApplied":true}"""
        val decodedLegacyEq = json.decodeFromString<com.example.domain.model.PersistedEqualizerState>(legacyEqJson)
        assertTrue(decodedLegacyEq.isEnabled)
        assertEquals(0, decodedLegacyEq.bassBoostStrength)
        assertFalse(decodedLegacyEq.virtualizerEnabled)
        assertEquals(600, decodedLegacyEq.virtualizerStrength)

        val modernEq = com.example.domain.model.PersistedEqualizerState(
            isEnabled = true,
            selectedPresetIndex = 1,
            bandLevels = listOf(650, 450, 100, 0, 150),
            customBandsApplied = false,
            bassBoostStrength = 750,
            virtualizerEnabled = true,
            virtualizerStrength = 800
        )
        val roundTrippedEq = json.decodeFromString<com.example.domain.model.PersistedEqualizerState>(
            json.encodeToString(com.example.domain.model.PersistedEqualizerState.serializer(), modernEq)
        )
        assertEquals(modernEq, roundTrippedEq)

        val backup = com.example.domain.model.LibraryBackup(
            settings = com.example.domain.model.BackupSettings(
                audioQuality = com.example.domain.model.AudioQuality.HIGH,
                gaplessPlaybackEnabled = false,
                autoDownloadFavoritesWifi = true
            ),
            equalizer = modernEq
        )
        val decodedBackup = json.decodeFromString<com.example.domain.model.LibraryBackup>(
            json.encodeToString(com.example.domain.model.LibraryBackup.serializer(), backup)
        )
        assertTrue(decodedBackup.settings?.autoDownloadFavoritesWifi == true)
        assertFalse(decodedBackup.settings?.gaplessPlaybackEnabled == true)
        assertEquals(750, decodedBackup.equalizer?.bassBoostStrength)
        assertTrue(decodedBackup.equalizer?.virtualizerEnabled == true)

        val legacyBackupJson = """{"version":1,"settings":{"audioQuality":"BALANCED","autoplayEnabled":false}}"""
        val decodedLegacyBackup = json.decodeFromString<com.example.domain.model.LibraryBackup>(legacyBackupJson)
        assertTrue(decodedLegacyBackup.settings?.gaplessPlaybackEnabled == true)
        assertFalse(decodedLegacyBackup.settings?.autoplayEnabled == true)
    }

    @Test
    fun appSettings_defaultsIncludeGaplessPlaybackEnabled() {
        val defaults = com.example.domain.model.AppSettings()
        assertTrue(defaults.gaplessPlaybackEnabled)
        assertTrue(defaults.vinylModeEnabled)
    }

    @Test
    fun durationFormatter_formatsTrackCountWithRussianPlurals() {
        assertEquals("0 треков", DurationFormatter.formatTrackCount(0))
        assertEquals("1 трек", DurationFormatter.formatTrackCount(1))
        assertEquals("2 трека", DurationFormatter.formatTrackCount(2))
        assertEquals("4 трека", DurationFormatter.formatTrackCount(4))
        assertEquals("5 треков", DurationFormatter.formatTrackCount(5))
        assertEquals("11 треков", DurationFormatter.formatTrackCount(11))
        assertEquals("14 треков", DurationFormatter.formatTrackCount(14))
        assertEquals("21 трек", DurationFormatter.formatTrackCount(21))
        assertEquals("22 трека", DurationFormatter.formatTrackCount(22))
        assertEquals("105 треков", DurationFormatter.formatTrackCount(105))
    }

    @Test
    fun homeUiState_startsWithPersonalizedForYouMood() {
        assertEquals(
            com.example.ui.home.HomeUiState.MOOD_FOR_YOU,
            com.example.ui.home.HomeUiState.MOOD_CHIPS.first()
        )
        assertTrue(
            com.example.ui.home.HomeUiState.toSearchQuery("Lo-Fi биты").isNotBlank()
        )
    }

    @Test
    fun durationFormatter_formatsBytesAccurately() {
        assertEquals("0 МБ", DurationFormatter.formatBytes(0L))
        assertEquals("0 МБ", DurationFormatter.formatBytes(-512L))
        assertEquals("2.5 МБ", DurationFormatter.formatBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("42 МБ", DurationFormatter.formatBytes(42L * 1024L * 1024L))
        assertEquals("1.50 ГБ", DurationFormatter.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun searchViewModel_detectsYouTubeUrlsAndMaintainsThreeFilters() {
        assertTrue(com.example.ui.search.SearchViewModel.isYouTubeUrl("https://music.youtube.com/watch?v=abc123"))
        assertTrue(com.example.ui.search.SearchViewModel.isYouTubeUrl("https://youtu.be/xyz789"))
        assertFalse(com.example.ui.search.SearchViewModel.isYouTubeUrl("Каспийский Груз"))

        assertTrue(com.example.ui.search.SearchViewModel.isYouTubePlaylistUrl("https://music.youtube.com/playlist?list=PL123"))
        assertFalse(com.example.ui.search.SearchViewModel.isYouTubePlaylistUrl("https://music.youtube.com/watch?v=abc123"))

        assertEquals(
            listOf(
                com.example.domain.model.SearchFilter.TRACKS,
                com.example.domain.model.SearchFilter.PLAYLISTS,
                com.example.domain.model.SearchFilter.ARTISTS
            ),
            com.example.domain.model.SearchFilter.entries
        )

        val defaultErr = com.example.ui.search.SearchResultsState.Error("Ошибка")
        assertFalse(defaultErr.isNetworkError)
        val netErr = com.example.ui.search.SearchResultsState.Error("Нет сети", isNetworkError = true)
        assertTrue(netErr.isNetworkError)
    }

    @Test
    fun settingsUiState_computesTotalStorageBytes() {
        val state = com.example.ui.settings.SettingsUiState(
            cacheSizeBytes = 120_000_000L,
            offlineDownloadsBytes = 380_000_000L
        )
        assertEquals(500_000_000L, state.totalStorageBytes)
    }

    @Test
    fun backupCipher_encryptsDecryptsAndDetectsTampering() {
        val plain = """{"version":2,"favorites":[{"id":"trk1","title":"Song"}]}"""
        val encrypted = com.example.core.security.BackupCipher.encrypt(plain, "StrongPass123")
        assertTrue(com.example.core.security.BackupCipher.isEncryptedBackup(encrypted))
        assertFalse(encrypted.contains("Song"))
        assertFalse(com.example.core.security.BackupCipher.isEncryptedBackup(plain))

        val decrypted = com.example.core.security.BackupCipher.decrypt(encrypted, "StrongPass123")
        assertTrue(decrypted.isSuccess)
        assertEquals(plain, decrypted.getOrThrow())

        val wrongPwd = com.example.core.security.BackupCipher.decrypt(encrypted, "WrongPass999")
        assertTrue(wrongPwd.isFailure)

        val match = Regex("\"ciphertext\"\\s*:\\s*\"([A-Za-z0-9+/=]+)\"").find(encrypted)!!
        val origCt = match.groupValues[1]
        val flippedChar = if (origCt.first() == 'A') 'B' else 'A'
        val tamperedCt = flippedChar + origCt.substring(1)
        val tampered = encrypted.replaceFirst(origCt, tamperedCt)
        val tamperedRes = com.example.core.security.BackupCipher.decrypt(tampered, "StrongPass123")
        assertTrue(tamperedRes.isFailure)
    }

    @Test
    fun httpsOnlyInterceptor_blocksCleartextHttpAndTracksHost() {
        val tracker = com.example.core.security.SecurityStatusTracker()
        val interceptor = com.example.core.security.HttpsOnlyInterceptor(tracker)

        val httpRequest = okhttp3.Request.Builder()
            .url("http://insecure.example.org/audio.mp3")
            .build()

        var thrown: Throwable? = null
        try {
            interceptor.intercept(FakeChain(httpRequest))
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is javax.net.ssl.SSLPeerUnverifiedException)
        assertEquals(1, tracker.blockedInsecureCount.value)
        assertEquals("insecure.example.org", tracker.lastBlockedHost.value)

        val httpsRequest = okhttp3.Request.Builder()
            .url("https://music.youtube.com/browse")
            .build()
        val resp = interceptor.intercept(FakeChain(httpsRequest))
        assertEquals(200, resp.code)
        assertEquals(1, tracker.blockedInsecureCount.value)
    }

    @Test
    fun appSettings_defaultsAndSha256ComputationAreSecure() {
        val defaults = com.example.domain.model.AppSettings()
        assertTrue(defaults.encryptBackupsEnabled)
        assertTrue(defaults.autoCheckUpdatesEnabled)
        assertFalse(defaults.screenSecurityEnabled)
        assertEquals(0L, defaults.lastUpdateCheckAtMs)

        val temp = kotlin.io.path.createTempFile("sonora_hash_test", ".bin").toFile()
        try {
            temp.writeText("sonora-security-test", Charsets.UTF_8)
            val hash = com.example.core.common.ApkInstaller.computeFileSha256(temp)
            assertEquals(64, hash?.length)
            assertEquals(hash, com.example.core.common.ApkInstaller.computeFileSha256(temp))
        } finally {
            temp.delete()
        }
    }

    @Test
    fun releaseNotesFormatter_stripsMarkdownAndFormatsCompareLink() {
        val raw = """
            ## What's Changed
            * **Security** hardening by @dev
            **Full Changelog**: https://github.com/KBB001/QQQ/compare/v1.0.1...v1.0.2
        """.trimIndent()
        val formatted = com.example.ui.settings.formatReleaseNotes(raw)
        assertTrue(formatted.none { (_, text) -> text.contains("**") || text.contains("##") })
        assertTrue(formatted.any { (label, text) -> label == "История" && text == "v1.0.1 → v1.0.2" })
        assertTrue(formatted.any { (_, text) -> text.contains("Security hardening by @dev") })
    }

    @Test
    fun shuffleBagQueue_visitsAllTracksBeforeRepeatingAndPreservesBackHistory() {
        val bag = com.example.playback.ShuffleBagQueue(kotlin.random.Random(42))
        val queueSize = 5
        bag.reset(queueSize = queueSize, currentIndex = 0)

        val visited = mutableListOf(0)
        repeat(queueSize - 1) {
            val next = bag.nextIndex(
                queueSize = queueSize,
                currentIndex = visited.last(),
                repeatMode = com.example.domain.model.RepeatMode.OFF
            )
            assertTrue("Expected non-null next index before cycle completes", next != null)
            visited += next!!
        }
        assertEquals((0 until queueSize).toSet(), visited.toSet())
        assertEquals(
            null,
            bag.nextIndex(
                queueSize = queueSize,
                currentIndex = visited.last(),
                repeatMode = com.example.domain.model.RepeatMode.OFF
            )
        )

        // Stepping back restores exact previously visited tracks in LIFO order
        val prev1 = bag.previousIndex(
            queueSize = queueSize,
            currentIndex = visited.last(),
            repeatMode = com.example.domain.model.RepeatMode.OFF
        )
        assertEquals(visited[visited.size - 2], prev1)
    }

    @Test
    fun streamResolver_ranksCandidatesByQualityAndSourceAndFiltersEncryptedCiphers() {
        val candidates = listOf(
            com.example.domain.model.StreamCandidate(
                url = "https://cdn.example/low_webm",
                mimeType = "audio/webm",
                bitrateBps = 64_000L,
                source = "piped"
            ),
            com.example.domain.model.StreamCandidate(
                url = "https://cdn.example/high_mp4",
                mimeType = "audio/mp4",
                bitrateBps = 192_000L,
                source = "newpipe"
            ),
            com.example.domain.model.StreamCandidate(
                url = "http://insecure.example/audio.mp3",
                mimeType = "audio/mpeg",
                bitrateBps = 320_000L,
                source = "account"
            )
        )
        val ranked = com.example.data.remote.YouTubeStreamResolver.rankCandidates(
            rawCandidates = candidates,
            audioQuality = com.example.domain.model.AudioQuality.HIGH
        )
        assertEquals(2, ranked.size)
        assertEquals("https://cdn.example/high_mp4", ranked.first().url)

        val obfuscatedCipher = "s=OBFUSCATED_SIG&sp=sig&url=https%3A%2F%2Fcdn.example%2Fstream"
        assertEquals(
            null,
            com.example.data.remote.YouTubeStreamResolver.extractDirectUrlFromCipher(obfuscatedCipher)
        )
        val directSigCipher = "sig=PLAIN_SIG&sp=signature&url=https%3A%2F%2Fcdn.example%2Fstream"
        assertEquals(
            "https://cdn.example/stream?signature=PLAIN_SIG",
            com.example.data.remote.YouTubeStreamResolver.extractDirectUrlFromCipher(directSigCipher)
        )
    }

    @Test
    fun trackDownloadManager_validatesContentTypesAndResolvesContainerExtensions() {
        assertTrue(com.example.data.local.TrackDownloadManager.isValidAudioContentType("audio/mp4; codecs=\"mp4a.40.2\""))
        assertTrue(com.example.data.local.TrackDownloadManager.isValidAudioContentType("audio/webm"))
        assertTrue(com.example.data.local.TrackDownloadManager.isValidAudioContentType("application/octet-stream"))
        assertFalse(com.example.data.local.TrackDownloadManager.isValidAudioContentType("text/html; charset=utf-8"))

        assertEquals("webm", com.example.data.local.TrackDownloadManager.determineExtensionFromContentType("audio/webm; codecs=opus"))
        assertEquals("mp3", com.example.data.local.TrackDownloadManager.determineExtensionFromContentType("audio/mpeg"))
        assertEquals("ogg", com.example.data.local.TrackDownloadManager.determineExtensionFromContentType("audio/ogg"))
        assertEquals("m4a", com.example.data.local.TrackDownloadManager.determineExtensionFromContentType("audio/mp4"))
    }

    @Test
    fun lyricsRepository_extractsArtistAndTitleFromYouTubeChannelNoise() {
        val repo = LyricsRepository(OkHttpClient())
        val (artist1, title1) = repo.resolveSearchArtistAndTitle(
            rawTitle = "Miyagi & Эндшпиль - I Got Love (Official Audio)",
            rawArtist = "Hajime Records - Topic"
        )
        assertEquals("Miyagi & Эндшпиль", artist1)
        assertEquals("I Got Love", title1)

        val (artist2, title2) = repo.resolveSearchArtistAndTitle(
            rawTitle = "Blinding Lights [Official Video]",
            rawArtist = "TheWeekndVEVO"
        )
        assertEquals("TheWeeknd", artist2)
        assertEquals("Blinding Lights", title2)
    }

    @Test
    fun audioCacheProvider_buildsQualityAndFormatIsolatedCacheKeys() {
        assertEquals(
            "mp4",
            com.example.playback.AudioCacheProvider.resolveFormatFamily("audio/mp4; codecs=\"mp4a.40.2\"")
        )
        assertEquals(
            "webm",
            com.example.playback.AudioCacheProvider.resolveFormatFamily("audio/webm; codecs=\"opus\"")
        )
        assertEquals(
            "ogg",
            com.example.playback.AudioCacheProvider.resolveFormatFamily("", "https://cdn.example/track.ogg")
        )
        assertEquals(
            "mp3",
            com.example.playback.AudioCacheProvider.resolveFormatFamily("audio/mpeg")
        )

        val highMp4 = com.example.playback.AudioCacheProvider.buildCacheKey(
            trackId = "trk_1",
            audioQuality = com.example.domain.model.AudioQuality.HIGH,
            mimeType = "audio/mp4"
        )
        val highWebm = com.example.playback.AudioCacheProvider.buildCacheKey(
            trackId = "trk_1",
            audioQuality = com.example.domain.model.AudioQuality.HIGH,
            mimeType = "audio/webm; codecs=\"opus\""
        )
        val saverMp4 = com.example.playback.AudioCacheProvider.buildCacheKey(
            trackId = "trk_1",
            audioQuality = com.example.domain.model.AudioQuality.DATA_SAVER,
            mimeType = "audio/mp4"
        )
        assertTrue(highMp4 != highWebm)
        assertTrue(highMp4 != saverMp4)
        assertEquals(
            "",
            com.example.playback.AudioCacheProvider.buildCacheKey("   ", com.example.domain.model.AudioQuality.HIGH)
        )
    }

    @Test
    fun playbackManager_failoverSkipsCachedAndSameClientOnExpiredError() {
        val cachedOnly = listOf(
            com.example.domain.model.StreamCandidate(url = "https://cdn.example/c", source = "cached")
        )
        org.junit.Assert.assertNull(
            com.example.playback.PlaybackManager.findNextFailoverCandidateIndex(
                candidates = cachedOnly,
                currentIndex = 0,
                skipSameClientOnExpired = true
            )
        )

        val multiClient = listOf(
            com.example.domain.model.StreamCandidate(url = "https://cdn.example/1", source = "innertube_android"),
            com.example.domain.model.StreamCandidate(url = "https://cdn.example/2", source = "innertube_android"),
            com.example.domain.model.StreamCandidate(url = "https://cdn.example/3", source = "newpipe")
        )
        assertEquals(
            2,
            com.example.playback.PlaybackManager.findNextFailoverCandidateIndex(
                candidates = multiClient,
                currentIndex = 0,
                skipSameClientOnExpired = true
            )
        )
        assertEquals(
            1,
            com.example.playback.PlaybackManager.findNextFailoverCandidateIndex(
                candidates = multiClient,
                currentIndex = 0,
                skipSameClientOnExpired = false
            )
        )

        assertTrue(
            com.example.playback.PlaybackManager.isExpiredOrAccessError(
                IllegalStateException("Response code: 403 Forbidden")
            )
        )
        assertTrue(
            com.example.playback.PlaybackManager.isExpiredOrAccessError(
                java.io.IOException("HTTP 410 Gone")
            )
        )
        assertFalse(
            com.example.playback.PlaybackManager.isExpiredOrAccessError(
                SocketTimeoutException("read timed out")
            )
        )
    }

    @Test
    fun trackDownloadManager_rejectsTruncatedAndTooSmallPayloads() {
        assertFalse(com.example.data.local.TrackDownloadManager.isDownloadComplete(1024L, 1024L))
        assertFalse(com.example.data.local.TrackDownloadManager.isDownloadComplete(32_768L, 65_536L))
        assertTrue(com.example.data.local.TrackDownloadManager.isDownloadComplete(32_768L, 32_768L))
        assertTrue(com.example.data.local.TrackDownloadManager.isDownloadComplete(32_768L, -1L))
    }

    @Test
    fun lyricsRepository_normalizesCyrillicYoKeysAndEvictsOldestViaLru() {
        val repo = LyricsRepository(OkHttpClient())
        assertEquals(
            repo.buildCacheKey("Мёд", "Всё ещё здесь"),
            repo.buildCacheKey("Мед", "Все еще здесь")
        )

        val dummy = com.example.domain.model.LyricsResult(
            lines = listOf(com.example.domain.model.LyricLine(0L, "Line")),
            plainLyrics = "Line",
            isSynced = true
        )
        for (i in 0 until 65) {
            repo.cacheLyrics("artist_$i|song_$i", dummy)
        }
        assertEquals(50, repo.cacheSize())
        assertFalse(repo.hasCachedKey("artist_0|song_0"))
        assertTrue(repo.hasCachedKey("artist_64|song_64"))
    }

    @Test
    fun streamResolver_isStreamUrlExpired_checksExpireParamWithSafetyMargin() {
        val now = 1_700_000_000L
        assertTrue(
            com.example.data.remote.YouTubeStreamResolver.isStreamUrlExpired(
                "https://cdn.example/audio?expire=${now - 10}",
                nowSeconds = now
            )
        )
        assertTrue(
            com.example.data.remote.YouTubeStreamResolver.isStreamUrlExpired(
                "https://cdn.example/audio?expire=${now + 60}",
                nowSeconds = now
            )
        )
        assertFalse(
            com.example.data.remote.YouTubeStreamResolver.isStreamUrlExpired(
                "https://cdn.example/audio?expire=${now + 300}",
                nowSeconds = now
            )
        )
        assertFalse(
            com.example.data.remote.YouTubeStreamResolver.isStreamUrlExpired(
                "https://cdn.example/audio?token=abc",
                nowSeconds = now
            )
        )
    }

    @Test
    fun downloadQueueItem_clampsPercentAndTasteSnapshotDefaultsEmpty() {
        val track = com.example.domain.model.Track(
            id = "q_1",
            title = "Queued",
            artist = "Artist",
            durationSeconds = 180,
            thumbnailUrl = ""
        )
        val over = com.example.domain.model.DownloadQueueItem(
            track = track,
            status = com.example.domain.model.DownloadQueueStatus.DOWNLOADING,
            fraction = 1.4f
        )
        val under = com.example.domain.model.DownloadQueueItem(
            track = track,
            status = com.example.domain.model.DownloadQueueStatus.FAILED,
            fraction = -0.3f,
            errorMessage = "Network error"
        )
        assertEquals(100, over.percent)
        assertEquals(0, under.percent)

        val emptyTaste = com.example.domain.recommendation.TasteProfileSnapshot()
        assertEquals(0, emptyTaste.trackedTracksCount)
        assertEquals(0, emptyTaste.totalCompletedPlays)
        assertTrue(emptyTaste.topMoods.isEmpty())
        assertTrue(emptyTaste.topTempos.isEmpty())
        assertTrue(emptyTaste.topArtists.isEmpty())
    }

    @Test
    fun appSettings_legalAndCookieConsentDefaults() {
        val defaults = com.example.domain.model.AppSettings()
        assertFalse(defaults.legalTermsAccepted)
        assertEquals(0L, defaults.legalTermsAcceptedAtMs)
        assertEquals(
            com.example.domain.model.CookieConsentStatus.UNDECIDED,
            defaults.cookieConsentStatus
        )
        assertEquals(0L, defaults.cookieConsentUpdatedAtMs)
    }

    @Test
    fun legalDocuments_containsAllThreeDocumentsWithContent() {
        val docs = com.example.ui.legal.LegalDocuments.all
        assertEquals(3, docs.size)
        assertEquals(
            listOf(
                com.example.ui.legal.LegalDocumentType.TERMS_OF_USE,
                com.example.ui.legal.LegalDocumentType.PRIVACY_POLICY,
                com.example.ui.legal.LegalDocumentType.PUBLIC_OFFER
            ),
            docs.map { it.type }
        )
        docs.forEach { doc ->
            assertTrue(doc.type.title.isNotBlank())
            assertTrue(doc.summary.isNotBlank())
            assertTrue(doc.sections.isNotEmpty())
            assertTrue(doc.sections.all { it.heading.isNotBlank() && it.body.isNotBlank() })
        }
    }

    @Test
    fun vibeRecommendationFilters_rejectCompilationMixesAndExtractPerformer() {
        val profiler = com.example.domain.recommendation.TrackMoodProfiler()
        val mix2Hours = com.example.domain.model.Track(
            id = "mix_1",
            title = "Top 20 Pop Songs 2027 - Bruno Mars, Lady Gaga",
            artist = "Slow Acoustic",
            durationSeconds = 8049,
            thumbnailUrl = ""
        )
        val longTitleMix = com.example.domain.model.Track(
            id = "mix_2",
            title = "Best of 2010s Pop & Dance Mix | Ultimate Nonstop",
            artist = "DJ Mix",
            durationSeconds = 420,
            thumbnailUrl = ""
        )
        val realKzTrack = com.example.domain.model.Track(
            id = "kz_1",
            title = "Ұланғасыр Қами - Жылама (Official Audio)",
            artist = "AGUGAI",
            durationSeconds = 218,
            thumbnailUrl = ""
        )

        assertTrue(profiler.isCompilationMix(mix2Hours))
        assertTrue(profiler.isCompilationMix(longTitleMix))
        assertFalse(profiler.isCompilationMix(realKzTrack))
        assertEquals("Ұланғасыр Қами", profiler.extractPerformerLabel(realKzTrack))
        assertTrue(profiler.buildSeedDiscoveryQuery(realKzTrack, 0).contains("Ұланғасыр Қами"))

        val filtered = listOf(mix2Hours, realKzTrack, longTitleMix).filterNot {
            profiler.isCompilationMix(it)
        }
        assertEquals(listOf(realKzTrack), filtered)
    }

    @Test
    fun releaseNotesFormatter_enrichesCompareOnlyChangelog() {
        val compareOnly = "**Full Changelog**: https://github.com/KBB001/QQQ/compare/v1.0.6...v1.0.9"
        val formatted = com.example.ui.settings.formatReleaseNotes(compareOnly)
        assertEquals(2, formatted.size)
        assertEquals("История", formatted[0].first)
        assertEquals("v1.0.6 → v1.0.9", formatted[0].second)
        assertEquals("Состав релиза", formatted[1].first)
    }

    @Test
    fun libraryBackup_roundTripsYouTubeSessionAndVinylSetting() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val account = com.example.domain.model.YouTubeAccount(
            id = "UC_test_1",
            name = "Reels rin",
            handle = "@reelsrin",
            email = "user@example.com",
            avatarUrl = "https://yt3.googleusercontent.com/avatar",
            cookieHeader = "SID=abc; SAPISID=xyz"
        )
        val backup = com.example.domain.model.LibraryBackup(
            version = 3,
            settings = com.example.domain.model.BackupSettings(vinylModeEnabled = false),
            youtubeSession = com.example.domain.model.BackupYouTubeSession(
                accounts = listOf(account),
                activeAccountId = "UC_test_1",
                autoSyncEnabled = true
            )
        )
        val encoded = json.encodeToString(com.example.domain.model.LibraryBackup.serializer(), backup)
        val decoded = json.decodeFromString(com.example.domain.model.LibraryBackup.serializer(), encoded)

        assertEquals(false, decoded.settings?.vinylModeEnabled)
        assertEquals(1, decoded.youtubeSession?.accounts?.size)
        assertEquals("UC_test_1", decoded.youtubeSession?.activeAccountId)
        assertEquals("SID=abc; SAPISID=xyz", decoded.youtubeSession?.accounts?.first()?.cookieHeader)
    }

    @Test
    fun appUpdateRepository_selectsMatchingBuildVariantAndExactChecksum() {
        val assets = listOf(
            com.example.data.remote.AppUpdateRepository.ApkAsset(
                name = "sonora-v1.0.12.apk",
                downloadUrl = "https://github.com/KBB001/QQQ/releases/download/v1.0.12/sonora-v1.0.12.apk",
                size = 25_000_000L
            ),
            com.example.data.remote.AppUpdateRepository.ApkAsset(
                name = "sonora-v1.0.12.apk.sha256",
                downloadUrl = "https://github.com/KBB001/QQQ/releases/download/v1.0.12/sonora-v1.0.12.apk.sha256",
                size = 65L
            ),
            com.example.data.remote.AppUpdateRepository.ApkAsset(
                name = "sonora-v1.0.12-debug.apk",
                downloadUrl = "https://github.com/KBB001/QQQ/releases/download/v1.0.12/sonora-v1.0.12-debug.apk",
                size = 28_000_000L
            ),
            com.example.data.remote.AppUpdateRepository.ApkAsset(
                name = "sonora-v1.0.12-debug.apk.sha256",
                downloadUrl = "https://github.com/KBB001/QQQ/releases/download/v1.0.12/sonora-v1.0.12-debug.apk.sha256",
                size = 65L
            )
        )

        val releasePick = com.example.data.remote.AppUpdateRepository.selectBestApkAsset(
            assets = assets,
            preferDebugBuild = false
        )
        val debugPick = com.example.data.remote.AppUpdateRepository.selectBestApkAsset(
            assets = assets,
            preferDebugBuild = true
        )

        assertEquals("sonora-v1.0.12.apk", releasePick?.name)
        assertEquals("sonora-v1.0.12-debug.apk", debugPick?.name)
        assertEquals(
            "https://github.com/KBB001/QQQ/releases/download/v1.0.12/sonora-v1.0.12-debug.apk.sha256",
            com.example.data.remote.AppUpdateRepository.selectChecksumAssetUrl(
                assets = assets,
                apkName = "sonora-v1.0.12-debug.apk"
            )
        )
        assertEquals(
            "https://github.com/KBB001/QQQ/releases/download/v1.0.12/sonora-v1.0.12.apk.sha256",
            com.example.data.remote.AppUpdateRepository.selectChecksumAssetUrl(
                assets = assets,
                apkName = "sonora-v1.0.12.apk"
            )
        )
    }

    @Test
    fun lyricsRepository_preservesArtistOnVersionDashAndGeneratesCleanCandidates() {
        val repo = LyricsRepository(OkHttpClient())

        // Known artist + version suffix with dash must NOT split artist into song title
        val (artist1, title1) = repo.resolveSearchArtistAndTitle(
            rawTitle = "Save Your Tears - Remix (Slowed + Reverb) [feat. Ariana Grande]",
            rawArtist = "The Weeknd - Topic"
        )
        assertEquals("The Weeknd", artist1)
        assertEquals("Save Your Tears", title1)

        // Label/uploader channel + "Performer - Song" splits cleanly
        val (artist2, title2) = repo.resolveSearchArtistAndTitle(
            rawTitle = "Кайрат Нуртас - Ауырмайды журек (Official Video) #shorts",
            rawArtist = "AGUGAI"
        )
        assertEquals("Кайрат Нуртас", artist2)
        assertEquals("Ауырмайды журек", title2)

        // Multi-artist extraction and candidate list
        assertEquals("Miyagi", repo.extractPrimaryArtist("Miyagi, Andy Panda - Topic"))
        val candidates = repo.buildAutoSearchCandidates(
            rawTitle = "Бро (feat. Scriptonite) [Audio]",
            rawArtist = "Rauf & Faik",
            resolvedArtist = "Rauf & Faik",
            resolvedTitle = "Бро"
        )
        assertTrue(candidates.any { it.first == "Rauf & Faik" && it.second == "Бро" })
        assertTrue(candidates.any { it.first == "Rauf" && it.second == "Бро" })
        assertTrue(candidates.any { it.first == "" && it.second == "Бро" })
    }

    private class FakeChain(private val req: okhttp3.Request) : okhttp3.Interceptor.Chain {
        override fun request(): okhttp3.Request = req
        override fun proceed(request: okhttp3.Request): okhttp3.Response {
            return okhttp3.Response.Builder()
                .request(request)
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .build()
        }
        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 10_000
        override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): okhttp3.Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 10_000
        override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): okhttp3.Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 10_000
        override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): okhttp3.Interceptor.Chain = this
    }
}
