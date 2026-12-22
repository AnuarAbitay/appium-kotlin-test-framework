package io.github.january.appium.command

import io.github.january.appium.command.CommandResult.Companion.INTERRUPTED_EXIT_CODE
import io.github.january.appium.command.CommandResult.Companion.START_FAILURE_EXIT_CODE
import io.github.january.appium.command.CommandResult.Companion.TIMEOUT_EXIT_CODE
import org.apache.logging.log4j.kotlin.logger
import java.io.IOException
import java.io.StringWriter
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

object CommandExecutor {

    // How long to wait for a stopped process to exit,
    // and for the rest of the output once the process is gone.
    private val GRACE = 2.seconds

    fun execute(
        vararg command: String,
        timeout: Duration = 30.seconds
    ): CommandResult {
        var process: Process? = null

        val commandLine = command.joinToString(" ")

        // debug: readiness checks poll adb every second and would flood info.
        logger.debug { "Run: $commandLine" }

        return try {
            process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .start()

            // Read in parallel: a full pipe buffer (~64 KB) would block the
            // process. StringWriter is thread-safe and keeps what was read
            // so far, even if the stream never reaches its end.
            val output = StringWriter()

            val outputThread = Thread.startVirtualThread {
                runCatching {
                    process.inputStream
                        .bufferedReader()
                        .use { reader -> reader.copyTo(output) }
                }
            }

            val completed = process.waitFor(
                timeout.inWholeMilliseconds,
                MILLISECONDS
            )

            if (!completed) {
                stop(process)

                outputThread.join(GRACE.inWholeMilliseconds)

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

            // Bounded: a background child that inherited stdout keeps
            // the stream open after the command itself has exited.
            outputThread.join(GRACE.inWholeMilliseconds)

            CommandResult(
                exitCode = process.exitValue(),
                output = output.toString().trim()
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

    fun startInBackground(vararg command: String): Process {
        logger.info { "Start in background: ${command.joinToString(" ")}" }

        return ProcessBuilder(*command)
            .redirectOutput(ProcessBuilder.Redirect.INHERIT)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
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

    // Collected before anything is killed, while the parent links still exist.
    private fun processTree(process: Process): List<ProcessHandle> {
        return process.descendants().toList() + process.toHandle()
    }
}
