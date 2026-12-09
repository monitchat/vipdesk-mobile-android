package br.com.vipdesk.mobile.ui.components

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.vipdesk.mobile.ui.theme.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

// ============ IMAGE MESSAGE ============

@Composable
fun InlineImage(
    imageUrl: String,
    modifier: Modifier = Modifier
) {
    var showFullScreen by remember { mutableStateOf(false) }

    AsyncImage(
        model = imageUrl,
        contentDescription = "Imagem",
        modifier = modifier
            .widthIn(max = 250.dp)
            .heightIn(max = 300.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { showFullScreen = true },
        contentScale = ContentScale.Fit
    )

    if (showFullScreen) {
        FullScreenImageDialog(
            imageUrl = imageUrl,
            onDismiss = { showFullScreen = false }
        )
    }
}

@Composable
fun FullScreenImageDialog(
    imageUrl: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.9f))
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = "Imagem ampliada",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentScale = ContentScale.Fit
            )

            // Close button
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Fechar",
                    tint = Color.White
                )
            }
        }
    }
}

// ============ AUDIO PLAYER ============

/**
 * Mensagem de voz: botão redondo, ondas que se preenchem com o progresso
 * (toque ou arraste para avançar), duração conhecida antes de tocar e
 * velocidade 1x/1,5x/2x num chip. As ondas são decorativas, derivadas da URL
 * (estáveis entre recomposições), como nos apps de mensagem.
 */
@Composable
fun AudioPlayer(
    audioUrl: String,
    modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color? = null
) {
    val c = br.com.vipdesk.mobile.ui.theme.AppTheme.colors
    val accent = tint ?: c.primary
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableFloatStateOf(0f) }
    var durationMs by remember { mutableFloatStateOf(0f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    DisposableEffect(audioUrl) { onDispose { player?.release(); player = null } }

    // Duração antes de tocar (só lê o cabeçalho do arquivo)
    LaunchedEffect(audioUrl) {
        if (durationMs > 0f) return@LaunchedEffect
        durationMs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(audioUrl, HashMap())
                    r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull() ?: 0f
                } finally { r.release() }
            }.getOrDefault(0f)
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            player?.let { if (it.isPlaying) positionMs = it.currentPosition.toFloat() }
            delay(100)
        }
    }

    fun start(mp: MediaPlayer) {
        runCatching { mp.playbackParams = mp.playbackParams.setSpeed(speed) }
        mp.start(); isPlaying = true
    }

    fun toggle() {
        val mp = player
        if (mp == null) {
            loading = true; failed = false
            player = MediaPlayer().apply {
                setDataSource(audioUrl)
                setOnPreparedListener { p ->
                    durationMs = p.duration.toFloat().coerceAtLeast(durationMs)
                    prepared = true; loading = false
                    if (positionMs > 0f) p.seekTo(positionMs.toInt())
                    start(p)
                }
                setOnCompletionListener { isPlaying = false; positionMs = 0f }
                setOnErrorListener { _, _, _ -> loading = false; prepared = false; failed = true; isPlaying = false; player?.release(); player = null; true }
                prepareAsync()
            }
            return
        }
        if (!prepared) return
        if (mp.isPlaying) { mp.pause(); isPlaying = false } else start(mp)
    }

    fun seekTo(fraction: Float) {
        if (durationMs <= 0f) return
        positionMs = fraction.coerceIn(0f, 1f) * durationMs
        if (prepared) player?.seekTo(positionMs.toInt())
    }

    val bars = remember(audioUrl) {
        val rnd = java.util.Random(audioUrl.hashCode().toLong())
        List(32) { 0.25f + rnd.nextFloat() * 0.75f }
    }
    val progress = if (durationMs > 0f) (positionMs / durationMs).coerceIn(0f, 1f) else 0f

    // Linha 1: play centralizado na onda. Linha 2: tempo e velocidade alinhados ao início da onda.
    Column(modifier.widthIn(min = 230.dp, max = 280.dp).padding(top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(accent).clickable { toggle() },
                contentAlignment = Alignment.Center
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = androidx.compose.ui.graphics.Color.White)
                else Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                    tint = androidx.compose.ui.graphics.Color.White,
                    // O triângulo do play tem o peso visual à esquerda: 1dp para a direita centraliza
                    modifier = Modifier.size(24.dp).offset(x = if (isPlaying) 0.dp else 1.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            androidx.compose.foundation.Canvas(
                Modifier.weight(1f).height(30.dp)
                    .pointerInput(durationMs) { detectTapGestures { o -> seekTo(o.x / size.width) } }
                    .pointerInput(durationMs) { detectHorizontalDragGestures { ch, _ -> seekTo(ch.position.x / size.width) } }
            ) {
                val n = bars.size
                val w = 3.dp.toPx()
                val gap = ((size.width - w * n) / (n - 1)).coerceAtLeast(1f)
                bars.forEachIndexed { i, h ->
                    val barH = (size.height * h).coerceAtLeast(4.dp.toPx())
                    val x = i * (w + gap)
                    val played = (i + 0.5f) / n <= progress
                    drawRoundRect(
                        color = if (played) accent else accent.copy(alpha = 0.3f),
                        topLeft = androidx.compose.ui.geometry.Offset(x, (size.height - barH) / 2f),
                        size = androidx.compose.ui.geometry.Size(w, barH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f, w / 2f)
                    )
                }
                // Marcador da posição: mostra onde o toque/arraste vai tocar
                if (progress > 0f) drawCircle(
                    color = accent, radius = 5.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(progress * size.width, size.height / 2f)
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 52.dp, top = 2.dp).height(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                when {
                    failed -> "Não foi possível tocar"
                    positionMs > 0f || isPlaying -> formatDuration(positionMs.toLong())
                    durationMs > 0f -> formatDuration(durationMs.toLong())
                    else -> "0:00"
                },
                fontSize = 11.sp, color = if (failed) c.danger else c.muted,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.height(20.dp).widthIn(min = 32.dp).clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .clickable {
                        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                        player?.takeIf { prepared && it.isPlaying }?.let { runCatching { it.playbackParams = it.playbackParams.setSpeed(speed) } }
                    }
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (speed == 1.5f) "1,5×" else "${speed.toInt()}×",
                    fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = accent,
                    style = androidx.compose.ui.text.TextStyle(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000) % 60
    val minutes = (ms / 1000) / 60
    return "%d:%02d".format(minutes, seconds)
}

// ============ VIDEO MESSAGE ============

@Composable
fun VideoThumbnail(
    videoUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Box(
        modifier = modifier
            .widthIn(max = 250.dp)
            .heightIn(min = 120.dp, max = 200.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black)
            .clickable {
                // Open in external player
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(videoUrl), "video/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    // Open in browser as fallback
                    val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(videoUrl))
                    context.startActivity(browserIntent)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Play icon overlay
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(Color.White.copy(alpha = 0.85f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "Reproduzir video",
                tint = VipDeskPurple,
                modifier = Modifier.size(36.dp)
            )
        }

        // Video label
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp),
            shape = RoundedCornerShape(4.dp),
            color = Color.Black.copy(alpha = 0.6f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Videocam,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Video",
                    color = Color.White,
                    fontSize = 11.sp
                )
            }
        }
    }
}

