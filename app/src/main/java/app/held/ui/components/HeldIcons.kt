package app.held.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom crisp 24dp iconography for Held v3.0 — zero dependency bloat, distinct visual
 * vocabulary for Timeline, Action Queue, Network Map, Rules Engine, and Shift Mode.
 */
object HeldIcons {
    val RadarMap: ImageVector by lazy {
        icon("RadarMap") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Outer ring
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, true, false, 21f, 12f)
                arcTo(9f, 9f, 0f, false, false, 12f, 3f)
                // Inner node ring
                moveTo(12f, 8f)
                arcTo(4f, 4f, 0f, true, false, 16f, 12f)
                arcTo(4f, 4f, 0f, false, false, 12f, 8f)
                // Signal ray
                moveTo(12f, 12f)
                lineTo(18.5f, 5.5f)
            }
        }
    }

    val BoltRules: ImageVector by lazy {
        icon("BoltRules") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(13f, 2.5f)
                lineTo(5.5f, 13.5f)
                horizontalLineTo(12f)
                lineTo(11f, 21.5f)
                lineTo(18.5f, 10.5f)
                horizontalLineTo(12f)
                close()
            }
        }
    }

    val ClockSnooze: ImageVector by lazy {
        icon("ClockSnooze") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, false, 20.5f, 12f)
                arcTo(8.5f, 8.5f, 0f, false, false, 12f, 3.5f)
                moveTo(12f, 7.5f)
                verticalLineTo(12f)
                lineTo(15.2f, 13.8f)
            }
        }
    }

    val CopyDoc: ImageVector by lazy {
        icon("CopyDoc") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 9f)
                horizontalLineTo(19f)
                verticalLineTo(20f)
                horizontalLineTo(9f)
                close()
                moveTo(15f, 9f)
                verticalLineTo(5f)
                horizontalLineTo(5f)
                verticalLineTo(16f)
                horizontalLineTo(9f)
            }
        }
    }

    val DriveShift: ImageVector by lazy {
        icon("DriveShift") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, true, false, 21f, 12f)
                arcTo(9f, 9f, 0f, false, false, 12f, 3f)
                moveTo(4.5f, 11.5f)
                horizontalLineTo(19.5f)
                moveTo(12f, 11.5f)
                verticalLineTo(20.5f)
            }
        }
    }

    val AiSpark: ImageVector by lazy {
        icon("AiSpark") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Primary 4-point editorial diamond star
                moveTo(11f, 2.5f)
                quadTo(11f, 10.5f, 19f, 10.5f)
                quadTo(11f, 10.5f, 11f, 18.5f)
                quadTo(11f, 10.5f, 3f, 10.5f)
                quadTo(11f, 10.5f, 11f, 2.5f)
                close()
                // Secondary precision spark
                moveTo(18.5f, 15.5f)
                verticalLineTo(20.5f)
                moveTo(16f, 18f)
                horizontalLineTo(21f)
            }
        }
    }

    val SweepShade: ImageVector by lazy {
        icon("SweepShade") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(7f, 12f)
                horizontalLineTo(17f)
                moveTo(10f, 17f)
                horizontalLineTo(14f)
            }
        }
    }

    val MapPin: ImageVector by lazy {
        icon("MapPin") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 21f)
                curveTo(12f, 21f, 18.5f, 14.5f, 18.5f, 9.8f)
                arcTo(6.5f, 6.5f, 0f, true, false, 5.5f, 9.8f)
                curveTo(5.5f, 14.5f, 12f, 21f, 12f, 21f)
                close()
                moveTo(12f, 7.5f)
                arcTo(2.2f, 2.2f, 0f, true, false, 12f, 11.9f)
                arcTo(2.2f, 2.2f, 0f, true, false, 12f, 7.5f)
            }
        }
    }

    val Speaker: ImageVector by lazy {
        icon("Speaker") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 9.5f)
                horizontalLineTo(8f)
                lineTo(13f, 5.5f)
                verticalLineTo(18.5f)
                lineTo(8f, 14.5f)
                horizontalLineTo(4f)
                close()
                moveTo(16.5f, 9f)
                curveTo(18f, 10.5f, 18f, 13.5f, 16.5f, 15f)
                moveTo(19f, 6.8f)
                curveTo(21.5f, 9.6f, 21.5f, 14.4f, 19f, 17.2f)
            }
        }
    }

    val ShieldCheck: ImageVector by lazy {
        icon("ShieldCheck") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                lineTo(19.5f, 6f)
                verticalLineTo(11.5f)
                curveTo(19.5f, 16.2f, 16.3f, 19.6f, 12f, 21f)
                curveTo(7.7f, 19.6f, 4.5f, 16.2f, 4.5f, 11.5f)
                verticalLineTo(6f)
                close()
                moveTo(9f, 12f)
                lineTo(11.2f, 14.2f)
                lineTo(15.5f, 9.8f)
            }
        }
    }

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()
}
