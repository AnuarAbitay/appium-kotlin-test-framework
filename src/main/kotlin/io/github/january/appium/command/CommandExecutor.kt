package io.github.january.appium.command

import io.github.january.appium.command.CommandResult.Companion.INTERRUPTED_EXIT_CODE
import io.github.january.appium.command.CommandResult.Companion.START_FAILURE_EXIT_CODE
import io.github.january.appium.command.CommandResult.Companion.TIMEOUT_EXIT_CODE
import org.apache.logging.log4j.kotlin.logger
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.StringWriter
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The real [CommandRunner]: starts operating system processes.
 */
object CommandExecutor : CommandRunner {

    private val GRACE = 2.seconds

    /**
     * Output is read in separate threads while the command runs:
     * a full pipe buffer (~64 KB) would block it. After the command
     * exits, the rest of the output is awaited for at most 2 s,
     * because a background child can keep the stream open.
     *
     * On timeout the command and its children are stopped and a warning
     * is logged. Commands are logged on debug: readiness checks poll adb
     * every second and would flood info.
     */
    override fun execute(
        vararg command: String,
        timeout: Duration
    ): CommandResult {
        var process: Process? = null

        val commandLine = command.joinToString(" ")

        logger.debug { "Run: $commandLine" }

        return try {
            process = ProcessBuilder(*command).start()

            val output = StringWriter()
            val stdout = StringWriter()

            val readers = listOf(
                read(process.inputStream, output, stdout),
                read(process.errorStream, output)
            )

            val completed = process.waitFor(
                timeout.inWholeMilliseconds,
                MILLISECONDS
            )

            if (!completed) {
                stop(process)

                awaitOutput(readers)

                val partialOutput = output.toString().trim()

                logger.warn { "Timed out after $timeout: $commandLine" }

                return CommandResult(
                    exitCode = TIMEOUT_EXIT_CODE,
                    output = buildString {
                        append("Command timed out after $timeout")

                        if (partialOutput.isNotBlank()) {
                            append(". Output: ")
                            append(partialOutput)
                        }
                    }
                )
            }

            awaitOutput(readers)

            CommandResult(
                exitCode = process.exitValue(),
                output = output.toString().trim(),
                stdout = stdout.toString().trim()
            ).also { result ->
                logger.debug { "Exit ${result.exitCode}: $commandLine" }
            }
        } catch (exception: IOException) {
            logger.warn { "Failed to start: $commandLine. ${exception.message}" }

            CommandResult(
                exitCode = START_FAILURE_EXIT_CODE,
                output = exception.message.orEmpty()
            )
        } catch (exception: InterruptedException) {
            process?.let { processTree(it).forEach(ProcessHandle::destroyForcibly) }
            Thread.currentThread().interrupt()

            CommandResult(
                exitCode = INTERRUPTED_EXIT_CODE,
                output = exception.message.orEmpty()
            )
        }
    }

    /** Copies [stream] line by line: whole lines of stdout and stderr never mix in one line. */
    private fun read(stream: InputStream, vararg into: StringWriter): Thread {
        return Thread.startVirtualThread {
            try {
                stream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> into.forEach { it.write(line + "\n") } }
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** At most [GRACE] for both streams together. */
    private fun awaitOutput(readers: List<Thread>) {
        val deadline = System.nanoTime() + GRACE.inWholeNanoseconds

        readers.forEach { reader ->
            reader.join(((deadline - System.nanoTime()) / 1_000_000).coerceAtLeast(1))
        }
    }

    /** The output goes straight to the console of the test run. */
    override fun startInBackground(vararg command: String, outputFile: File): Process {
        logger.info { "Start in background: ${command.joinToString(" ")}, output: $outputFile" }

        outputFile.absoluteFile.parentFile.mkdirs()

        return ProcessBuilder(*command)
            .redirectErrorStream(true)
            .redirectOutput(outputFile)
            .start()
    }

    /**
     * SIGTERM first so the command can clean up, SIGKILL if it does not exit.
     * Children are stopped too: once their parent dies they are no longer
     * its descendants and would be left running.
     */
    private fun stop(process: Process) {
        val tree = processTree(process)

        tree.forEach(ProcessHandle::destroy)

        if (!process.waitFor(GRACE.inWholeMilliseconds, MILLISECONDS)) {
            tree.forEach(ProcessHandle::destroyForcibly)
            process.waitFor(GRACE.inWholeMilliseconds, MILLISECONDS)
        }
    }

    /**
     * The process and all its descendants. Collected before anything is
     * killed, while the parent links still exist.
     */
    private fun processTree(process: Process): List<ProcessHandle> {
        return process.descendants().toList() + process.toHandle()
    }
}
