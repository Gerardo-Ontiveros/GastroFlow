package com.gastroflow.phone.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Palette
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Photos live in `assets/menu/<photo>`. Decoded once per file, off the main thread. */
private val photoCache = mutableMapOf<String, ImageBitmap?>()

/**
 * The dish photo at 4:3, full crop. Without a photo: the dish's initial in big Fraunces, `achiote`
 * at 40 %, on the surface (DESIGN.md section 6). Never a broken-image icon.
 */
@Composable
fun DishPhoto(photo: String, name: String, modifier: Modifier = Modifier, dimmed: Boolean = false) {
    val context = LocalContext.current
    val bitmap by produceState(photoCache[photo], photo) {
        if (photo.isBlank() || photoCache.containsKey(photo)) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                context.assets.open("menu/$photo").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            } catch (_: IOException) {
                null
            }
        }.also { photoCache[photo] = it }
    }
    Box(
        modifier
            .aspectRatio(4f / 3f)
            .background(if (Gastro.colors.isDark) Palette.carbon2 else Palette.papel),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(image, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            Text(
                name.firstOrNull()?.uppercase() ?: "·",
                style = GastroType.placeholder,
                color = Palette.achiote.copy(alpha = 0.4f),
            )
        }
        if (dimmed) Box(Modifier.matchParentSize().background(Gastro.colors.background.copy(alpha = 0.55f)))
    }
}
