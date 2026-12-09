package com.gastroflow.phone.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** DESIGN.md section 4: cards 20 · chips and buttons 12 · dialogs 28 · pills 999. */
object GastroShapes {
    val card = RoundedCornerShape(20.dp)
    val chip = RoundedCornerShape(12.dp)
    val button = RoundedCornerShape(12.dp)
    val dialog = RoundedCornerShape(28.dp)
    val pill = CircleShape
}

val GastroMaterialShapes = Shapes(
    extraSmall = GastroShapes.chip,
    small = GastroShapes.chip,
    medium = GastroShapes.card,
    large = GastroShapes.dialog,
    extraLarge = GastroShapes.dialog,
)
