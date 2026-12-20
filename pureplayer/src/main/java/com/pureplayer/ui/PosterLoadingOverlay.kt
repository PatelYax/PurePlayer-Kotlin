package com.pureplayer.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pureplayer.theme.PurePlayerColors

/**
 * Port of the GTA-style initial poster loading overlay (`isPosterLoading`) in `PurePlayer.tsx`.
 */
@Composable
fun PosterLoadingOverlay(
    @DrawableRes posterResId: Int? = null,
    posterUrl: String? = null,
    title: String,
    subtitle: String,
    showPosterAccentBar: Boolean = true,
    hideBackButton: Boolean = false,
    isTv: Boolean = false,
    onBack: () -> Unit,
) {
    val colors = PurePlayerColors.current
    val networkBitmap = rememberNetworkBitmap(posterUrl)
    val transition = rememberInfiniteTransition(label = "posterLoading")
    val zoom by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(6000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "zoom",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    val edge = if (isTv) 24.dp else 14.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            networkBitmap != null -> {
                Image(
                    bitmap = networkBitmap,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(zoom),
                )
            }
            posterResId != null -> {
                Image(
                    painter = painterResource(id = posterResId),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(zoom),
                )
            }
        }

        // Cinematic Vignette Shade
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.82f),
                        0.25f to Color.Black.copy(alpha = 0.20f),
                        0.60f to Color.Black.copy(alpha = 0.45f),
                        1f to Color.Black.copy(alpha = 0.96f),
                    )
                )
        )

        // Breathing glow layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(pulse * 0.25f)
                .background(colors.accent.copy(alpha = 0.18f))
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(edge),
        ) {
            if (!hideBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    Icon(
                        imageVector = PurePlayerIcons.BackArrow,
                        contentDescription = "Back",
                        tint = colors.text.copy(alpha = 0.85f),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (showPosterAccentBar) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(if (isTv) 34.dp else 26.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(colors.accent)
                        )
                    }
                    if (title.isNotBlank()) {
                        Text(
                            text = title.uppercase(),
                            color = colors.text,
                            fontSize = if (isTv) 30.sp else 22.sp,
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle.uppercase(),
                        color = colors.muted,
                        fontSize = if (isTv) 16.sp else 13.sp,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .width(140.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.2f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(pulse)
                            .background(colors.accent)
                    )
                }
            }
        }
    }
}
