package edu.gdut.schedule.ui

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kyant.capsule.ContinuousRoundedRectangle
import edu.gdut.schedule.domain.BackgroundSettings
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import io.github.neoruaa.glasmio.ui.LocalGlasmioSheetContentPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Renders the sampled backdrop for GlasmioBackdropHost:
 * - Custom local image with user scale & offset (decoded off main thread at <= 1600px)
 * - Custom local <=10s looping muted video via TextureView + MediaPlayer (auto-pauses on background)
 * - Subtle top & bottom legibility scrims when a custom photo/video is active so header/nav text stays crisp
 */
@Composable
fun AppBackgroundLayer(
    settings: BackgroundSettings,
    hasCustomFile: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (hasCustomFile && settings.type == "image") {
            DecodedWallpaperImage(
                filePath = settings.uri,
                scalePercent = settings.scale,
                offsetX = settings.offsetX,
                offsetY = settings.offsetY,
                isDark = isDark,
            )
        } else if (hasCustomFile && settings.type == "video") {
            LoopingVideoBackdrop(
                filePath = settings.uri,
                scalePercent = settings.scale,
                offsetX = settings.offsetX,
                offsetY = settings.offsetY,
            )
        } else {
            DefaultAmbientBackdrop(isDark)
        }

        if (hasCustomFile) {
            // Subtle global veil
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        if (isDark) Color.Black.copy(alpha = 0.24f)
                        else Color.White.copy(alpha = 0.14f)
                    )
            )
            // Top legibility gradient scrim (keeps header titles crisp on high-contrast photos)
            val topScrim = remember(isDark) {
                Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.22f), Color.Transparent)
                    } else {
                        listOf(Color.White.copy(alpha = 0.66f), Color.White.copy(alpha = 0.24f), Color.Transparent)
                    }
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .align(Alignment.TopCenter)
                    .background(topScrim)
            )
            // Bottom legibility gradient scrim (keeps floating nav bar clean)
            val bottomScrim = remember(isDark) {
                Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.52f))
                    } else {
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.45f))
                    }
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .align(Alignment.BottomCenter)
                    .background(bottomScrim)
            )
        }
    }
}

@Composable
internal fun DecodedWallpaperImage(
    filePath: String,
    scalePercent: Float,
    offsetX: Float,
    offsetY: Float,
    isDark: Boolean,
    maxDimension: Int = 1600,
) {
    var bitmap by remember(filePath, maxDimension) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(filePath, maxDimension) {
        bitmap = withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(filePath, opts)
                val maxDim = maxOf(opts.outWidth, opts.outHeight)
                var sample = 1
                while (maxDim / sample > maxDimension) sample *= 2
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(filePath, decodeOpts)?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    val img = bitmap
    if (img != null) {
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = (scalePercent / 100f).coerceIn(1f, 2.5f)
                    scaleX = s
                    scaleY = s
                    translationX = (offsetX / 100f) * size.width * 0.35f
                    translationY = (offsetY / 100f) * size.height * 0.35f
                },
        )
    } else {
        DefaultAmbientBackdrop(isDark)
    }
}

@Composable
internal fun DefaultAmbientBackdrop(isDark: Boolean) {
    val brush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF0A101D),
                    Color(0xFF0F172A),
                    Color(0xFF0B1120),
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFEAF2FF),
                    Color(0xFFF3F6FB),
                    Color(0xFFEEF4FF),
                )
            )
        }
    }
    Box(Modifier.fillMaxSize().background(brush))
}

