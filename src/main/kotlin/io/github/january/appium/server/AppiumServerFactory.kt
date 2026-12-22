package io.github.january.appium.server

import io.appium.java_client.service.local.AppiumDriverLocalService
import io.appium.java_client.service.local.AppiumServiceBuilder
import io.appium.java_client.service.local.flags.GeneralServerFlag
import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.device.data.Device
import org.apache.logging.log4j.kotlin.logger
import java.io.File
import java.net.ServerSocket
import java.time.Duration

class AppiumServerFactory(
    appiumJsPath: String,
    private val ocrEnabled: Boolean = false
) {

    private val appiumJsFile = File(appiumJsPath)

    init {
        require(appiumJsPath.isNotBlank()) {
            "Appium main.js path must not be blank"
        }

        require(appiumJsFile.isFile) {
            "Appium main.js was not found: " +
                    appiumJsFile.absolutePath
        }
    }

    fun createAndStartServer(
        device: Device
    ): AppiumDriverLocalService {
        releasePortFromStaleAppium(device.serverPort)

        require(isPortAvailable(device.serverPort)) {
            "Appium server port ${device.serverPort} " +
                    "for device '${device.id}' is already in use"
        }

        val service = AppiumDriverLocalService.buildService(
            createServiceBuilder(device)
        )

        try {
            service.start()

            check(service.isRunning) {
                "Appium server for device '${device.id}' " +
                        "did not start on port ${device.serverPort}"
            }

            logger.info {
                "Appium server for '${device.id}' started at ${service.url}"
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
        device: Device
    ): AppiumServiceBuilder {
        return AppiumServiceBuilder()
            .withIPAddress(LOCALHOST)
            .usingPort(device.serverPort)
            .withAppiumJS(appiumJsFile)
            .withTimeout(
                Duration.ofSeconds(STARTUP_TIMEOUT_SECONDS)
            )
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
     * A previous run killed with Ctrl+C or a crashed JVM leaves its
     * Appium server alive and the port busy. Only a process that is
     * an Appium server is killed: anything else on the port is
     * reported by the port check instead.
     */
    private fun releasePortFromStaleAppium(port: Int) {
        if (isPortAvailable(port)) {
            return
        }

        val pids = CommandExecutor.execute(
            "lsof", "-nP", "-iTCP:$port", "-sTCP:LISTEN", "-t"
        ).output.lines().map(String::trim).filter(String::isNotEmpty)

        pids.forEach { pid ->
            val command = CommandExecutor.execute(
                "ps", "-p", pid, "-o", "command="
            ).output

            if ("appium" in command.lowercase()) {
                logger.warn { "Kill stale Appium server on port $port (pid $pid)" }
                CommandExecutor.execute("kill", "-9", pid)
            }
        }

        // The OS frees the port shortly after the process dies.
        repeat(PORT_RELEASE_CHECKS) {
            if (isPortAvailable(port)) {
                return
            }

            Thread.sleep(PORT_RELEASE_POLL_MILLIS)
        }
    }

    private fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port).use {
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        const val LOCALHOST = "127.0.0.1"
        const val APPIUM_LOG_LEVEL = "error"
        const val STARTUP_TIMEOUT_SECONDS = 30L
        const val OCR_PLUGIN = "ocr"
        const val PORT_RELEASE_CHECKS = 10
        const val PORT_RELEASE_POLL_MILLIS = 500L
    }
}
