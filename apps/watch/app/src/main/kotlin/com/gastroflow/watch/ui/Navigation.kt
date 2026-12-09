package com.gastroflow.watch.ui

/**
 * The four screens. Four screens do not need a navigation library: the stack is a list in the
 * ViewModel, and going back is Wear's swipe from the left edge (SwipeToDismissBox).
 */
sealed interface Route {
    /** Choose the waiter (and, if needed, the server). */
    data object Start : Route

    /** Type the server address. */
    data object Server : Route

    /** The main screen: every pending task. */
    data object Tasks : Route

    /** One task per screen. [key] is `WatchTask.key`. */
    data class Task(val key: String) : Route
}
