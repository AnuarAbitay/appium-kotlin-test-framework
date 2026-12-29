package io.github.january.appium.util

import java.io.File

/**
 * Moves an existing [logFile] aside as `<name>.<label>-<n>.log` and returns the new file.
 * A process started with the same log file would erase it: a retry round boots the
 * devices and starts Appium again, and the log of the round that failed is the one to read.
 */
internal fun keepLog(logFile: File, label: String): File? {
    if (!logFile.exists()) return null

    val keptLog = generateSequence(1) { it + 1 }
        .map { File(logFile.parentFile, "${logFile.nameWithoutExtension}.$label-$it.log") }
        .first { !it.exists() }

    logFile.renameTo(keptLog)

    return keptLog
}
