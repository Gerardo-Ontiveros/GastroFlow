package com.gastroflow.phone.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.gastroflow.phone.ui.theme.Gastro
import kotlin.random.Random

private const val TILE = 128

/** Average opacity of the noise: 3 % (DESIGN.md section 4, "Textura"). */
private const val GRAIN_OPACITY = 0.03f

/** A tile of random dots of [color]; each pixel has a random alpha (0–255, mean ≈ 50 %). */
private fun noiseTile(color: Int): ImageBitmap {
    val random = Random(seed = 7) // fixed seed: the same grain on every launch and screenshot
    val rgb = color and 0x00FFFFFF
    val pixels = IntArray(TILE * TILE) { (random.nextInt(256) shl 24) or rgb }
    return Bitmap.createBitmap(pixels, TILE, TILE, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Subtle grain over the background, so `papel`/`noche` do not look flat and digital.
 * The dots are `tinta` on light and `masa` on dark.
 */
@Composable
fun Modifier.grain(): Modifier {
    val colors = Gastro.colors
    val brush = remember(colors.isDark) {
        ShaderBrush(ImageShader(noiseTile(colors.text.toArgb()), TileMode.Repeated, TileMode.Repeated))
    }
    // Mean alpha of the tile is 0.5, so draw it at 2 × 3 % to average 3 %.
    return drawBehind { drawRect(brush, alpha = GRAIN_OPACITY * 2) }
}
