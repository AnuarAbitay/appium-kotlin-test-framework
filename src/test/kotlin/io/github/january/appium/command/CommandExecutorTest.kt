package io.github.january.appium.command

import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

/**
 * Uses plain Unix tools (sh, sleep, echo), so it runs on macOS, Linux and
 * Windows with Git (its usr/bin on PATH), without Android SDK or Xcode.
 */
class CommandExecutorTest {

    @Test
    fun `successful command returns exit code 0 and trimmed output`() {
        val result = CommandExecutor.execute("echo", "  hello  ")

        assertTrue(result.isSuccessful)
        assertEquals("hello", result.output)
    }

    @Test
    fun `non-zero exit code is returned as is`() {
        val result = CommandExecutor.execute("sh", "-c", "exit 7")

        assertFalse(result.isSuccessful)
        assertEquals(7, result.exitCode)
    }

    @Test
    fun `stderr is merged into output`() {
        val result = CommandExecutor.execute("sh", "-c", "echo out; echo err 1>&2")

        assertTrue("out" in result.output, result.output)
        assertTrue("err" in result.output, result.output)
    }

    // Output that is parsed, such as JSON, must come without the warnings of the tool.
    @Test
    fun `stdout comes also alone, without stderr`() {
        val result = CommandExecutor.execute("sh", "-c", "echo warning 1>&2; echo '{}'")

        assertEquals("{}", result.stdout)
    }

    /** A shell would run the second echo; ProcessBuilder must not. */
    @Test
    fun `arguments are passed as is, without a shell`() {
        val result = CommandExecutor.execute("echo", "a b; echo injected")

        assertEquals("a b; echo injected", result.output)
    }

    /**
     * The pipe buffer on macOS is ~64 KB: without a reader thread
     * the command would hang until the timeout.
     */
    @Test
    fun `output larger than the pipe buffer does not block the process`() {
        val (result, elapsed) = measureTimedValue {
            CommandExecutor.execute(
                "sh", "-c", "head -c 200000 /dev/zero | tr '\\0' a",
                timeout = 10.seconds
            )
        }

        assertTrue(result.isSuccessful)
        assertEquals(200_000, result.output.length)
        assertTrue(elapsed < 5.seconds, "took $elapsed")
    }

    @Test
    fun `missing program gives start failure code`() {
        val result = CommandExecutor.execute("no-such-program-for-test")

        assertEquals(CommandResult.START_FAILURE_EXIT_CODE, result.exitCode)
        assertTrue("Cannot run program" in result.output, result.output)
    }

    @Test
    fun `command over the timeout is stopped with timeout code`() {
        val (result, elapsed) = measureTimedValue {
            CommandExecutor.execute("sleep", "10", timeout = 500.milliseconds)
        }

        assertEquals(CommandResult.TIMEOUT_EXIT_CODE, result.exitCode)
        assertTrue("timed out" in result.output, result.output)
        assertTrue(elapsed < 5.seconds, "took $elapsed")
    }

    @Test
    fun `interrupt kills the command and keeps the interrupt flag`() {
        var result: CommandResult? = null
        var flagKept = false

        val worker = Thread {
            result = CommandExecutor.execute("sleep", "10")
            flagKept = Thread.currentThread().isInterrupted
        }

        worker.start()
        Thread.sleep(500)
        worker.interrupt()
        worker.join(5_000)

        assertFalse(worker.isAlive, "execute did not return after interrupt")
        assertEquals(CommandResult.INTERRUPTED_EXIT_CODE, result?.exitCode)
        assertTrue(flagKept, "interrupt flag was lost")
    }

    /**
     * sh exits at once, but `sleep 4` inherits stdout and keeps it open:
     * waiting for the output must still stay within the timeout.
     */
    @Test
    fun `timeout also bounds waiting for output of background children`() {
        val (result, elapsed) = measureTimedValue {
            CommandExecutor.execute(
                "sh", "-c", "sleep 4 & echo started",
                timeout = 1.seconds
            )
        }

        assertTrue("started" in result.output, result.output)
        assertTrue(elapsed < 3.seconds, "execute waited $elapsed for a 1s timeout")
    }

    /**
     * On timeout, child processes are stopped too. The child does not
     * hold stdout, so only the kill behaviour is tested.
     */
    @Test
    fun `timeout stops child processes, not only the command itself`(
        @TempDir dir: Path
    ) {
        val child = if (IS_WINDOWS) timedOutWindowsChild() else timedOutUnixChild(dir)

        try {
            Thread.sleep(300)

            assertFalse(
                child?.isAlive ?: false,
                "the child outlived the timed-out command"
            )
        } finally {
            child?.destroyForcibly()
        }
    }

    /** A timeout is visible in the log on the default info level. */
    @Test
    fun `timeout is logged as a warning`() {
        val events = CopyOnWriteArrayList<LogEvent>()

        val appender = object : AbstractAppender(
            "test-capture", null, null, true, Property.EMPTY_ARRAY
        ) {
            override fun append(event: LogEvent) {
                events += event.toImmutable()
            }
        }

        val context = LogManager.getContext(false) as LoggerContext
        val loggerConfig = context.configuration
            .getLoggerConfig("io.github.january.appium")

        appender.start()
        loggerConfig.addAppender(appender, Level.ALL, null)
        context.updateLoggers()

        try {
            CommandExecutor.execute("sleep", "10", timeout = 300.milliseconds)
        } finally {
            loggerConfig.removeAppender(appender.name)
            context.updateLoggers()
            appender.stop()
        }

        assertTrue(
            events.any { it.level.isMoreSpecificThan(Level.WARN) },
            "no WARN or ERROR on timeout, got: " +
                    events.map { "${it.level} ${it.message.formattedMessage}" }
        )
    }

    @Test
    fun `background command writes stdout and stderr to its output file`(@TempDir dir: Path) {
        val outputFile = dir.resolve("logs/emulator.log").toFile()

        CommandExecutor.startInBackground("sh", "-c", "echo out; echo err >&2", outputFile = outputFile)
            .waitFor()

        assertEquals("out\nerr\n", outputFile.readText())
    }

    /** Null if the child is already gone. */
    private fun timedOutUnixChild(dir: Path): ProcessHandle? {
        val pidFile = dir.resolve("child.pid")

        CommandExecutor.execute(
            "sh", "-c", "sleep 30 >/dev/null 2>&1 & echo \$! > $pidFile; wait",
            timeout = 1.seconds
        )

        assertTrue(pidFile.exists(), "child pid was not written")

        return ProcessHandle.of(pidFile.readText().trim().toLong()).orElse(null)
    }

    /**
     * Not sh: Windows does not see the programs that sh of Git starts as its children.
     * Only this test runs ping, so the child is found by its name.
     */
    private fun timedOutWindowsChild(): ProcessHandle {
        val command = CompletableFuture.runAsync {
            CommandExecutor.execute("cmd", "/c", "ping -n 30 127.0.0.1 >NUL", timeout = 3.seconds)
        }

        var child: ProcessHandle? = null
        while (child == null && !command.isDone) {
            Thread.sleep(50)
            child = ProcessHandle.current().descendants()
                .filter { it.info().command().orElse("").endsWith("ping.exe", ignoreCase = true) }
                .findFirst().orElse(null)
        }
        command.join()

        return checkNotNull(child) { "child ping was not started" }
    }

    private companion object {
        val IS_WINDOWS = System.getProperty("os.name").startsWith("Windows")
    }
}
