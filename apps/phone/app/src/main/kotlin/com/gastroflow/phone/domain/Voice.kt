package com.gastroflow.phone.domain

import com.gastroflow.phone.data.protocol.Dish
import com.gastroflow.phone.data.protocol.ErrorCode
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.protocol.TableStatus
import com.gastroflow.phone.data.ws.LocalError

/*
 * Every text the waiter reads, in the voice of DESIGN.md section 8: Spanish, short, warm, "tú".
 * Errors say what happened AND what to do. Never "Error 409".
 */

fun statusLabel(status: OrderStatus): String = when (status) {
    OrderStatus.PENDING -> "Pendiente"
    OrderStatus.PREPARING -> "En preparación"
    OrderStatus.READY -> "Listo para servir"
    OrderStatus.DELIVERED -> "Entregado"
    OrderStatus.CANCELLED -> "Cancelado"
}

fun tableStatusLabel(status: TableStatus): String = when (status) {
    TableStatus.FREE -> "Libre"
    TableStatus.OCCUPIED -> "Ocupada"
    TableStatus.AWAITING_BILL -> "Pide la cuenta"
}

/** The summary of the floor plan: "1 libre", "3 libres", "2 piden la cuenta". */
fun tableCountLabel(status: TableStatus, count: Int): String = when (status) {
    TableStatus.FREE -> if (count == 1) "libre" else "libres"
    TableStatus.OCCUPIED -> if (count == 1) "ocupada" else "ocupadas"
    TableStatus.AWAITING_BILL -> if (count == 1) "pide la cuenta" else "piden la cuenta"
}

/** "1 listo" / "2 listos": orders ready to serve at a table. */
fun readyLabel(count: Int): String = if (count == 1) "1 listo" else "$count listos"

fun categoryLabel(category: String): String = when (category) {
    "tacos" -> "Tacos"
    "mains" -> "Platos fuertes"
    "soups" -> "Sopas"
    "snacks" -> "Antojitos"
    "drinks" -> "Bebidas"
    "desserts" -> "Postres"
    else -> category.replaceFirstChar { it.uppercase() }
}

fun allergenLabel(allergen: String): String = when (allergen) {
    "dairy" -> "Lácteos"
    "egg" -> "Huevo"
    "gluten" -> "Gluten"
    "nuts" -> "Nueces"
    "peanuts" -> "Cacahuate"
    "soy" -> "Soya"
    "fish" -> "Pescado"
    "shellfish" -> "Mariscos"
    else -> allergen.replaceFirstChar { it.uppercase() }
}

fun requestLabel(kind: TableRequestKind): String = when (kind) {
    TableRequestKind.BILL -> "Pedir cuenta"
    TableRequestKind.WAITER -> "Llamar mesero"
    TableRequestKind.CUTLERY -> "Cubiertos"
    TableRequestKind.OTHER -> "Otra cosa"
}

/** What the snackbar says after the server accepted a `table:request`. */
fun requestSent(kind: TableRequestKind, table: Int): String = when (kind) {
    TableRequestKind.BILL -> "Mesa $table pide la cuenta. Avisé a tu reloj."
    TableRequestKind.WAITER -> "Avisé a tu reloj: mesa $table te llama."
    TableRequestKind.CUTLERY -> "Avisé a tu reloj: cubiertos para la mesa $table."
    TableRequestKind.OTHER -> "Avisé a tu reloj: la mesa $table necesita algo."
}

fun waiterName(waiterId: String): String =
    waiterId.removePrefix("waiter-").toIntOrNull()?.let { "Mesero $it" } ?: waiterId

/** Ingredient ids of `server/src/menu/catalog.ts`, with their article for a natural sentence. */
private val INGREDIENTS = mapOf(
    "tortilla" to "la tortilla",
    "pastor" to "el pastor",
    "pineapple" to "la piña",
    "onion" to "la cebolla",
    "cilantro" to "el cilantro",
    "chicken" to "el pollo",
    "green_salsa" to "la salsa verde",
    "red_salsa" to "la salsa roja",
    "cream" to "la crema",
    "cheese" to "el queso",
    "totopos" to "los totopos",
    "egg" to "el huevo",
    "hominy" to "el maíz pozolero",
    "pork" to "la carne de cerdo",
    "lettuce" to "la lechuga",
    "radish" to "el rábano",
    "tostada" to "las tostadas",
    "horchata" to "la horchata",
    "beef" to "la carne",
    "bun" to "el pan",
)

fun ingredientLabel(id: String): String = INGREDIENTS[id] ?: id.replace('_', ' ')

/** "Not enough: pastor, tortilla" (the server's `message` of OUT_OF_STOCK) → ["pastor", "tortilla"]. */
fun parseMissingIngredients(serverMessage: String): List<String> =
    serverMessage.substringAfter(":", missingDelimiterValue = "")
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

private fun orders(n: Int) = if (n == 1) "1 orden" else "$n órdenes"

/**
 * The OUT_OF_STOCK error, in words: which ingredient, for which dish of the cart, and what to try.
 * The server does not say how much is left, so for 2+ portions the advice is "prueba con menos".
 */
fun outOfStockText(serverMessage: String, cart: Cart, menu: Map<String, Dish>): String {
    val missing = parseMissingIngredients(serverMessage)
    val culprit = cart.lines.firstOrNull { line -> menu[line.dishId]?.ingredients?.keys?.any { it in missing } == true }
    val ingredient = missing.firstOrNull { id -> culprit?.let { menu[it.dishId]?.ingredients?.containsKey(id) } == true }
        ?: missing.firstOrNull()
    if (culprit == null || ingredient == null) {
        return "No alcanzan los ingredientes para este pedido. Quita algún platillo y vuelve a enviarlo."
    }
    val dishName = menu[culprit.dishId]?.name?.substringBefore(" (")?.lowercase() ?: culprit.dishId
    val what = ingredientLabel(ingredient)
    val plural = what.startsWith("los ") || what.startsWith("las ")
    val verb = if (plural) "alcanzan" else "alcanza"
    return if (culprit.quantity > 1) {
        "No $verb $what para ${orders(culprit.quantity)} de $dishName. Prueba con menos."
    } else {
        val ran = if (plural) "Se acabaron" else "Se acabó"
        "$ran $what: no $verb para $dishName. Quítalo o cambia de platillo."
    }
}

/** Any other failed request. [action] completes "No se pudo …" (e.g. "enviar el pedido"). */
fun failureText(code: String, action: String): String = when (code) {
    LocalError.NOT_CONNECTED -> "Sin conexión. No se pudo $action; revisa el wifi."
    LocalError.TIMEOUT -> "El servidor no contestó. No se pudo $action; inténtalo otra vez."
    ErrorCode.NOT_FOUND -> "Ya no encuentro esa mesa o cuenta. Revisa la mesa y vuelve a intentarlo."
    ErrorCode.INVALID_TRANSITION -> "Eso ya no se puede hacer en este momento. Revisa la mesa."
    ErrorCode.FORBIDDEN -> "Eso le toca a otro mesero."
    else -> "Algo salió mal. No se pudo $action; inténtalo otra vez."
}
