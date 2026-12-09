package com.gastroflow.watch.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween

/** DESIGN.md section 7: three durations and one curve. No bounces (never `spring` with bounce). */
object Motion {
    /** Microinteractions: press, chip, counter. */
    const val MICRO = 150

    /** State changes: a status chip, a table ring, a sold-out dish. */
    const val STATE = 250

    /** Screen entrances. */
    const val SCREEN = 400

    /** Emphasized ease-out, `cubic-bezier(0.2, 0, 0, 1)`. */
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun <T> micro(): FiniteAnimationSpec<T> = tween(MICRO, easing = Emphasized)
    fun <T> state(): FiniteAnimationSpec<T> = tween(STATE, easing = Emphasized)
    fun <T> screen(): FiniteAnimationSpec<T> = tween(SCREEN, easing = Emphasized)
}
