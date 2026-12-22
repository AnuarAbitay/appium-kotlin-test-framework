package io.github.january.appium.server

import io.appium.java_client.service.local.AppiumDriverLocalService
import io.appium.java_client.service.local.AppiumServiceBuilder
import io.appium.java_client.service.local.flags.GeneralServerFlag
import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.command.CommandRunner
import io.github.january.appium.device.data.Device
import org.apache.logging.log4j.kotlin.logger
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Duration

class AppiumServerFactory(
    appiumJsPath: String,
    private val ocrEnabled: Boolean = false,
    private val commands: CommandRunner = CommandExecutor
) {

    private val appiumJsFile = File(appiumJsPath)

    init {
        require(appiumJsFile.isFile) {
            "Appium script from APPIUM_JS_PATH was not found: " +
                    appiumJsFile.absolutePath
        }
    }

    fun createAndStartServer(
        device: Device
    ): AppiumDriverLocalService {
        require(isPortAvailable(device.serverPort)) {
            "Appium server port ${device.serverPort} for device '${device.id}' " +
                    "is already in use${describePortOwner(device.serverPort)}. " +
                    "Stop that process or set another serverPort in devices.yml"
        }

        val logFile = File(APPIUM_LOG_DIR, "${device.id}.log")

        // Keep only this run in the log.
        logFile.delete()
        logFile.absoluteFile.parentFile.mkdirs()

        val service = AppiumDriverLocalService.buildService(
            createServiceBuilder(device, logFile)
        )

        try {
            service.start()

            check(service.isRunning) {
                "Appium server for device '${device.id}' " +
                        "did not start on port ${device.serverPort}"
            }

            logger.info {
                "Appium server for '${device.id}' started at ${service.url}, log: $logFile"
            }

            return service
        } catch (exception: Exception) {
            runCatching {
                service.stop()
            }

            throw IllegalStateException(
                "Failed to start Appium server for device " +
                        "'${device.id}' on port ${device.serverPort}",
                exception
            )
        }
    }

    fun stopServerInstance(
        server: AppiumDriverLocalService
    ) {
        if (!server.isRunning) {
            return
        }

        try {
            server.stop()
        } catch (exception: Exception) {
            throw IllegalStateException(
                "Failed to stop Appium server " +
                        "on port ${server.url.port}",
                exception
            )
        }
    }

    private fun createServiceBuilder(
        device: Device,
        logFile: File
    ): AppiumServiceBuilder {
        return AppiumServiceBuilder()
            .withIPAddress(LOCALHOST)
            .usingPort(device.serverPort)
            .withAppiumJS(appiumJsFile)
            .withTimeout(
                Duration.ofSeconds(STARTUP_TIMEOUT_SECONDS)
            )
            .withLogFile(logFile)
            .withArgument(
                GeneralServerFlag.LOG_LEVEL,
                APPIUM_LOG_LEVEL
            )
            // Allows "insecure" features tests rely on:
            // `mobile: shell` (adb shell), file push/pull, etc.
            .withArgument(GeneralServerFlag.RELAXED_SECURITY)
            .apply {
                if (ocrEnabled) {
                    withArgument(GeneralServerFlag.USE_PLUGINS, OCR_PLUGIN)
                }
            }
    }

    /**
     * Names the process listening on [port], e.g. an Appium left by a
     * run stopped with Ctrl+C, or one started for Appium Inspector.
     * It is never killed: it may belong to someone else.
     */
    private fun describePortOwner(port: Int): String {
        val pid = commands.execute("lsof", "-nP", "-iTCP:$port", "-sTCP:LISTEN", "-t")
            .output
            .lineSequence()
            .map(String::trim)
            .firstOrNull(String::isNotEmpty)
            ?: return ""

        val command = commands.execute("ps", "-p", pid, "-o", "command=").output.trim()

        return " by pid $pid" + if (command.isEmpty()) "" else " ($command)"
    }

    /** Binds the address Appium will use: a wildcard bind succeeds on macOS even when 127.0.0.1 is taken. */
    private fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port, 0, InetAddress.getByName(LOCALHOST)).use {
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        const val LOCALHOST = "127.0.0.1"
        // console:file. The file keeps everything to explain a failed session.
        const val APPIUM_LOG_LEVEL = "error:debug"
        val APPIUM_LOG_DIR = File("build/appium-logs")
        const val STARTUP_TIMEOUT_SECONDS = 30L
        const val OCR_PLUGIN = "ocr"
    }
}
