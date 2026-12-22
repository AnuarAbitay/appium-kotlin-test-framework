package io.github.january.appium.command

data class CommandResult(
    val exitCode: Int,
    val output: String
) {
    val isSuccessful: Boolean
        get() = exitCode == SUCCESS_EXIT_CODE

    // Negative codes are set by the executor itself:
    // real exit codes are always 0..255.
    companion object {
        const val SUCCESS_EXIT_CODE = 0
        const val START_FAILURE_EXIT_CODE = -1
        const val TIMEOUT_EXIT_CODE = -2
        const val INTERRUPTED_EXIT_CODE = -3
    }
}
