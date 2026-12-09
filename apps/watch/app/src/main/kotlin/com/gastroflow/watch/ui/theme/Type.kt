package com.gastroflow.watch.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material3.Typography
import com.gastroflow.watch.R

/*
 * DESIGN.md section 3, "Watch" column. Three families, all OFL, in res/font/:
 * - Fraunces: ONLY the table number ("En el reloj no se usa Fraunces en textos largos").
 * - Manrope: all the text.
 * - DM Mono: order ids and times. Tabular digits.
 */

/** Fraunces at its biggest optical size: the table number is the hero of every task screen. */
val Fraunces = FontFamily(
    Font(
        R.font.fraunces,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(600),
            FontVariation.Setting("SOFT", 50f),
            FontVariation.Setting("opsz", 72f),
        ),
    ),
)

private fun manrope(weight: Int) = Font(
    R.font.manrope,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Manrope = FontFamily(manrope(400), manrope(600), manrope(700))

val DmMono = FontFamily(
    Font(R.font.dm_mono_regular, FontWeight.Normal),
    Font(R.font.dm_mono_medium, FontWeight.Medium),
    Font(R.font.dm_mono_italic, FontWeight.Normal, FontStyle.Italic),
)

private val Trim = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** The watch scale of DESIGN.md (displayM 24 · title 16 · body 14 · label 12 · mono 13). */
@Immutable
object GastroType {
    /** The table number on a task card of the list. */
    val displayM = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp, lineHeightStyle = Trim)

    /** Titles in Manrope: on the watch Fraunces is only for table numbers. */
    val title = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp, lineHeightStyle = Trim)
    val body = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp, lineHeightStyle = Trim)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val label = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, lineHeightStyle = Trim)

    /** Labels in CAPITALS carry +0.08em of letter spacing (DESIGN.md). Write the text in capitals. */
    val labelCaps = label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.08.em)
    val mono = TextStyle(fontFamily = DmMono, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum", lineHeightStyle = Trim)
    val monoStrong = mono.copy(fontWeight = FontWeight.Medium)

    /** Button text: one short verb, bold so it reads at a glance. */
    val button = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 18.sp, lineHeightStyle = Trim)

    /**
     * The table number of the task screen: "número de mesa ENORME" (DESIGN.md section 9). The digits
     * of Fraunces at 64 sp are ~46 dp tall: readable at arm's length while walking.
     */
    val tableNumber = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 64.sp, lineHeight = 64.sp, letterSpacing = (-0.02).em, lineHeightStyle = Trim)

    /**
     * The same hero on small watches (< 225 dp, e.g. 192 dp): 52 sp still is 3.7× the body text, and
     * it leaves room for the context line above the button. Picked by `rememberWatchSize()`.
     */
    val tableNumberCompact = tableNumber.copy(fontSize = 52.sp, lineHeight = 52.sp)

    /** The curved clock at the top (TimeText): DM Mono, like every time in the app. */
    val arc = CurvedTextStyle(fontFamily = DmMono, fontWeight = FontWeight.Medium, fontSize = 13.sp)
}

/** Every slot of Wear's Typography points to one of our tokens: Roboto/Google Sans never shows up. */
val GastroTypography = Typography(
    defaultFontFamily = Manrope,
    arcLarge = GastroType.arc,
    arcMedium = GastroType.arc,
    arcSmall = GastroType.arc,
    displayLarge = GastroType.tableNumber,
    displayMedium = GastroType.displayM,
    displaySmall = GastroType.displayM,
    titleLarge = GastroType.title,
    titleMedium = GastroType.title,
    titleSmall = GastroType.bodyStrong,
    labelLarge = GastroType.button,
    labelMedium = GastroType.button,
    labelSmall = GastroType.label,
    bodyLarge = GastroType.body,
    bodyMedium = GastroType.body,
    bodySmall = GastroType.label.copy(fontWeight = FontWeight.Normal),
    bodyExtraSmall = GastroType.label.copy(fontWeight = FontWeight.Normal),
    numeralExtraLarge = GastroType.monoStrong.copy(fontSize = 40.sp, lineHeight = 44.sp),
    numeralLarge = GastroType.monoStrong.copy(fontSize = 32.sp, lineHeight = 36.sp),
    numeralMedium = GastroType.monoStrong.copy(fontSize = 24.sp, lineHeight = 28.sp),
    numeralSmall = GastroType.monoStrong.copy(fontSize = 20.sp, lineHeight = 24.sp),
    numeralExtraSmall = GastroType.monoStrong,
)
