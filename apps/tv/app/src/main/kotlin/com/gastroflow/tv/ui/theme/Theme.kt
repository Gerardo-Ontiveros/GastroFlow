package com.gastroflow.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/** Dark theme with high contrast, to be read from 3 meters away. */
object GastroColors {
    val Background = Color(0xFF0E1116)
    val Surface = Color(0xFF1A1F27)
    val SurfaceHigh = Color(0xFF252B35)
    val OnSurface = Color(0xFFF5F7FA)
    val Muted = Color(0xFFB4BCC8)
    val Brand = Color(0xFFFF8A3D)
    val Ok = Color(0xFF3DDC84)
    val Warn = Color(0xFFFFC53D)
    val Late = Color(0xFFFF5252)
    val LateSurface = Color(0xFF4A1A1E)
    val Focus = Color(0xFFFFFFFF)
}

/** Fixed sizes (sp), larger than the phone defaults. */
object GastroText {
    // A TV counts about 960 x 540 dp, so these are smaller than they look on a phone.
    val Title = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold)
    val Header = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold)
    val CardId = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold)
    val Item = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontSize = 15.sp)
    val Timer = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold)
    val Clock = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun GastroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = GastroColors.Brand,
            onPrimary = GastroColors.Background,
            surface = GastroColors.Surface,
            onSurface = GastroColors.OnSurface,
            background = GastroColors.Background,
            onBackground = GastroColors.OnSurface,
            error = GastroColors.Late,
        ),
    ) {
        // Text outside a Surface would otherwise be black on our dark background.
        CompositionLocalProvider(LocalContentColor provides GastroColors.OnSurface, content = content)
    }
}
