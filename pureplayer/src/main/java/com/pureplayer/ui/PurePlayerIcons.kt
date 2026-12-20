package com.pureplayer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Exact 24x24 vector icons matching `icons` in `PurePlayer.tsx`.
 */
object PurePlayerIcons {

    private fun strokeIcon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = PathParser().parsePathString(pathData).toNodes(),
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    private fun fillIcon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = PathParser().parsePathString(pathData).toNodes(),
                pathFillType = PathFillType.NonZero,
                fill = SolidColor(Color.White),
            )
        }.build()

    val BackArrow: ImageVector by lazy { strokeIcon("BackArrow", "M19 12 H5 M12 5 L5 12 L12 19") }
    val Play: ImageVector by lazy { fillIcon("Play", "M7 5 L19 12 L7 19 Z") }
    val Pause: ImageVector by lazy { fillIcon("Pause", "M7 5 H10 V19 H7 Z M14 5 H17 V19 H14 Z") }
    val BackwardChevrons: ImageVector by lazy { strokeIcon("BackwardChevrons", "M11 5 L4 12 L11 19 M20 5 L13 12 L20 19") }
    val ForwardChevrons: ImageVector by lazy { strokeIcon("ForwardChevrons", "M4 5 L11 12 L4 19 M13 5 L20 12 L13 19") }
    val Brightness: ImageVector by lazy { strokeIcon("Brightness", "M16 12 A4 4 0 1 1 8 12 A4 4 0 1 1 16 12 Z M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M5 5 L6.5 6.5 M17.5 17.5 L19 19 M5 19 L6.5 17.5 M17.5 6.5 L19 5") }
    val Previous: ImageVector by lazy { strokeIcon("Previous", "M5 5 V19 M19 5 L8 12 L19 19 Z") }
    val Next: ImageVector by lazy { strokeIcon("Next", "M19 5 V19 M5 5 L16 12 L5 19 Z") }
    val Subtitles: ImageVector by lazy { strokeIcon("Subtitles", "M3 5 H21 V17 H13 L9 20 V17 H3 Z M6 9 H11 M13 9 H18 M6 13 H14 M16 13 H18") }
    val Audio: ImageVector by lazy { strokeIcon("Audio", "M9 18 V5 L20 3 V16 M9 9 L20 7 M9 18 A3 3 0 1 1 3 18 A3 3 0 1 1 9 18 Z M20 16 A3 3 0 1 1 14 16 A3 3 0 1 1 20 16 Z") }
    val Quality: ImageVector by lazy { strokeIcon("Quality", "M3 4 H21 V17 H3 Z M8 21 H16 M12 17 V21 M7 13 V11 M12 13 V9 M17 13 V7") }
    val Speed: ImageVector by lazy { strokeIcon("Speed", "M12 13 L16 9 M4.9 19.1 A10 10 0 1 1 19.1 19.1 M12 4 V6 M4 12 H6 M18 12 H20") }
    val Lock: ImageVector by lazy { strokeIcon("Lock", "M7 11 V7 A5 5 0 0 1 17 7 V11 M5 11 H19 V21 H5 Z") }
    val LockOpen: ImageVector by lazy { strokeIcon("LockOpen", "M7 11 V7 A5 5 0 0 1 16.9 6 M5 11 H19 V21 H5 Z") }
}
