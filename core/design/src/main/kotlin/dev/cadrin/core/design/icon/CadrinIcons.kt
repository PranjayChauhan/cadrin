package dev.cadrin.core.design.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Original 24dp geometric line icon set for Cadrin.
 * Uniform 1.75dp strokes, chamfered hardware corners, butt caps, zero copied third-party assets.
 */
object CadrinIcons {
    private val stroke = SolidColor(Color.Black)

    val Watch: ImageVector by lazy {
        icon("Watch") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                // Circular bezel
                moveTo(12f, 5.5f)
                arcToRelative(6.5f, 6.5f, 0f, true, true, -0.01f, 0f)
                // Top and bottom strap lugs
                moveTo(9f, 5.8f); lineTo(9.8f, 2.5f); lineTo(14.2f, 2.5f); lineTo(15f, 5.8f)
                moveTo(9f, 18.2f); lineTo(9.8f, 21.5f); lineTo(14.2f, 21.5f); lineTo(15f, 18.2f)
                // Side crown at 2 o'clock
                moveTo(18.5f, 10.5f); lineTo(20.2f, 10.5f); lineTo(20.2f, 13.5f); lineTo(18.5f, 13.5f)
                // Hands
                moveTo(12f, 9f); lineTo(12f, 12f); lineTo(14.6f, 13.5f)
            }
        }
    }

    val Store: ImageVector by lazy {
        icon("Store") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                // 2x2 chamfered instrument grid
                moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
                moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
                moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
                moveTo(14f, 14f); lineTo(20f, 14f); lineTo(20f, 20f); lineTo(14f, 20f); close()
            }
        }
    }

    val Studio: ImageVector by lazy {
        icon("Studio") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                // Outer instrument dial frame with crosshair ticks
                moveTo(12f, 4f)
                arcToRelative(8f, 8f, 0f, true, true, -0.01f, 0f)
                moveTo(12f, 2f); lineTo(12f, 5f)
                moveTo(12f, 19f); lineTo(12f, 22f)
                moveTo(2f, 12f); lineTo(5f, 12f)
                moveTo(19f, 12f); lineTo(22f, 12f)
                moveTo(12f, 10f)
                arcToRelative(2f, 2f, 0f, true, true, -0.01f, 0f)
            }
        }
    }

    val AiHub: ImageVector by lazy {
        icon("AiHub") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                // Geometric signal diamond + orbital nodes
                moveTo(12f, 3.5f); lineTo(20.5f, 12f); lineTo(12f, 20.5f); lineTo(3.5f, 12f); close()
                moveTo(12f, 8.5f); lineTo(15.5f, 12f); lineTo(12f, 15.5f); lineTo(8.5f, 12f); close()
            }
        }
    }

    val Bluetooth: ImageVector by lazy {
        icon("Bluetooth") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(7f, 7.5f); lineTo(17f, 16.5f); lineTo(12f, 20.5f); lineTo(12f, 3.5f); lineTo(17f, 7.5f); lineTo(7f, 16.5f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        icon("Shield") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(12f, 3f); lineTo(19f, 6f); lineTo(19f, 12f)
                curveTo(19f, 16.5f, 15.8f, 19.6f, 12f, 21f)
                curveTo(8.2f, 19.6f, 5f, 16.5f, 5f, 12f)
                lineTo(5f, 6f); close()
                moveTo(9.2f, 12f); lineTo(11.2f, 14f); lineTo(15.2f, 9.8f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(19f, 12f)
                arcToRelative(7f, 7f, 0f, true, true, -2.05f, -4.95f)
                moveTo(19f, 4.5f); lineTo(19f, 8.5f); lineTo(15f, 8.5f)
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(5f, 12.5f); lineTo(9.8f, 17.2f); lineTo(19f, 7.5f)
            }
        }
    }

    val Alert: ImageVector by lazy {
        icon("Alert") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(12f, 3.5f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); close()
                moveTo(12f, 9.5f); lineTo(12f, 14f)
                moveTo(12f, 16.2f); lineTo(12f, 17.4f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        icon("Bolt") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(13.5f, 3f); lineTo(6.5f, 13f); lineTo(12f, 13f); lineTo(10.5f, 21f); lineTo(17.5f, 11f); lineTo(12f, 11f); close()
            }
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(4f, 6.5f); lineTo(20f, 6.5f)
                moveTo(9f, 6.5f); lineTo(9.8f, 3.8f); lineTo(14.2f, 3.8f); lineTo(15f, 6.5f)
                moveTo(6.5f, 6.5f); lineTo(7.5f, 20.5f); lineTo(16.5f, 20.5f); lineTo(17.5f, 6.5f)
                moveTo(10.2f, 10.5f); lineTo(10.2f, 16.5f)
                moveTo(13.8f, 10.5f); lineTo(13.8f, 16.5f)
            }
        }
    }

    val Grid: ImageVector by lazy {
        icon("Grid") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
                moveTo(12f, 4f); lineTo(12f, 20f)
                moveTo(4f, 12f); lineTo(20f, 12f)
            }
        }
    }

    val Crown: ImageVector by lazy {
        icon("Crown") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(8f, 4f); lineTo(16f, 4f); lineTo(16f, 20f); lineTo(8f, 20f); close()
                moveTo(8f, 8f); lineTo(16f, 8f)
                moveTo(8f, 12f); lineTo(16f, 12f)
                moveTo(8f, 16f); lineTo(16f, 16f)
            }
        }
    }

    val Mic: ImageVector by lazy {
        icon("Mic") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 12.5f); lineTo(9f, 12.5f); close()
                moveTo(6f, 11.5f); lineTo(6f, 14f); lineTo(8.5f, 16.5f); lineTo(15.5f, 16.5f); lineTo(18f, 14f); lineTo(18f, 11.5f)
                moveTo(12f, 16.5f); lineTo(12f, 20.5f)
                moveTo(8.5f, 20.5f); lineTo(15.5f, 20.5f)
            }
        }
    }

    val Send: ImageVector by lazy {
        icon("Send") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(3.5f, 11.5f); lineTo(20.5f, 4f); lineTo(15.5f, 20.5f); lineTo(11f, 14f); close()
                moveTo(11f, 14f); lineTo(20.5f, 4f)
            }
        }
    }

    val Laptop: ImageVector by lazy {
        icon("Laptop") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(4.5f, 5f); lineTo(19.5f, 5f); lineTo(19.5f, 15.5f); lineTo(4.5f, 15.5f); close()
                moveTo(2.5f, 19f); lineTo(21.5f, 19f)
                moveTo(8f, 9f); lineTo(10.5f, 11f); lineTo(8f, 13f)
                moveTo(12.5f, 13f); lineTo(16f, 13f)
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(6f, 6f); lineTo(18f, 18f)
                moveTo(18f, 6f); lineTo(6f, 18f)
            }
        }
    }

    val ExternalLink: ImageVector by lazy {
        icon("ExternalLink") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(13.5f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 10.5f)
                moveTo(11f, 13f); lineTo(19.5f, 4.5f)
                moveTo(17.5f, 13.5f); lineTo(17.5f, 19.5f); lineTo(4.5f, 19.5f); lineTo(4.5f, 6.5f); lineTo(10.5f, 6.5f)
            }
        }
    }

    val Stop: ImageVector by lazy {
        icon("Stop") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
            }
        }
    }

    val Navigation: ImageVector by lazy {
        icon("Navigation") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(12f, 3.5f); lineTo(19.5f, 20f); lineTo(12f, 16f); lineTo(4.5f, 20f); close()
            }
        }
    }

    val ChatBubble: ImageVector by lazy {
        icon("ChatBubble") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 16f); lineTo(10f, 16f); lineTo(5f, 20f); lineTo(5f, 16f); lineTo(4f, 16f); close()
                moveTo(8f, 9.5f); lineTo(16f, 9.5f)
                moveTo(8f, 12.5f); lineTo(13.5f, 12.5f)
            }
        }
    }

    val Music: ImageVector by lazy {
        icon("Music") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(9f, 17f)
                arcToRelative(2.2f, 2.2f, 0f, true, true, -0.01f, 0f)
                moveTo(18f, 15.5f)
                arcToRelative(2.2f, 2.2f, 0f, true, true, -0.01f, 0f)
                moveTo(11.2f, 17f); lineTo(11.2f, 5.5f); lineTo(20.2f, 4f); lineTo(20.2f, 15.5f)
                moveTo(11.2f, 9.2f); lineTo(20.2f, 7.7f)
            }
        }
    }

    val Weather: ImageVector by lazy {
        icon("Weather") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(12f, 7.5f)
                arcToRelative(4.5f, 4.5f, 0f, true, true, -0.01f, 0f)
                moveTo(12f, 2.5f); lineTo(12f, 5f)
                moveTo(12f, 19f); lineTo(12f, 21.5f)
                moveTo(2.5f, 12f); lineTo(5f, 12f)
                moveTo(19f, 12f); lineTo(21.5f, 12f)
                moveTo(5.3f, 5.3f); lineTo(7.1f, 7.1f)
                moveTo(16.9f, 16.9f); lineTo(18.7f, 18.7f)
                moveTo(18.7f, 5.3f); lineTo(16.9f, 7.1f)
                moveTo(7.1f, 16.9f); lineTo(5.3f, 18.7f)
            }
        }
    }

    val Gamepad: ImageVector by lazy {
        icon("Gamepad") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(3.5f, 8f); lineTo(20.5f, 8f); lineTo(20.5f, 17f); lineTo(3.5f, 17f); close()
                moveTo(8f, 10.5f); lineTo(8f, 14.5f)
                moveTo(6f, 12.5f); lineTo(10f, 12.5f)
                moveTo(15f, 11.5f); lineTo(16.2f, 11.5f)
                moveTo(17.5f, 13.5f); lineTo(18.7f, 13.5f)
            }
        }
    }

    val Download: ImageVector by lazy {
        icon("Download") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(12f, 4f); lineTo(12f, 15.5f)
                moveTo(7.5f, 11.5f); lineTo(12f, 16f); lineTo(16.5f, 11.5f)
                moveTo(4.5f, 19.5f); lineTo(19.5f, 19.5f)
            }
        }
    }

    val Sun: ImageVector by lazy {
        icon("Sun") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(12f, 8f)
                arcToRelative(4f, 4f, 0f, true, true, -0.01f, 0f)
                moveTo(12f, 3f); lineTo(12f, 5.5f)
                moveTo(12f, 18.5f); lineTo(12f, 21f)
                moveTo(3f, 12f); lineTo(5.5f, 12f)
                moveTo(18.5f, 12f); lineTo(21f, 12f)
            }
        }
    }

    val Moon: ImageVector by lazy {
        icon("Moon") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(19.5f, 14.5f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, -10f, -10f)
                arcToRelative(6f, 6f, 0f, false, false, 10f, 10f)
                close()
            }
        }
    }

    val Play: ImageVector by lazy {
        icon("Play") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(7f, 5f); lineTo(19f, 12f); lineTo(7f, 19f); close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(8f, 5f); lineTo(8f, 19f)
                moveTo(16f, 5f); lineTo(16f, 19f)
            }
        }
    }

    val SkipNext: ImageVector by lazy {
        icon("SkipNext") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(5f, 6f); lineTo(14.5f, 12f); lineTo(5f, 18f); close()
                moveTo(18f, 6f); lineTo(18f, 18f)
            }
        }
    }

    val SkipPrev: ImageVector by lazy {
        icon("SkipPrev") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(19f, 6f); lineTo(9.5f, 12f); lineTo(19f, 18f); close()
                moveTo(6f, 6f); lineTo(6f, 18f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack") {
            path(stroke = stroke, strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter) {
                moveTo(19f, 12f); lineTo(5.5f, 12f)
                moveTo(11.5f, 6f); lineTo(5.5f, 12f); lineTo(11.5f, 18f)
            }
        }
    }

    private inline fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()
}
