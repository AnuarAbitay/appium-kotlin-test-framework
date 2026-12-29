package io.github.january.appium.testing

import io.github.january.appium.command.CommandResult
import io.github.january.appium.command.CommandRunner
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/**
 * Plays the role of adb, emulator and xcrun in tests:
 * answers every command with [respond] and records what was run.
 */
class FakeCommands(
    private val background: () -> FakeProcess = { FakeProcess(alive = true) },
    private val respond: (List<String>) -> CommandResult
) : CommandRunner {

    val calls: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())

    override fun execute(vararg command: String, timeout: Duration): CommandResult {
        calls += command.toList()
        return respond(command.toList())
    }

    override fun startInBackground(vararg command: String, outputFile: File): Process {
        calls += command.toList()

        return background().also { process ->
            outputFile.absoluteFile.parentFile.mkdirs()
            outputFile.writeText(process.output)
        }
    }

    fun ran(vararg words: String): Boolean =
        synchronized(calls) { calls.any { call -> words.all(call::contains) } }
}

fun ok(output: String = "") = CommandResult(0, output)

fun failed(output: String = "error") = CommandResult(1, output)

/**
 * A process that never runs anything: alive, or already finished with [exitCode].
 * [output] is what it "wrote" to its output file. [destroy] ends it at once.
 */
class FakeProcess(
    @Volatile private var alive: Boolean,
    private val exitCode: Int = 0,
    val output: String = ""
) : Process() {
    override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
    override fun getInputStream(): InputStream = InputStream.nullInputStream()
    override fun getErrorStream(): InputStream = InputStream.nullInputStream()
    @Volatile
    var destroyed = false
        private set

    override fun waitFor(): Int = exitCode
    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = !alive
    override fun isAlive(): Boolean = alive

    override fun destroy() {
        destroyed = true
        alive = false
    }

    override fun exitValue(): Int {
        if (alive) throw IllegalThreadStateException("process is still running")
        return exitCode
    }
}

/** Collects framework warnings logged while [block] runs. */
fun captureWarnings(block: () -> Unit): List<String> {
    val messages = Collections.synchronizedList(mutableListOf<String>())
    val context = LoggerContext.getContext(false)
    val root = context.configuration.rootLogger

    val appender = object : AbstractAppender("test-capture", null, null, true, Property.EMPTY_ARRAY) {
        override fun append(event: LogEvent) {
            messages += event.message.formattedMessage
        }
    }

    appender.start()
    root.addAppender(appender, Level.WARN, null)
    context.updateLoggers()

    try {
        block()
    } finally {
        root.removeAppender(appender.name)
        context.updateLoggers()
        appender.stop()
    }

    return messages.toList()
}
