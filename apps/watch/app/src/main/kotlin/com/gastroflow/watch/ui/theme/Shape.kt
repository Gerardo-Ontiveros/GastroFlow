package com.gastroflow.watch.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Shapes

/**
 * DESIGN.md section 4: cards 20 · chips and buttons 12 · dialogs 28 · pills 999.
 * The only exception is Wear's EdgeButton: its shape follows the curve of the screen and is fixed.
 */
object GastroShapes {
    val card = RoundedCornerShape(20.dp)
    val chip = RoundedCornerShape(12.dp)
    val button = RoundedCornerShape(12.dp)
    val dialog = RoundedCornerShape(28.dp)
    val pill = CircleShape
}

val GastroWearShapes = Shapes(
    extraSmall = GastroShapes.chip,
    small = GastroShapes.button,
    medium = GastroShapes.card,
    large = GastroShapes.dialog,
    extraLarge = GastroShapes.dialog,
)
