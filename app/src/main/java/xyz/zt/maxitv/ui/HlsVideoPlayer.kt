package xyz.zt.maxitv.ui

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

// ─── Detección de plataforma ────────────────────────────────────────────────

enum class DevicePlatform { TV, CHROMEBOOK, TABLET, PHONE }

fun Context.detectPlatform(): DevicePlatform {
    val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
    if (uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
        return DevicePlatform.TV
    }
    // Chrome OS: tiene teclado físico y el feature "arc" o packageManager lo delata
    val isChromebook = packageManager.hasSystemFeature("org.chromium.arc.device_management") ||
            packageManager.hasSystemFeature("org.chromium.arc")
    if (isChromebook) return DevicePlatform.CHROMEBOOK

    val isTablet = resources.configuration.smallestScreenWidthDp >= 600
    return if (isTablet) DevicePlatform.TABLET else DevicePlatform.PHONE
}

// ─── Configuración por plataforma ───────────────────────────────────────────

private data class PlayerConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val resizeMode: Int,
    val useController: Boolean,
    val preferredWidth: Int,
    val preferredHeight: Int
)

private fun platformConfig(platform: DevicePlatform) = when (platform) {
    DevicePlatform.TV -> PlayerConfig(
        minBufferMs = 15_000,
        maxBufferMs = 50_000,
        bufferForPlaybackMs = 2_500,
        bufferForPlaybackAfterRebufferMs = 5_000,
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
        useController = false,          // TV usa controles propios
        preferredWidth = 1920,
        preferredHeight = 1080
    )
    DevicePlatform.CHROMEBOOK -> PlayerConfig(
        minBufferMs = 10_000,
        maxBufferMs = 40_000,
        bufferForPlaybackMs = 2_000,
        bufferForPlaybackAfterRebufferMs = 4_000,
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
        useController = true,           // Chromebook tiene mouse
        preferredWidth = 1920,
        preferredHeight = 1080
    )
    DevicePlatform.TABLET -> PlayerConfig(
        minBufferMs = 8_000,
        maxBufferMs = 30_000,
        bufferForPlaybackMs = 1_500,
        bufferForPlaybackAfterRebufferMs = 3_000,
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
        useController = true,
        preferredWidth = 1280,
        preferredHeight = 720
    )
    DevicePlatform.PHONE -> PlayerConfig(
        minBufferMs = 5_000,
        maxBufferMs = 20_000,
        bufferForPlaybackMs = 1_000,
        bufferForPlaybackAfterRebufferMs = 2_000,
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
        useController = true,
        preferredWidth = 1280,
        preferredHeight = 720
    )
}

// ─── Composable principal ────────────────────────────────────────────────────

@OptIn(UnstableApi::class)
@Composable
fun HlsVideoPlayer(
    url: String,
    modifier: Modifier = Modifier,
    showControls: Boolean = false,
    onTap: (() -> Unit)? = null          // click/touch → fullscreen en móvil/chromebook
) {
    val context = LocalContext.current
    val platform = remember { context.detectPlatform() }
    val config = remember(platform) { platformConfig(platform) }

    // ── Un solo player que vive mientras el Composable esté en pantalla ──────
    // NO uses remember(url): eso crea un player nuevo en cada cambio de canal
    // y el viejo queda reproduciendo audio en segundo plano.
    val player = remember {
        buildPlayer(context, config)
    }

    // Cambiar la URL sin recrear el player → cero audio superpuesto
    LaunchedEffect(url) {
        if (url.isBlank()) return@LaunchedEffect
        player.stop()                     // detiene y limpia el buffer
        player.clearMediaItems()
        val mediaSource = buildMediaSource(context, url)
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    // Liberar el player solo cuando el Composable se destruye definitivamente
    DisposableEffect(player) {
        onDispose {
            player.stop()
            player.clearMediaItems()
            player.release()
        }
    }

    // Overlay de click/touch según plataforma
    val interactionSource = remember { MutableInteractionSource() }
    val tapModifier = if (onTap != null && platform != DevicePlatform.TV) {
        modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = { onTap() }
        )
    } else {
        modifier
    }

    Box(modifier = tapModifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = showControls || config.useController
                    controllerAutoShow = true
                    controllerHideOnTouch = true
                    setResizeMode(config.resizeMode)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    keepScreenOn = true
                }
            },
            update = { view ->
                // Si showControls cambia en runtime (fullscreen toggle)
                view.useController = showControls || config.useController
                // Asegura que el player siga asignado tras recomposición
                if (view.player !== player) view.player = player
            }
        )
    }
}

// ─── Helpers ─────────────────────────────────────────────────────────────────

@OptIn(UnstableApi::class)
private fun buildPlayer(context: Context, config: PlayerConfig): ExoPlayer {
    val trackSelector = DefaultTrackSelector(context).apply {
        setParameters(
            buildUponParameters()
                .setMaxVideoSize(config.preferredWidth, config.preferredHeight)
                .setPreferredAudioLanguage("es")   // prioriza español si hay múltiples pistas
                .build()
        )
    }

    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            config.minBufferMs,
            config.maxBufferMs,
            config.bufferForPlaybackMs,
            config.bufferForPlaybackAfterRebufferMs
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    return ExoPlayer.Builder(context)
        .setTrackSelector(trackSelector)
        .setLoadControl(loadControl)
        .build()
        .apply {
            setAudioAttributes(audioAttributes, /* handleAudioFocus= */ true)
            // Evita que el audio siga sonando si la app pasa a background
            pauseAtEndOfMediaItems = false
            repeatMode = Player.REPEAT_MODE_OFF
        }
}

@OptIn(UnstableApi::class)
private fun buildMediaSource(context: Context, url: String): HlsMediaSource {
    val dataSourceFactory = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)
        .setUserAgent(
            "MaxiTV/1.0 (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})"
        )

    return HlsMediaSource.Factory(dataSourceFactory)
        .setAllowChunklessPreparation(true)   // más rápido al arrancar
        .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
}