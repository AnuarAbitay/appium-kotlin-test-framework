package io.github.january.appium.util

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Checks [condition] every [pollInterval] until it is true or [timeout] runs out.
 * Returns whether the condition became true; checks once more at the deadline.
 * Blocks the calling thread: run it on a background thread when waiting for several things at once.
 */
internal fun waitUntil(
    timeout: Duration,
    pollInterval: Duration = 500.milliseconds,
    condition: () -> Boolean
): Boolean {
    val deadline = System.nanoTime() + timeout.inWholeNanoseconds

    while (System.nanoTime() < deadline) {
        if (condition()) {
            return true
        }

        Thread.sleep(pollInterval.inWholeMilliseconds)
    }

    return condition()
}
