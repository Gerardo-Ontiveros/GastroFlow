package com.gastroflow.phone.ui

/**
 * The screens of the app. The back stack is a plain list in the ViewModel: six screens do not need a
 * navigation library, and a list is easy to test and to explain.
 *
 * ```
 * Start ─► Tables ─► Table(n) ─┬─► Menu(n) ─► Cart(n)
 *                              └─► Bill(n)
 * ```
 */
sealed interface Route {
    data object Start : Route
    data object Tables : Route
    data class Table(val number: Int) : Route
    data class Menu(val table: Int) : Route
    data class Cart(val table: Int) : Route
    data class Bill(val table: Int) : Route
}

/** Depth of a screen, so the transition knows if it goes forward (slide left) or back. */
val Route.depth: Int
    get() = when (this) {
        Route.Start -> 0
        Route.Tables -> 1
        is Route.Table -> 2
        is Route.Menu, is Route.Bill -> 3
        is Route.Cart -> 4
    }
