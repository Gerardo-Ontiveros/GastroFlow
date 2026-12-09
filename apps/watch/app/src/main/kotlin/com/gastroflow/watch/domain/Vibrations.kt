package com.gastroflow.watch.domain

import com.gastroflow.watch.data.protocol.TaskKind

/**
 * Each kind of task has its own vibration, so the waiter knows what it is without looking:
 * timings in ms, alternating pause and buzz (the format of `VibrationEffect.createWaveform`).
 */
object Vibrations {
    /** Order ready: two long pulses, like the kitchen bell. */
    val ORDER_READY = longArrayOf(0, 350, 200, 350)

    /** Table request: three short taps, like knocking on the table. */
    val TABLE_REQUEST = longArrayOf(0, 90, 120, 90, 120, 90)

    fun patternFor(kind: TaskKind): LongArray = when (kind) {
        TaskKind.ORDER -> ORDER_READY
        TaskKind.REQUEST -> TABLE_REQUEST
    }
}
