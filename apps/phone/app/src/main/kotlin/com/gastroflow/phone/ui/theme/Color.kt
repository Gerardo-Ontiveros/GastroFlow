package com.gastroflow.phone.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.TableStatus

/** The tokens of DESIGN.md section 2, with the same names. No other color is used in the app. */
object Palette {
    // Base
    val noche = Color(0xFF14110F)
    val carbon = Color(0xFF1F1A17)
    val carbon2 = Color(0xFF2A231F)
    val hairline = Color(0xFF3A302A)
    val masa = Color(0xFFF3EADF)
    val masaMuted = Color(0xFFB8AA9A)
    val tinta = Color(0xFF1E1915)
    val tintaMuted = Color(0xFF6E6258)
    val papel = Color(0xFFFBF6EF)
    val hairlineLight = Color(0xFFE4D8CA)

    // Accents
    val achiote = Color(0xFFD9623B)
    val maiz = Color(0xFFE8B04A)
    val agave = Color(0xFF7FA88A)
    val chile = Color(0xFFD64545)
    val azulTalavera = Color(0xFF4F7CAC)

    /** The only shadow: dialogs, `#000` at 30 % with blur 24 (DESIGN.md section 4). */
    val shadow = Color(0x4D000000)
}

/**
 * What each role of the UI uses, for the light theme (salón, default) or the dark one (TV tokens).
 *
 * Contrast (WCAG AA, 4.5:1): accents are NOT used as text on light surfaces (achiote on papel is
 * 3.4:1). They go in bars, rings, dots and icons; the text next to them is [text].
 */
@Immutable
data class GastroColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val hairline: Color,
    val text: Color,
    val textMuted: Color,
    /** Text on top of an accent fill (primary button, `maiz` chip): noche gives 5.2:1 on achiote. */
    val onAccent: Color,
    val isDark: Boolean,
) {
    val brand: Color get() = Palette.achiote
    val delivered: Color get() = textMuted
}

val LightColors = GastroColors(
    background = Palette.masa,
    surface = Palette.papel,
    surfaceRaised = Palette.masa,
    hairline = Palette.hairlineLight,
    text = Palette.tinta,
    textMuted = Palette.tintaMuted,
    onAccent = Palette.noche,
    isDark = false,
)

val DarkColors = GastroColors(
    background = Palette.noche,
    surface = Palette.carbon,
    surfaceRaised = Palette.carbon2,
    hairline = Palette.hairline,
    text = Palette.masa,
    textMuted = Palette.masaMuted,
    onAccent = Palette.noche,
    isDark = true,
)

val LocalGastroColors = staticCompositionLocalOf { LightColors }

/** DESIGN.md section 2, "Estados": the same color in every app. */
fun GastroColors.statusColor(status: OrderStatus): Color = when (status) {
    OrderStatus.PENDING -> Palette.maiz
    OrderStatus.PREPARING -> Palette.achiote
    OrderStatus.READY -> Palette.agave
    OrderStatus.DELIVERED -> delivered
    OrderStatus.CANCELLED -> Palette.chile.copy(alpha = 0.6f)
}

fun tableColor(status: TableStatus): Color = when (status) {
    TableStatus.FREE -> Palette.agave
    TableStatus.OCCUPIED -> Palette.achiote
    TableStatus.AWAITING_BILL -> Palette.maiz
}
