package io.github.january.appium.server

import io.appium.java_client.service.local.AppiumDriverLocalService
import io.github.january.appium.device.data.Device
import io.github.january.appium.util.waitUntil
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.apache.logging.log4j.kotlin.logger
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class AppiumServerManager(
    private val serverFactory: AppiumServerFactory
) {

    private val servers =
        ConcurrentHashMap<String, AppiumDriverLocalService>()

    private val lifecycleLock = Any()

    fun startServersForDevices(
        devices: List<Device>
    ) {
        require(devices.isNotEmpty()) {
            "At least one device is required to start Appium servers"
        }

        synchronized(lifecycleLock) {
            val devicesToStart = devices.filter { device ->
                servers[device.id]?.isRunning != true
            }

            // Each server takes seconds to boot node: start them all at once.
            val failures = runBlocking {
                devicesToStart
                    .map { device ->
                        async(IO) {
                            runCatching {
                                startServer(device)
                            }.exceptionOrNull()
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
            }

            if (failures.isNotEmpty()) {
                val startException = IllegalStateException(
                    "Failed to start ${failures.size} Appium server(s)",
                    failures.first()
                )

                failures.drop(1).forEach(startException::addSuppressed)

                rollbackStartedServers(
                    deviceIds = devicesToStart.map(Device::id),
                    startException = startException
                )

                throw startException
            }
        }
    }

    /**
     * Restarts the server of [device] if it crashed or hung, so the rest
     * of the run goes on instead of failing every test on this device.
     * The log of the failed server is kept next to the new one.
     */
    fun ensureServerRunning(
        device: Device
    ) {
        if (servers[device.id]?.isRunning == true) {
            return
        }

        synchronized(lifecycleLock) {
            val server = servers[device.id]
                ?: error("Appium server for device '${device.id}' has not been started")

            if (server.isRunning) {
                return
            }

            logger.warn { "Appium server for '${device.id}' is not running, restarting it" }

            // A hung server still holds the port: stop() kills its process.
            serverFactory.stopServerInstance(server)
            servers.remove(device.id, server)

            servers[device.id] = serverFactory.createAndStartServer(
                device = device,
                keepPreviousLog = true
            )
        }
    }

    /**
     * `isRunning` only says the process is up. Before a session,
     * ask the server itself via GET /status, the same probe Appium
     * clients use, so a busy or hung server is caught early.
     */
    fun waitForServerReady(
        device: Device,
        timeout: Duration = DEFAULT_READY_TIMEOUT
    ) {
        val baseUrl = getServerUrlForDevice(device)
            .toString()
            .trimEnd('/')

        val statusUrl = URI("$baseUrl/status").toURL()

        val isReady = waitUntil(timeout, READY_POLL_INTERVAL) {
            respondsOk(statusUrl)
        }

        check(isReady) {
            "Appium server for device '${device.id}' " +
                    "did not answer $statusUrl within $timeout"
        }
    }

    private fun respondsOk(url: URL): Boolean {
        return runCatching {
            val connection = url.openConnection() as HttpURLConnection

            try {
                connection.connectTimeout = HTTP_TIMEOUT_MILLIS
                connection.readTimeout = HTTP_TIMEOUT_MILLIS
                connection.responseCode == HttpURLConnection.HTTP_OK
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun getServerForDevice(
        device: Device
    ): AppiumDriverLocalService {
        val server = servers[device.id]
            ?: error(
                "Appium server for device '${device.id}' " +
                        "has not been started"
            )

        check(server.isRunning) {
            "Appium server for device '${device.id}' is not running"
        }

        return server
    }

    fun getServerUrlForDevice(
        device: Device
    ): URL {
        return getServerForDevice(device).url
    }

    internal fun isServerRunningForDevice(
        device: Device
    ): Boolean {
        return servers[device.id]?.isRunning == true
    }

    fun stopAllServers() {
        synchronized(lifecycleLock) {
            val failures = mutableListOf<Throwable>()

            servers.keys
                .toList()
                .asReversed()
                .forEach { deviceId ->
                    try {
                        stopServer(deviceId)
                    } catch (exception: Exception) {
                        failures += IllegalStateException(
                            "Failed to stop Appium server " +
                                    "for device '$deviceId'",
                            exception
                        )
                    }
                }

            if (failures.isNotEmpty()) {
                val exception = IllegalStateException(
                    "Failed to stop ${failures.size} Appium server(s)"
                )

                failures.forEach(exception::addSuppressed)

                throw exception
            }
        }
    }

    private fun startServer(
        device: Device
    ): AppiumDriverLocalService {
        val existingServer = servers[device.id]

        if (existingServer?.isRunning == true) {
            return existingServer
        }

        if (existingServer != null) {
            servers.remove(device.id, existingServer)
        }

        val server = serverFactory.createAndStartServer(device)

        servers[device.id] = server

        return server
    }

    private fun stopServer(
        deviceId: String
    ) {
        val server = servers[deviceId]
            ?: return

        serverFactory.stopServerInstance(server)

        servers.remove(deviceId, server)
    }

    private fun rollbackStartedServers(
        deviceIds: List<String>,
        startException: Exception
    ) {
        deviceIds
            .asReversed()
            .forEach { deviceId ->
                try {
                    stopServer(deviceId)
                } catch (cleanupException: Exception) {
                    startException.addSuppressed(cleanupException)
                }
            }
    }

    private companion object {
        val DEFAULT_READY_TIMEOUT = 90.seconds
        val READY_POLL_INTERVAL = 1.seconds
        const val HTTP_TIMEOUT_MILLIS = 2_000
    }
}
