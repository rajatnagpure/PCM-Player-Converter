package com.rajatnagpure.pcmplayerconverter.ui.theme.neumorphism
import com.rajatnagpure.pcmplayerconverter.ui.components.AppText as Text

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.composed
import com.rajatnagpure.pcmplayerconverter.ui.theme.LocalNeuTheme

fun Modifier.neumorphic(
    isPressed: Boolean = false,
    cornerRadius: Dp = 16.dp
): Modifier = composed {
    val neuTheme = LocalNeuTheme.current
    val lightColor = neuTheme.lightShadow.toArgb()
    val darkColor = neuTheme.darkShadow.toArgb()
    val bgColor = neuTheme.background.toArgb()

    this.drawWithCache {
        val radius = cornerRadius.toPx()
        val lightPaint = if (!isPressed) {
            Paint().apply {
                asFrameworkPaint().apply {
                    color = bgColor
                    setShadowLayer(15f, -8f, -8f, lightColor)
                }
            }
        } else {
            null
        }
        val darkPaint = Paint().apply {
            asFrameworkPaint().apply {
                color = bgColor
                if (!isPressed) {
                    setShadowLayer(15f, 8f, 8f, darkColor)
                } else {
                    setShadowLayer(5f, 2f, 2f, darkColor)
                }
            }
        }

        onDrawBehind {
            drawIntoCanvas { canvas ->
                if (lightPaint != null) {
                    canvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, lightPaint)
                }
                canvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, darkPaint)
            }
        }
    }
}
