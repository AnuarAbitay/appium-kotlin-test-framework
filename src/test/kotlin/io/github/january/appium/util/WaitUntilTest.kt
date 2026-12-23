package io.github.january.appium.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class WaitUntilTest {

    @Test
    fun `condition that is already true returns at once`() {
        val (result, elapsed) = measureTimedValue { waitUntil(5.seconds, 1.seconds) { true } }

        assertTrue(result)
        assertTrue(elapsed < 500.milliseconds, elapsed.toString())
    }

    @Test
    fun `condition that comes true later is waited for`() {
        var checks = 0

        val result = waitUntil(5.seconds, 10.milliseconds) { ++checks == 3 }

        assertTrue(result)
        assertEquals(3, checks)
    }

    @Test
    fun `condition that never comes true gives false after the timeout`() {
        val (result, elapsed) = measureTimedValue { waitUntil(300.milliseconds, 50.milliseconds) { false } }

        assertFalse(result)
        assertTrue(elapsed >= 300.milliseconds, elapsed.toString())
    }

    @Test
    fun `condition that comes true at the deadline is not missed`() {
        val timeout = 250.milliseconds
        val deadline = System.nanoTime() + timeout.inWholeNanoseconds

        // Checks at about 0, 100 and 200 ms are before the deadline; only the last one is after it.
        val result = waitUntil(timeout, 100.milliseconds) { System.nanoTime() >= deadline }

        assertTrue(result)
    }
}
