package io.github.january.appium.command

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

interface CommandRunner {

    /**
     * Runs [command] and waits for it to finish, at most [timeout].
     * Returns the exit code and stdout and stderr together.
     *
     * Does not throw on a start failure, a timeout or an interrupt:
     * they come back as negative exit codes of [CommandResult],
     * while real exit codes are always 0..255.
     */
    fun execute(
        vararg command: String,
        timeout: Duration = 30.seconds
    ): CommandResult

    /**
     * Starts a long-running [command], such as an emulator,
     * without waiting for it to finish.
     */
    fun startInBackground(vararg command: String): Process
}