// ============ DOCUMENT MESSAGE ============

@Composable
fun DocumentMessage(
    fileName: String?,
    documentUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val displayName = fileName ?: "Documento"
    val extension = fileName?.substringAfterLast(".", "")?.lowercase() ?: ""

    val (icon, iconColor) = when (extension) {
        "pdf" -> Icons.Default.PictureAsPdf to Color(0xFFE53935)
        "doc", "docx" -> Icons.Default.Description to Color(0xFF1976D2)
        "xls", "xlsx" -> Icons.Default.TableChart to Color(0xFF388E3C)
        "ppt", "pptx" -> Icons.Default.Slideshow to Color(0xFFE65100)
        "mp3", "wav", "ogg" -> Icons.Default.AudioFile to VipDeskPurple
        else -> Icons.Default.InsertDriveFile to TextSecondary
    }

    Surface(
        modifier = modifier
            .widthIn(max = 250.dp)
            .clickable {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    data = Uri.parse(documentUrl)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) { }
            },
        shape = RoundedCornerShape(8.dp),
        color = br.com.vipdesk.mobile.ui.theme.AppTheme.colors.surfaceAlt,
        border = androidx.compose.foundation.BorderStroke(1.dp, br.com.vipdesk.mobile.ui.theme.AppTheme.colors.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(32.dp)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = br.com.vipdesk.mobile.ui.theme.AppTheme.colors.text
                )
                if (extension.isNotEmpty()) {
                    Text(
                        text = extension.uppercase(),
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                }
            }

            Icon(
                Icons.Default.Download,
                contentDescription = "Baixar",
                tint = TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
