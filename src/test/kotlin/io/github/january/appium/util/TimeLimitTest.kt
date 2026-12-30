package io.github.january.appium.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.TimeoutException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class TimeLimitTest {

    @Test
    fun `result and failure of the call come back as they are`() {
        assertEquals(42, withTimeLimit(5.seconds, "call") { 42 })

        val error = assertThrows<IllegalStateException> {
            withTimeLimit(5.seconds, "call") { error("no session") }
        }
        assertEquals("no session", error.message)
    }

    // A hung Appium: the call must end at the limit, and its thread must be told to stop.
    @Test
    fun `call without an answer ends at the limit and is interrupted`() {
        val interrupted = CountDownLatch(1)

        val error = assertThrows<TimeoutException> {
            withTimeLimit(200.milliseconds, "Screenshot on 'phone-1'") {
                try {
                    Thread.sleep(60_000)
                } catch (_: InterruptedException) {
                    interrupted.countDown()
                }
            }
        }

        assertEquals("Screenshot on 'phone-1' got no answer within 200ms", error.message)
        assertTrue(interrupted.await(5, SECONDS), "the hung call was not interrupted")
    }
}
