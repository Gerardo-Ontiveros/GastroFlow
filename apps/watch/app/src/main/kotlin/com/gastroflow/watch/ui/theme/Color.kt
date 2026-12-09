package com.gastroflow.watch.ui.theme

import androidx.compose.ui.graphics.Color
import com.gastroflow.watch.data.protocol.TaskKind

/** The tokens of DESIGN.md section 2, with the same names, plus the watch's pure black (section 9). */
object Palette {
    /** DESIGN.md section 9: the watch background is pure black. On OLED a black pixel is OFF. */
    val negro = Color(0xFF000000)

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
}

/**
 * What each role of the UI uses. The watch has ONE theme: dark, on pure black.
 *
 * Contrast (WCAG AA, 4.5:1), measured:
 * - On [Palette.negro] every accent passes as text (azulTalavera 4.8, chile 4.8, agave 7.9).
 * - On [Palette.carbon] (cards) azulTalavera and chile drop to 3.9: there the accent goes only in the
 *   icon and the border, and the text is [text] or [textMuted].
 * - Button fills: noche on achiote 5.2 ("Aceptar"), noche on agave 7.1 ("Confirmar entrega").
 *   Never text on azulTalavera (noche 4.3, masa 3.7).
 */
object WatchColors {
    val background = Palette.negro
    val surface = Palette.carbon
    val surfaceRaised = Palette.carbon2
    val hairline = Palette.hairline
    val text = Palette.masa
    val textMuted = Palette.masaMuted

    /** Text on an accent fill. */
    val onAccent = Palette.noche

    /** Brand and main action (DESIGN.md: achiote = "acción principal"). */
    val brand = Palette.achiote

    /** DESIGN.md section 9: order ready = agave, table request = azulTalavera. */
    val orderReady = Palette.agave
    val tableRequest = Palette.azulTalavera
    val error = Palette.chile
}

/** The color of a kind of task: the screen ring, the card border and the icon. */
fun taskColor(kind: TaskKind): Color = when (kind) {
    TaskKind.ORDER -> WatchColors.orderReady
    TaskKind.REQUEST -> WatchColors.tableRequest
}