@Composable
private fun LoopingVideoBackdrop(
    filePath: String,
    scalePercent: Float,
    offsetX: Float,
    offsetY: Float,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var player by remember(filePath) { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember(filePath) { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, player, prepared) {
        val observer = LifecycleEventObserver { _, event ->
            val mp = player ?: return@LifecycleEventObserver
            try {
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                        if (mp.isPlaying) mp.pause()
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        if (prepared && !mp.isPlaying) mp.start()
                    }
                    else -> Unit
                }
            } catch (_: Exception) {
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(filePath) {
        onDispose {
            try {
                player?.stop()
                player?.release()
            } catch (_: Exception) {
            }
            player = null
            prepared = false
        }
    }

    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val s = (scalePercent / 100f).coerceIn(1f, 2.5f)
                scaleX = s
                scaleY = s
                translationX = (offsetX / 100f) * size.width * 0.35f
                translationY = (offsetY / 100f) * size.height * 0.35f
            },
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        try {
                            val mp = MediaPlayer().apply {
                                setDataSource(filePath)
                                setSurface(Surface(st))
                                isLooping = true
                                setVolume(0f, 0f)
                                setOnPreparedListener { readyPlayer ->
                                    prepared = true
                                    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                        readyPlayer.start()
                                    }
                                }
                                prepareAsync()
                            }
                            player = mp
                        } catch (_: Exception) {
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        try {
                            player?.release()
                        } catch (_: Exception) {
                        }
                        player = null
                        prepared = false
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
    )
}

/** Clean page header with dynamic summary subtitle and automatic wallpaper shadow legibility. */
@Composable
fun HeroPageHeader(
    title: String,
    subtitle: String,
    hasCustomWallpaper: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = GlasmioTheme.colors
    val shadow = if (hasCustomWallpaper && colors.isDark) {
        Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 2f), blurRadius = 10f)
    } else null

    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = GlasmioTheme.typography.headlineMedium.copy(shadow = shadow),
                color = colors.content,
                fontWeight = FontWeight.Bold,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = GlasmioTheme.typography.bodySmall.copy(shadow = shadow),
                    color = if (hasCustomWallpaper && colors.isDark) Color.White.copy(alpha = 0.82f) else colors.secondaryContent,
                )
            }
        }
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
    }
}

/** Refresh icon that smoothly rotates 360° while syncing is in progress. */
@Composable
fun SpinningRefreshIcon(
    isSyncing: Boolean,
    contentDescription: String,
) {
    val angle = if (isSyncing) {
        val transition = rememberInfiniteTransition(label = "sync-spin")
        val rot by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 950, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sync-rot",
        )
        rot
    } else 0f

    Box(modifier = Modifier.graphicsLayer { rotationZ = angle }) {
        SfIcon("arrow.clockwise", contentDescription)
    }
}

/**
 * High-performance frosted translucent container for scrolling content cards & timetable board.
 */
@Composable
fun FrostedContentCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    uiOpacityPercent: Int = 82,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = GlasmioTheme.colors
    val isDark = colors.isDark
    val shape = remember(cornerRadius) { ContinuousRoundedRectangle(cornerRadius) }
    val alphaFactor = (0.45f + (uiOpacityPercent.coerceIn(0, 100) / 100f) * 0.43f).coerceIn(0.45f, 0.90f)
    val bgColor = if (isDark) {
        Color(0xFF151923).copy(alpha = alphaFactor)
    } else {
        Color.White.copy(alpha = (alphaFactor + 0.06f).coerceAtMost(0.94f))
    }
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.White.copy(alpha = 0.72f)
    }

    val clickableMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(BorderStroke(0.6.dp, borderColor), shape)
            .then(clickableMod),
        content = content,
    )
}

/**
 * iOS-style grouped rounded form container for BottomSheet forms.
 * Keeps every field clearly labeled even after a value is filled in.
 */
@Composable
fun GroupedFormSection(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = GlasmioTheme.colors
    val shape = remember { ContinuousRoundedRectangle(16.dp) }
    val bg = if (colors.isDark) Color.White.copy(alpha = 0.06f) else Color(0xFF0F172A).copy(alpha = 0.045f)
    val border = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color(0xFF0F172A).copy(alpha = 0.08f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(BorderStroke(0.6.dp, border), shape),
        content = content,
    )
}

@Composable
fun LabeledFormDivider() {
    val colors = GlasmioTheme.colors
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp),
        thickness = 0.5.dp,
        color = colors.separator.copy(alpha = 0.35f),
    )
}

@Composable
fun LabeledTextFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailingActionText: String? = null,
    onTrailingAction: (() -> Unit)? = null,
) {
    val colors = GlasmioTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.secondaryContent,
            )
            GlasmioTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = placeholder,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (trailingActionText != null && onTrailingAction != null) {
            Box(
                modifier = Modifier
                    .clip(ContinuousRoundedRectangle(999.dp))
                    .background(colors.accent.copy(alpha = 0.16f))
                    .clickable(onClick = onTrailingAction)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = trailingActionText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                )
            }
        }
    }
}

