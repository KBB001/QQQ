package com.example.widget

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.MainActivity
import com.example.R
import com.example.playback.SonoraPlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

object SonoraWidgetKeys {
    val TRACK_TITLE = stringPreferencesKey("widget_track_title")
    val TRACK_ARTIST = stringPreferencesKey("widget_track_artist")
    val TRACK_ARTWORK_URL = stringPreferencesKey("widget_artwork_url")
    val IS_PLAYING = booleanPreferencesKey("widget_is_playing")
}

class SonoraWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val coverFile = File(File(context.cacheDir, ARTWORK_CACHE_DIR), ARTWORK_FILE_NAME)
        val cachedCoverBitmap = withContext(Dispatchers.IO) {
            if (coverFile.exists() && coverFile.length() > 0L) {
                runCatching { BitmapFactory.decodeFile(coverFile.absolutePath) }.getOrNull()
            } else {
                null
            }
        }

        provideContent {
            val prefs = currentState<androidx.datastore.preferences.core.Preferences>()
            val title = prefs[SonoraWidgetKeys.TRACK_TITLE] ?: "Sonora"
            val artist = prefs[SonoraWidgetKeys.TRACK_ARTIST] ?: "Нажмите для воспроизведения"
            val artworkUrl = prefs[SonoraWidgetKeys.TRACK_ARTWORK_URL].orEmpty()
            val isPlaying = prefs[SonoraWidgetKeys.IS_PLAYING] ?: false

            WidgetContent(
                title = title,
                artist = artist,
                coverBitmap = if (artworkUrl.isNotBlank()) cachedCoverBitmap else null,
                isPlaying = isPlaying
            )
        }
    }

    @Composable
    private fun WidgetContent(
        title: String,
        artist: String,
        coverBitmap: Bitmap?,
        isPlaying: Boolean
    ) {
        val bgColor = ColorProvider(Color(0xFF101317))
        val accentColor = ColorProvider(Color(0xFF00E676))
        val textPrimary = ColorProvider(Color(0xFFF5F7FA))
        val textSecondary = ColorProvider(Color(0xFF8E96A4))

        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bgColor)
                .cornerRadius(20.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.glance.Image(
                provider = if (coverBitmap != null) {
                    ImageProvider(coverBitmap)
                } else {
                    ImageProvider(R.mipmap.ic_launcher_round)
                },
                contentDescription = "Обложка $title",
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier
                    .size(48.dp)
                    .cornerRadius(12.dp)
            )

            Spacer(modifier = GlanceModifier.width(12.dp))

            Column(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    maxLines = 1,
                    style = TextStyle(
                        color = textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = artist,
                    maxLines = 1,
                    style = TextStyle(
                        color = textSecondary,
                        fontSize = 12.sp
                    )
                )
            }

            Spacer(modifier = GlanceModifier.width(4.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = GlanceModifier
                        .size(48.dp)
                        .cornerRadius(24.dp)
                        .clickable(actionRunCallback<WidgetPrevAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.glance.Image(
                        provider = ImageProvider(R.drawable.ic_widget_prev),
                        contentDescription = "Предыдущий трек",
                        colorFilter = ColorFilter.tint(textPrimary),
                        modifier = GlanceModifier.size(22.dp)
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .size(48.dp)
                        .cornerRadius(24.dp)
                        .clickable(actionRunCallback<WidgetPlayPauseAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.glance.Image(
                        provider = ImageProvider(
                            if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                        ),
                        contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                        colorFilter = ColorFilter.tint(accentColor),
                        modifier = GlanceModifier.size(28.dp)
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .size(48.dp)
                        .cornerRadius(24.dp)
                        .clickable(actionRunCallback<WidgetNextAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.glance.Image(
                        provider = ImageProvider(R.drawable.ic_widget_next),
                        contentDescription = "Следующий трек",
                        colorFilter = ColorFilter.tint(textPrimary),
                        modifier = GlanceModifier.size(22.dp)
                    )
                }
            }
        }
    }

    companion object {
        private const val ARTWORK_CACHE_DIR = "widget_artwork"
        private const val ARTWORK_FILE_NAME = "current_cover.jpg"
        private const val ARTWORK_URL_FILE_NAME = "current_cover_url.txt"
        private const val WIDGET_COVER_SIZE_PX = 160

        suspend fun updateAllWidgets(
            context: Context,
            title: String,
            artist: String,
            artworkUrl: String = "",
            isPlaying: Boolean
        ) {
            withContext(Dispatchers.IO) {
                runCatching {
                    syncWidgetCoverCache(context, artworkUrl)
                    val manager = GlanceAppWidgetManager(context)
                    val glanceIds = manager.getGlanceIds(SonoraWidget::class.java)
                    glanceIds.forEach { glanceId ->
                        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                            prefs.toMutablePreferences().apply {
                                this[SonoraWidgetKeys.TRACK_TITLE] = title
                                this[SonoraWidgetKeys.TRACK_ARTIST] = artist
                                this[SonoraWidgetKeys.TRACK_ARTWORK_URL] = artworkUrl
                                this[SonoraWidgetKeys.IS_PLAYING] = isPlaying
                            }
                        }
                        SonoraWidget().update(context, glanceId)
                    }
                }
            }
        }

        private fun syncWidgetCoverCache(context: Context, artworkUrl: String) {
            val dir = File(context.cacheDir, ARTWORK_CACHE_DIR).apply { mkdirs() }
            val coverFile = File(dir, ARTWORK_FILE_NAME)
            val urlFile = File(dir, ARTWORK_URL_FILE_NAME)

            if (artworkUrl.isBlank()) {
                if (coverFile.exists()) coverFile.delete()
                if (urlFile.exists()) urlFile.delete()
                return
            }

            val cachedUrl = if (urlFile.exists()) runCatching { urlFile.readText() }.getOrNull() else null
            if (cachedUrl == artworkUrl && coverFile.exists() && coverFile.length() > 0L) {
                return
            }

            if (!artworkUrl.startsWith("https://", ignoreCase = true)) return

            var connection: HttpURLConnection? = null
            try {
                connection = (URL(artworkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    instanceFollowRedirects = true
                }
                if (connection.responseCode !in 200..299) return
                val bytes = connection.inputStream.use { it.readBytes() }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                val scaled = Bitmap.createScaledBitmap(
                    decoded,
                    WIDGET_COVER_SIZE_PX,
                    WIDGET_COVER_SIZE_PX,
                    true
                )
                if (scaled !== decoded) {
                    decoded.recycle()
                }
                FileOutputStream(coverFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                scaled.recycle()
                urlFile.writeText(artworkUrl)
            } catch (_: Exception) {
                // Keep previous/fallback artwork quietly if cover download fails
            } finally {
                connection?.disconnect()
            }
        }
    }
}

class SonoraWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SonoraWidget()
}

private suspend fun dispatchMediaAction(
    context: Context,
    action: (MediaController) -> Unit
) {
    withContext(Dispatchers.Main) {
        runCatching {
            val token = SessionToken(context, ComponentName(context, SonoraPlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            val controller = withContext(Dispatchers.IO) {
                future.get(4, TimeUnit.SECONDS)
            }
            try {
                action(controller)
            } finally {
                controller.release()
            }
        }
    }
}

class WidgetPlayPauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        dispatchMediaAction(context) { controller ->
            if (controller.isPlaying) controller.pause() else controller.play()
        }
    }
}

class WidgetNextAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        dispatchMediaAction(context) { controller ->
            controller.seekToNextMediaItem()
        }
    }
}

class WidgetPrevAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        dispatchMediaAction(context) { controller ->
            controller.seekToPreviousMediaItem()
        }
    }
}
