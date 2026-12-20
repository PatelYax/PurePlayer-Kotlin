package com.pureplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pureplayer.PurePlayerController
import com.pureplayer.theme.PurePlayerColors
import kotlinx.coroutines.delay

/**
 * Dynamic timed action matching `TimedPlayerAction` in `PurePlayer.tsx`.
 * Provide either [startSec] (and optional [endSec]) or [secondsBeforeEnd].
 */
data class PureTimedAction(
    val id: String,
    val label: String,
    val startSec: Double? = null,
    val endSec: Double? = null,
    val secondsBeforeEnd: Double? = null,
    val onPress: (PurePlayerController) -> Unit,
)

data class PureSkipIntro(
    val startSec: Double,
    val endSec: Double,
)

internal fun resolveActiveTimedAction(
    timedActions: List<PureTimedAction>,
    skipIntro: PureSkipIntro?,
    introStartSec: Double?,
    introEndSec: Double?,
    creditsStartSec: Double?,
    hasNextEpisode: Boolean,
    positionMs: Long,
    durationMs: Long?,
    dismissedId: String?,
): PureTimedAction? {
    val posSec = positionMs / 1000.0
    val durSec = durationMs?.let { it / 1000.0 }

    val custom = timedActions.firstOrNull { action ->
        if (action.id.isBlank() || action.label.isBlank()) return@firstOrNull false
        val start = action.startSec ?: run {
            val beforeEnd = action.secondsBeforeEnd ?: return@firstOrNull false
            if (durSec == null || beforeEnd < 0.0) return@firstOrNull false
            (durSec - beforeEnd).coerceAtLeast(0.0)
        }
        val end = action.endSec
        posSec >= start && (end == null || posSec < end)
    }
    if (custom != null) {
        return if (custom.id == dismissedId) null else custom
    }

    val resolvedIntro = skipIntro ?: if (introStartSec != null && introEndSec != null) {
        PureSkipIntro(introStartSec, introEndSec)
    } else null

    if (resolvedIntro != null && posSec >= resolvedIntro.startSec && posSec < resolvedIntro.endSec) {
        if (dismissedId == "skip-intro-prop") return null
        return PureTimedAction(
            id = "skip-intro-prop",
            label = "Skip Intro",
            startSec = resolvedIntro.startSec,
            endSec = resolvedIntro.endSec,
            onPress = { it.skipIntro(resolvedIntro.endSec) },
        )
    }

    if (creditsStartSec != null && posSec >= creditsStartSec) {
        if (dismissedId == "skip-credits-prop") return null
        return PureTimedAction(
            id = "skip-credits-prop",
            label = if (hasNextEpisode) "Next Episode" else "Skip Credits",
            startSec = creditsStartSec,
            onPress = { it.skipCredits() },
        )
    }

    return null
}

fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/**
 * Animated Skip Intro / Skip Credits pill with 10-second auto-dismiss progress bar,
 * matching `SkipTimedButton` in `PurePlayer.tsx` and PurePlayer theme colors.
 */
@Composable
fun SkipTimedButton(
    label: String,
    visible: Boolean,
    isTv: Boolean,
    onPress: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PurePlayerColors.current
    val progress = remember { Animatable(0f) }
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(visible, label) {
        if (visible) {
            progress.snapTo(0f)
            if (isTv) {
                delay(40)
                try {
                    focusRequester.requestFocus()
                } catch (_: Exception) {
                }
            }
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 10_000, easing = LinearEasing),
            )
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(250)),
        exit = fadeOut(tween(350)),
        modifier = modifier,
    ) {
        val borderColor = if (isFocused) colors.focus else colors.border
        val bgColor = if (isFocused) colors.primary.copy(alpha = 0.35f) else colors.surface.copy(alpha = 0.88f)
        Box(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 132.dp)
                .height(if (isTv) 44.dp else 40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bgColor)
                .border(if (isFocused) 2.dp else 1.dp, borderColor, RoundedCornerShape(8.dp))
                .then(
                    if (isTv) {
                        Modifier
                            .focusRequester(focusRequester)
                            .onFocusChanged { isFocused = it.hasFocus }
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onPress),
        ) {
            // Glass theme-accent progress fill
            Box(
                modifier = Modifier
                    .matchParentSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.value)
                        .background(colors.accent.copy(alpha = 0.22f))
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = label,
                    color = colors.text,
                    fontSize = if (isTv) 15.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                Icon(
                    imageVector = PurePlayerIcons.Next,
                    contentDescription = null,
                    tint = colors.text,
                    modifier = Modifier.size(14.dp),
                )
            }

            // Bottom progress bar track
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.value)
                        .background(colors.accent)
                )
            }
        }
    }
}