/** Live miniature phone preview window inside PersonalizeScreen for WYSIWYG wallpaper/opacity tuning. */
@Composable
fun WallpaperMiniPreview(
    settings: BackgroundSettings,
    hasCustomFile: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = remember { ContinuousRoundedRectangle(18.dp) }
    val border = if (isDark) Color.White.copy(alpha = 0.16f) else Color(0xFF0F172A).copy(alpha = 0.10f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(156.dp)
            .clip(shape)
            .border(BorderStroke(0.8.dp, border), shape),
    ) {
        if (hasCustomFile && settings.type == "image") {
            DecodedWallpaperImage(
                filePath = settings.uri,
                scalePercent = settings.scale,
                offsetX = settings.offsetX,
                offsetY = settings.offsetY,
                isDark = isDark,
                maxDimension = 800,
            )
        } else {
            DefaultAmbientBackdrop(isDark)
        }

        if (hasCustomFile) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            if (isDark) listOf(Color.Black.copy(alpha = 0.52f), Color.Black.copy(alpha = 0.16f), Color.Black.copy(alpha = 0.42f))
                            else listOf(Color.White.copy(alpha = 0.56f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.36f))
                        )
                    )
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (settings.type == "video") "短视频实时背景 · 预览" else "实时外观效果预览",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) Color.White else Color(0xFF0F172A),
                )
                StatusPill(
                    text = "不透明度 ${settings.uiOpacity}%",
                    containerColor = GlasmioTheme.colors.accent.copy(alpha = 0.22f),
                    contentColor = if (isDark) Color.White else GlasmioTheme.colors.accent,
                )
            }

            FrostedContentCard(
                cornerRadius = 14.dp,
                uiOpacityPercent = settings.uiOpacity,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "制冷原理 · 教4-207",
                        style = GlasmioTheme.typography.bodyMedium,
                        color = GlasmioTheme.colors.content,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "拖动下方滑块即时查看裁切与磨砂透度",
                        style = GlasmioTheme.typography.labelSmall,
                        color = GlasmioTheme.colors.secondaryContent,
                    )
                }
            }
        }
    }
}

/**
 * Clean, zero-backdrop-bleed pill button for sheets and scrollable cards.
 */
@Composable
fun FastActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    size: GlasmioButtonSize = GlasmioButtonSize.Medium,
    content: @Composable RowScope.() -> Unit,
) {
    GlasmioButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        emphasis = if (prominent) GlassEmphasis.Prominent else GlassEmphasis.Regular,
        sampleBackdrop = false,
        destructive = destructive,
        size = size,
        content = content,
    )
}

/**
 * Standard content wrapper inside GlasmioBottomSheet.
 * Applies LocalGlasmioSheetContentPadding so content ALWAYS clears the floating GlasmioSheetTopToolbar
 * and bottom navigation/gesture bar, and adds imePadding for keyboard-safe forms.
 */
@Composable
fun SheetBodyColumn(
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    horizontalPadding: Dp = 18.dp,
    verticalSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetInsets = LocalGlasmioSheetContentPadding.current
    val topPad = maxOf(sheetInsets.calculateTopPadding(), 68.dp) + 6.dp
    val bottomPad = maxOf(sheetInsets.calculateBottomPadding(), 16.dp) + 12.dp
    val scrollMod = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .then(scrollMod)
            .padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = topPad,
                bottom = bottomPad,
            ),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        content = content,
    )
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(ContinuousRoundedRectangle(999.dp))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun GlassSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = GlasmioTheme.typography.titleSmall,
        color = GlasmioTheme.colors.secondaryContent,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
fun GlassToastOverlay(
    message: String?,
    modifier: Modifier = Modifier,
) {
    if (message.isNullOrBlank()) return
    Box(
        modifier = modifier.padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassSurface(
            shape = ContinuousRoundedRectangle(999.dp),
            modifier = Modifier,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = message,
                    color = GlasmioTheme.colors.content,
                    style = GlasmioTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
