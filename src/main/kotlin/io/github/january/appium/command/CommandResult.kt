package io.github.january.appium.command

/**
 * @property output stdout and stderr together: what a person would see, for error messages.
 * @property stdout stdout alone: what to parse. A tool may print a warning on stderr
 * next to the data it was asked for.
 */
data class CommandResult(
    val exitCode: Int,
    val output: String,
    val stdout: String = output
) {
    val isSuccessful: Boolean
        get() = exitCode == SUCCESS_EXIT_CODE

    companion object {
        const val SUCCESS_EXIT_CODE = 0
        const val START_FAILURE_EXIT_CODE = -1
        const val TIMEOUT_EXIT_CODE = -2
        const val INTERRUPTED_EXIT_CODE = -3
    }
}
