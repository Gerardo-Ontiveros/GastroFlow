package com.gastroflow.phone.ui.theme

import androidx.compose.material3.Typography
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
import com.gastroflow.phone.R

/*
 * DESIGN.md section 3. Three families, all OFL, in res/font/:
 * - Fraunces (variable): titles, table numbers, totals. Weight 600, SOFT 50.
 * - Manrope (variable): everything else. 400 / 600 / 700.
 * - DM Mono: order ids, times, prices on the ticket. Tabular digits.
 */

private fun fraunces(opticalSize: Float) = Font(
    R.font.fraunces,
    weight = FontWeight.SemiBold,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(600),
        FontVariation.Setting("SOFT", 50f),
        FontVariation.Setting("opsz", opticalSize),
    ),
)

/** Big optical size for numbers and big titles: finer contrast and tighter shapes. */
val FrauncesDisplay = FontFamily(fraunces(opticalSize = 72f))

/** Small optical size for 20 sp titles: sturdier, easier to read. */
val FrauncesText = FontFamily(fraunces(opticalSize = 24f))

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

/** The scale of DESIGN.md (phone column), with the same token names. */
@Immutable
object GastroType {
    val displayL = TextStyle(fontFamily = FrauncesDisplay, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.01).em, lineHeightStyle = Trim)
    val displayM = TextStyle(fontFamily = FrauncesDisplay, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, lineHeightStyle = Trim)
    val title = TextStyle(fontFamily = FrauncesText, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, lineHeightStyle = Trim)
    val body = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp, lineHeightStyle = Trim)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val label = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, lineHeightStyle = Trim)

    /** Labels in CAPITALS carry +0.08em of letter spacing (DESIGN.md). Write the text in capitals. */
    val labelCaps = label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.08.em)
    val mono = TextStyle(fontFamily = DmMono, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum", lineHeightStyle = Trim)
    val monoStrong = mono.copy(fontWeight = FontWeight.Medium)
    val button = body.copy(fontWeight = FontWeight.Bold)

    /** Notes of a dish ("sin cebolla"): body in italics (DESIGN.md section 5). */
    val note = body.copy(fontStyle = FontStyle.Italic)

    /** Hints under a field or a section: label without bold. */
    val hint = label.copy(fontWeight = FontWeight.Normal)

    /** Counters (quantity, people): DM Mono at title and display size, tabular digits. */
    val monoTitle = mono.copy(fontSize = 20.sp, lineHeight = 26.sp)
    val monoDisplay = mono.copy(fontSize = 28.sp, lineHeight = 34.sp)

    /** Price inside a button: DM Mono at body size. */
    val monoBody = monoStrong.copy(fontSize = 16.sp, lineHeight = 22.sp)

    /** The dish initial of a photo placeholder (DESIGN.md section 6). */
    val placeholder = displayL.copy(fontSize = 96.sp, lineHeight = 96.sp)

    /** The total of the bill: the biggest number of the app. */
    val total = displayL.copy(fontSize = 48.sp, lineHeight = 52.sp)
}

/** Every slot of Material's Typography points to one of our tokens: Roboto never shows up. */
val GastroTypography = Typography(
    displayLarge = GastroType.displayL,
    displayMedium = GastroType.displayL,
    displaySmall = GastroType.displayM,
    headlineLarge = GastroType.displayM,
    headlineMedium = GastroType.displayM,
    headlineSmall = GastroType.title,
    titleLarge = GastroType.title,
    titleMedium = GastroType.bodyStrong,
    titleSmall = GastroType.label,
    bodyLarge = GastroType.body,
    bodyMedium = GastroType.body,
    bodySmall = GastroType.label.copy(fontWeight = FontWeight.Normal),
    labelLarge = GastroType.button,
    labelMedium = GastroType.label,
    labelSmall = GastroType.label,
)
