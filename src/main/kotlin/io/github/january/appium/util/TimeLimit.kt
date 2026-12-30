package io.github.january.appium.util

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import kotlin.time.Duration

/**
 * Runs [block] on another thread and returns its result. After [timeout] that
 * thread is interrupted and left behind, and a [TimeoutException] naming [what]
 * is thrown. For calls to Appium after a test: an Appium that stopped answering
 * holds a call for the HTTP client's own timeout, 10 minutes.
 */
internal fun <T> withTimeLimit(timeout: Duration, what: String, block: () -> T): T {
    val result = CompletableFuture<T>()

    val worker = thread(isDaemon = true, name = what) {
        try {
            result.complete(block())
        } catch (failure: Throwable) {
            result.completeExceptionally(failure)
        }
    }

    try {
        return result.get(timeout.inWholeMilliseconds, MILLISECONDS)
    } catch (exception: ExecutionException) {
        throw exception.cause ?: exception
    } catch (exception: TimeoutException) {
        worker.interrupt()
        throw TimeoutException("$what got no answer within $timeout")
    } catch (exception: InterruptedException) {
        worker.interrupt()
        throw exception
    }
}
