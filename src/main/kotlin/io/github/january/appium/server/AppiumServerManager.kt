package io.github.january.appium.server

import io.appium.java_client.service.local.AppiumDriverLocalService
import io.github.january.appium.device.data.Device
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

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

        validateDevices(devices)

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
                                startServerForDeviceInternal(device)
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

        val deadline = System.nanoTime() + timeout.toNanos()

        while (System.nanoTime() < deadline) {
            if (respondsOk(statusUrl)) {
                return
            }

            Thread.sleep(READY_POLL_MILLIS)
        }

        error(
            "Appium server for device '${device.id}' " +
                    "did not answer $statusUrl within $timeout"
        )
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

    fun startServerForDevice(
        device: Device
    ): AppiumDriverLocalService {
        return synchronized(lifecycleLock) {
            startServerForDeviceInternal(device)
        }
    }

    fun getServerForDevice(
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

    fun isServerRunningForDevice(
        device: Device
    ): Boolean {
        return servers[device.id]?.isRunning == true
    }

    fun stopServerForDevice(
        device: Device
    ) {
        synchronized(lifecycleLock) {
            stopServerForDeviceInternal(device.id)
        }
    }

    fun stopAllServers() {
        synchronized(lifecycleLock) {
            val failures = mutableListOf<Throwable>()

            servers.keys
                .toList()
                .asReversed()
                .forEach { deviceId ->
                    try {
                        stopServerForDeviceInternal(deviceId)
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

    private fun startServerForDeviceInternal(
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

    private fun stopServerForDeviceInternal(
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
                    stopServerForDeviceInternal(deviceId)
                } catch (cleanupException: Exception) {
                    startException.addSuppressed(cleanupException)
                }
            }
    }

    private fun validateDevices(
        devices: List<Device>
    ) {
        val duplicateIds = devices
            .groupingBy(Device::id)
            .eachCount()
            .filterValues { count -> count > 1 }
            .keys

        require(duplicateIds.isEmpty()) {
            "Duplicate device ids: ${duplicateIds.joinToString()}"
        }

        val duplicatePorts = devices
            .groupingBy(Device::serverPort)
            .eachCount()
            .filterValues { count -> count > 1 }
            .keys

        require(duplicatePorts.isEmpty()) {
            "Duplicate Appium server ports: " +
                    duplicatePorts.joinToString()
        }
    }

    private companion object {
        val DEFAULT_READY_TIMEOUT: Duration = Duration.ofSeconds(90)
        const val READY_POLL_MILLIS = 1_000L
        const val HTTP_TIMEOUT_MILLIS = 2_000
    }
}
