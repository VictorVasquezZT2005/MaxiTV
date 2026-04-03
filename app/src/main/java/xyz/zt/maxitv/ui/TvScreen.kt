@file:OptIn(ExperimentalTvMaterial3Api::class)

package xyz.zt.maxitv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.tv.foundation.lazy.list.*
import androidx.tv.material3.*
import kotlinx.coroutines.launch
import xyz.zt.maxitv.data.loadChannels
import xyz.zt.maxitv.model.Channel

@Composable
fun TvScreen(
    modifier: Modifier = Modifier,
    feedUrl: String? = null
) {
    val context = LocalContext.current
    val platform = remember { context.detectPlatform() }

    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("Iniciando...") }
    var isFullscreen by remember { mutableStateOf(false) }

    val listState = rememberTvLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Carga inicial del M3U
    LaunchedEffect(feedUrl) {
        try {
            statusText = "Conectando M3U..."
            val loaded = loadChannels(feedUrl)
            channels = loaded
            statusText = if (loaded.isEmpty()) "Sin canales" else "${loaded.size} canales"
            if (loaded.isNotEmpty()) listState.scrollToItem(0)
        } catch (e: Exception) {
            statusText = "Error: ${e.message}"
        }
    }

    // Pausa de video al minimizar la app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            // El manejo de pausa lo hace HlsVideoPlayer internamente via AudioFocus
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val currentChannel = channels.getOrNull(selectedIndex)

    Surface(
        modifier = modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF121212))) {
            if (!isFullscreen) {
                NormalView(
                    channels = channels,
                    selectedIndex = selectedIndex,
                    listState = listState,
                    platform = platform,
                    onChannelSelect = { index ->
                        // TV, Tablet, Phone y Chromebook (teclado/Enter):
                        // primer click/Enter = selecciona, segundo = fullscreen
                        if (selectedIndex == index) {
                            isFullscreen = true
                        } else {
                            selectedIndex = index
                            coroutineScope.launch {
                                listState.animateScrollToItem(index)
                            }
                        }
                    },
                    // Chromebook ADEMÁS permite mouse/touch directo → fullscreen
                    onChannelMouseClick = if (platform == DevicePlatform.CHROMEBOOK) { index ->
                        selectedIndex = index
                        coroutineScope.launch { listState.animateScrollToItem(index) }
                        isFullscreen = true
                    } else null,
                    statusText = statusText,
                    onFullscreenToggle = { isFullscreen = true }
                )
            } else {
                FullscreenView(
                    currentChannel = currentChannel,
                    platform = platform,
                    onBack = { isFullscreen = false }
                )
            }
        }
    }
}

// ─── Vista normal (lista + player pequeño) ───────────────────────────────────

@Composable
private fun NormalView(
    channels: List<Channel>,
    selectedIndex: Int,
    listState: TvLazyListState,
    platform: DevicePlatform,
    onChannelSelect: (Int) -> Unit,
    onChannelMouseClick: ((Int) -> Unit)? = null,
    statusText: String,
    onFullscreenToggle: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(
                    // Más padding en TV (se usa con control remoto)
                    if (platform == DevicePlatform.TV) 24.dp else 12.dp
                )
                .focusGroup()
        ) {
            // Lista de canales: más ancha en TV, más compacta en móvil
            val listWidth = when (platform) {
                DevicePlatform.TV -> 440.dp
                DevicePlatform.CHROMEBOOK, DevicePlatform.TABLET -> 320.dp
                DevicePlatform.PHONE -> 200.dp
            }

            TvLazyColumn(
                state = listState,
                modifier = Modifier
                    .width(listWidth)
                    .fillMaxHeight()
            ) {
                itemsIndexed(channels) { index, channel ->
                    ChannelItemRow(
                        channel = channel,
                        selected = index == selectedIndex,
                        platform = platform,
                        onSelect = { onChannelSelect(index) },
                        onMouseClick = onChannelMouseClick?.let { { it(index) } }
                    )
                }
            }

            Spacer(modifier = Modifier.width(if (platform == DevicePlatform.PHONE) 8.dp else 24.dp))

            // Player en vista normal – en móvil NO se muestra (va directo a fullscreen)
            Box(modifier = Modifier.weight(1f)) {
                if (channels.isNotEmpty()) {
                    if (platform != DevicePlatform.PHONE) {
                        VideoPlayerSection(
                            url = channels[selectedIndex].url,
                            showControls = platform != DevicePlatform.TV,
                            onTap = if (platform != DevicePlatform.TV) onFullscreenToggle else null
                        )
                    } else {
                        // En teléfono: placeholder que indica "toca un canal"
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Toca un canal para ver",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cargando canales...",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                    }
                }
            }
        }

        StatusBar(
            statusText = statusText,
            currentChannel = selectedIndex + 1,
            totalChannels = channels.size,
            compact = platform == DevicePlatform.PHONE
        )
    }
}

