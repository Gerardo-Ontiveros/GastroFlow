package com.gastroflow.phone.domain

/**
 * `12345` cents → `"$123.45"`, with a comma every three digits (`"$1,234.50"`).
 * Only integer math: dividing a Double by 100 can print `$0.30000000000000004`.
 */
fun formatPesos(cents: Long): String {
    val sign = if (cents < 0) "-" else ""
    val abs = kotlin.math.abs(cents)
    val pesos = (abs / 100).toString().reversed().chunked(3).joinToString(",").reversed()
    val centavos = (abs % 100).toString().padStart(2, '0')
    return "$sign$$pesos.$centavos"
}

/** `"$1,234.50"` → `123450`. Accepts `"1234.5"`, `"$1,234"`. Returns null for anything else. */
fun parsePesos(text: String): Long? {
    val clean = text.trim().removePrefix("$").replace(",", "")
    val match = Regex("""^(\d+)(?:\.(\d{1,2}))?$""").matchEntire(clean) ?: return null
    val pesos = match.groupValues[1].toLongOrNull() ?: return null
    val centavos = match.groupValues[2].padEnd(2, '0').ifEmpty { "00" }.toLong()
    return pesos * 100 + centavos
}
