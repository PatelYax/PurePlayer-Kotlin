package com.pureplayer.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private const val PREFS_NAME = "pureplayer_prefs"
private const val KEY_BRIGHTNESS = "last_brightness"
private const val MIN_BRIGHTNESS = 0.01f

fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun readSystemBrightness(context: Context, activity: Activity?): Float {
    val winBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
    if (winBrightness in MIN_BRIGHTNESS..1f) return winBrightness
    return try {
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        (raw / 255f).coerceIn(MIN_BRIGHTNESS, 1f)
    } catch (_: Exception) {
        0.5f
    }
}

/**
 * Reads/persists last brightness in SharedPreferences (falling back to current system brightness)
 * and applies it to WindowManager.LayoutParams.
 */
@Composable
fun rememberBrightnessController(enabled: Boolean): Pair<Float, (Float) -> Unit> {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val prefs = remember(context) { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    var brightness by remember {
        mutableFloatStateOf(
            prefs.getFloat(KEY_BRIGHTNESS, -1f).takeIf { it in MIN_BRIGHTNESS..1f }
                ?: readSystemBrightness(context, activity)
        )
    }

    DisposableEffect(enabled, activity) {
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE

        if (enabled && window != null) {
            val saved = prefs.getFloat(KEY_BRIGHTNESS, -1f)
            if (saved in MIN_BRIGHTNESS..1f) {
                brightness = saved
                window.attributes = window.attributes.apply { screenBrightness = saved }
            }
        }

        val observer = if (enabled && window != null) {
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    val sys = readSystemBrightness(context, null)
                    brightness = sys
                    prefs.edit().remove(KEY_BRIGHTNESS).apply()
                    window.attributes = window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
            }.also { obs ->
                runCatching {
                    context.contentResolver.registerContentObserver(
                        Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                        false,
                        obs,
                    )
                }
            }
        } else null

        onDispose {
            observer?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
            if (enabled && window != null) {
                window.attributes = window.attributes.apply {
                    screenBrightness = originalBrightness
                }
            }
        }
    }

    val updateBrightness: (Float) -> Unit = { newLevel ->
        val clamped = newLevel.coerceIn(MIN_BRIGHTNESS, 1f)
        brightness = clamped
        prefs.edit().putFloat(KEY_BRIGHTNESS, clamped).apply()
        activity?.window?.let { win ->
            win.attributes = win.attributes.apply { screenBrightness = clamped }
        }
    }

    return brightness to updateBrightness
}

/**
 * Locks landscape on mobile playback start and restores orientation on exit; no-op on TV.
 */
@Composable
fun PlaybackOrientationEffect(
    isTv: Boolean,
    autoRotate: Boolean,
    videoWidth: Int,
    videoHeight: Int,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    DisposableEffect(isTv, activity) {
        val original = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (!isTv && activity != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            if (!isTv && activity != null) {
                activity.requestedOrientation = original
            }
        }
    }

    LaunchedEffect(isTv, autoRotate, videoWidth, videoHeight, activity) {
        if (!isTv && autoRotate && activity != null && videoWidth > 0 && videoHeight > 0) {
            activity.requestedOrientation = if (videoHeight > videoWidth) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }
}
