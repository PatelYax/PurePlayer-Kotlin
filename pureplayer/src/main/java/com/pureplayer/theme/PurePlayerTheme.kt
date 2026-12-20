package com.pureplayer.theme

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Customizable theme palette for PurePlayer (`:pureplayer`) and host apps.
 * Override any token via [PurePlayerTheme] or `PurePlayerView(colors = ...)`.
 */
@Immutable
data class PurePlayerPalette(
    val background: Color = PurePlayerColors.Background,
    val surface: Color = PurePlayerColors.Surface,
    val field: Color = PurePlayerColors.Field,
    val border: Color = PurePlayerColors.Border,
    val text: Color = PurePlayerColors.Text,
    val muted: Color = PurePlayerColors.Muted,
    val accent: Color = PurePlayerColors.Accent,
    val primary: Color = PurePlayerColors.Primary,
    val pressed: Color = PurePlayerColors.Pressed,
    val selected: Color = PurePlayerColors.Selected,
    val focus: Color = PurePlayerColors.Focus,
    val error: Color = PurePlayerColors.Error,
    val heroBg: Color = PurePlayerColors.HeroBg,
    val heroBorder: Color = PurePlayerColors.HeroBorder,
    val haloBg: Color = PurePlayerColors.HaloBg,
    val haloBorder: Color = PurePlayerColors.HaloBorder,
)

/**
 * Default PurePlayer color tokens matching `src/theme.ts`.
 */
object PurePlayerColors {
    val Background = Color(0xFF070B13)
    val Surface = Color(0xFF101A2B)
    val Field = Color(0xFF090F1B)
    val Border = Color(0xFF354863)
    val Text = Color(0xFFF6F8FF)
    val Muted = Color(0xFFB4C3DA)
    val Accent = Color(0xFF84BCFF)
    val Primary = Color(0xFF1758D4)
    val Pressed = Color(0x26FFFFFF)
    val Selected = Color(0x14FFFFFF)
    val Focus = Color(0xFFB9DCFF)
    val Error = Color(0xFFFFB4AB)
    val HeroBg = Color(0xFF101F39)
    val HeroBorder = Color(0xFF274266)
    val HaloBg = Color(0xFF183057)
    val HaloBorder = Color(0xFF365D91)

    val current: PurePlayerPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalPurePlayerColors.current
}

val LocalPurePlayerColors = staticCompositionLocalOf { PurePlayerPalette() }

@Composable
fun PurePlayerTheme(
    colors: PurePlayerPalette = PurePlayerPalette(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalPurePlayerColors provides colors) {
        content()
    }
}

fun isTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}