// ─── Vista fullscreen ─────────────────────────────────────────────────────────

@Composable
private fun FullscreenView(
    currentChannel: Channel?,
    platform: DevicePlatform,
    onBack: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (currentChannel != null) {
            VideoPlayerSection(
                url = currentChannel.url,
                modifier = Modifier.fillMaxSize(),
                showControls = platform != DevicePlatform.TV,  // TV usa control remoto
                onTap = if (platform != DevicePlatform.TV) onBack else null
            )
        }
    }
}

// ─── Sección de video ─────────────────────────────────────────────────────────

@Composable
private fun VideoPlayerSection(
    url: String,
    modifier: Modifier = Modifier,
    showControls: Boolean = false,
    onTap: (() -> Unit)? = null
) {
    HlsVideoPlayer(
        url = url,
        modifier = modifier,
        showControls = showControls,
        onTap = onTap
    )
}

// ─── Barra de estado ──────────────────────────────────────────────────────────

@Composable
private fun StatusBar(
    statusText: String,
    currentChannel: Int,
    totalChannels: Int,
    compact: Boolean = false
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 8.dp else 24.dp, vertical = 8.dp)
            .height(if (compact) 36.dp else 48.dp)
    ) {
        Text(
            text = if (compact)
                "$currentChannel/$totalChannels · $statusText"
            else
                "$statusText | Canal $currentChannel de $totalChannels",
            style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
            color = Color.White,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

// ─── Ítem de canal ────────────────────────────────────────────────────────────

@Composable
private fun ChannelItemRow(
    channel: Channel,
    selected: Boolean,
    platform: DevicePlatform,
    onSelect: () -> Unit,           // Enter / D-pad / teclado → seleccionar (doble para fullscreen)
    onMouseClick: (() -> Unit)? = null  // mouse/touch en Chromebook → fullscreen directo
) {
    val itemHeight = when (platform) {
        DevicePlatform.TV -> 56.dp
        DevicePlatform.TABLET, DevicePlatform.CHROMEBOOK -> 48.dp
        DevicePlatform.PHONE -> 44.dp
    }

    // pointerInput captura tap de mouse/touch ANTES de que Surface lo procese.
    // Surface.onClick solo se dispara via teclado/dpad cuando hay pointerInput encima.
    val mouseModifier = if (onMouseClick != null) {
        Modifier.pointerInput(onMouseClick) {
            detectTapGestures(onTap = { onMouseClick() })
        }
    } else Modifier

    Surface(
        onClick = onSelect,                // Enter / D-pad → lógica TV (selecciona, 2do = fullscreen)
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = if (platform == DevicePlatform.TV) 1.05f else 1.0f
        ),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0xFF1565C0) else Color(0xFF1E1E1E),
            focusedContainerColor = Color(0xFF1976D2),
            pressedContainerColor = Color(0xFF0D47A1)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(itemHeight)
            .padding(vertical = 2.dp)
            .then(mouseModifier)           // overlay de touch/mouse encima
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = channel.title,
                color = Color.White,
                style = if (platform == DevicePlatform.PHONE)
                    MaterialTheme.typography.bodyMedium
                else
                    MaterialTheme.typography.titleMedium,
                maxLines = 1
            )
        }
    }
}