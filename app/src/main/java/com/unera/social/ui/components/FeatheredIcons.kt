package com.unera.social.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Shared custom vector icons for Feathered to guarantee consistent visual weight
 * and geometry across every screen.
 */
object FeatheredIcons {

    /**
     * Clean, bold, left-facing chevron ("<") with no horizontal shaft.
     * Optically centered within a 24x24 viewport with a thick rounded stroke
     * so it remains crisp, prominent, and consistent across all screen sizes.
     */
    val BackChevron: ImageVector by lazy {
        ImageVector.Builder(
            name = "Feathered.BackChevron",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 3.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15.2f, 4.8f)
                lineTo(8.0f, 12.0f)
                lineTo(15.2f, 19.2f)
            }
        }.build()
    }
}
