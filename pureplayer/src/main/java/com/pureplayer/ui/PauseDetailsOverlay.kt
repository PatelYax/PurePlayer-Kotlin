package com.pureplayer.ui

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pureplayer.theme.PurePlayerColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

data class PauseMetadata(
    val name: String? = null,
    @DrawableRes val imageResId: Int? = null,
    val imageUrl: String? = null,
    val detailLine: String? = null,
    val description: String? = null,
)

@Composable
internal fun rememberNetworkBitmap(url: String?): ImageBitmap? {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        bitmap = withContext(Dispatchers.IO) {
            try {
                URL(url).openStream().use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            } catch (_: Exception) {
                null
            }
        }
    }
    return bitmap
}

/**
 * Port of `PauseDetails.tsx` — displays poster artwork (resource or URL), title, metadata line,
 * and description when paused.
 */
@Composable
fun PauseDetailsOverlay(
    metadata: PauseMetadata,
    visible: Boolean,
    isTv: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PurePlayerColors.current
    val focusRequester = remember { FocusRequester() }
    val networkBitmap = rememberNetworkBitmap(metadata.imageUrl)

    LaunchedEffect(visible) {
        if (visible && isTv) {
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 6 },
        exit = fadeOut(),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.96f),
                            Color.Black.copy(alpha = 0.52f),
                            Color.Transparent,
                        )
                    )
                )
                .then(
                    if (isTv && visible) {
                        Modifier
                            .focusRequester(focusRequester)
                            .focusable()
                            .onKeyEvent { event ->
                                if (event.type == KeyEventType.KeyUp &&
                                    event.key != Key.VolumeUp &&
                                    event.key != Key.VolumeDown &&
                                    event.key != Key.VolumeMute
                                ) {
                                    onDismiss()
                                    true
                                } else {
                                    false
                                }
                            }
                    } else {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                    }
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = if (isTv) 48.dp else 28.dp, vertical = if (isTv) 44.dp else 28.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                val artModifier = Modifier
                    .width(if (isTv) 200.dp else 150.dp)
                    .height(if (isTv) 112.dp else 84.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))

                when {
                    networkBitmap != null -> {
                        Image(
                            bitmap = networkBitmap,
                            contentDescription = metadata.name ?: "Poster",
                            contentScale = ContentScale.Fit,
                            modifier = artModifier,
                        )
                    }
                    metadata.imageResId != null -> {
                        Image(
                            painter = painterResource(id = metadata.imageResId),
                            contentDescription = metadata.name ?: "Poster",
                            contentScale = ContentScale.Fit,
                            modifier = artModifier,
                        )
                    }
                }

                if (!metadata.name.isNullOrBlank()) {
                    Text(
                        text = metadata.name,
                        color = colors.text,
                        fontSize = if (isTv) 36.sp else 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!metadata.detailLine.isNullOrBlank()) {
                    Text(
                        text = metadata.detailLine,
                        color = colors.accent,
                        fontSize = if (isTv) 18.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!metadata.description.isNullOrBlank()) {
                    Text(
                        text = metadata.description,
                        color = colors.muted,
                        fontSize = if (isTv) 19.sp else 15.sp,
                        lineHeight = if (isTv) 26.sp else 20.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(if (isTv) 0.55f else 0.85f),
                    )
                }
            }
        }
    }
}
