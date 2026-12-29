package io.github.january.appium.runtime

import io.github.january.appium.config.FrameworkConfig
import io.github.january.appium.config.FrameworkConfigLoader
import io.github.january.appium.device.config.DeviceConfigLoader
import io.github.january.appium.device.config.DeviceConfigValidator
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.device.platforms.AndroidEmulatorManager
import io.github.january.appium.device.platforms.IOSSimulatorManager
import io.github.january.appium.device.pool.DevicePool
import io.github.january.appium.driver.DriverManager
import io.github.january.appium.driver.factory.AndroidDriverFactory
import io.github.january.appium.driver.factory.IOSDriverFactory
import io.github.january.appium.driver.options.AndroidOptionsFactory
import io.github.january.appium.driver.options.IOSOptionsFactory
import io.github.january.appium.server.AppiumServerFactory
import io.github.january.appium.server.AppiumServerManager
import org.apache.logging.log4j.kotlin.logger

class FrameworkRuntime private constructor(
    val config: FrameworkConfig,
    val devices: List<Device>,
    val devicePool: DevicePool,
    val serverManager: AppiumServerManager,
    val driverManager: DriverManager,
    private val isAndroidRun: Boolean,
    private val emulatorManager: AndroidEmulatorManager,
    private val simulatorManager: IOSSimulatorManager
) {

    private val lifecycleLock = Any()

    private var state = State.CREATED

    fun start() {
        synchronized(lifecycleLock) {
            check(state == State.CREATED) {
                "FrameworkRuntime cannot be started from state $state"
            }

            logger.info {
                "Start runtime for devices: " +
                        devices.joinToString { device -> device.id }
            }

            try {
                bootDevices()

                serverManager.startServersForDevices(devices)

                state = State.STARTED

                logger.info { "Runtime started" }
            } catch (startException: Exception) {
                cleanup().forEach(startException::addSuppressed)

                state = State.STOPPED

                throw IllegalStateException(
                    "Failed to start mobile framework runtime",
                    startException
                )
            }
        }
    }

    fun stop() {
        synchronized(lifecycleLock) {
            if (state == State.STOPPED) {
                return
            }

            logger.info { "Stop runtime" }

            val failures = cleanup()

            state = State.STOPPED

            if (failures.isNotEmpty()) {
                val exception = IllegalStateException(
                    "FrameworkRuntime stopped with " +
                            "${failures.size} cleanup failure(s)"
                )

                failures.forEach(exception::addSuppressed)

                throw exception
            }
        }
    }

    fun isStarted(): Boolean {
        return synchronized(lifecycleLock) {
            state == State.STARTED
        }
    }

    private fun bootDevices() {
        if (isAndroidRun) {
            emulatorManager.bootEmulators(devices)
        } else {
            simulatorManager.bootSimulators(devices)
        }
    }

    private fun shutdownDevices() {
        if (isAndroidRun) {
            emulatorManager.shutdownEmulators(devices)
        } else {
            simulatorManager.shutdownSimulators(devices)
        }
    }

    /** Runs every cleanup step even if some fail; returns their failures. */
    private fun cleanup(): List<Throwable> {
        val failures = mutableListOf<Throwable>()

        runCleanupStep(failures, "quit mobile drivers") { driverManager.quitAllDrivers() }
        runCleanupStep(failures, "stop Appium servers") { serverManager.stopAllServers() }
        runCleanupStep(failures, "shutdown mobile devices") { shutdownDevices() }
        runCleanupStep(failures, "clear DevicePool") { devicePool.clear() }

        return failures
    }

    private fun runCleanupStep(
        failures: MutableList<Throwable>,
        stepName: String,
        action: () -> Unit
    ) {
        try {
            action()
        } catch (exception: Exception) {
            failures += IllegalStateException(
                "Failed to $stepName",
                exception
            )
        }
    }

    private enum class State {
        CREATED,
        STARTED,
        STOPPED
    }

    companion object {

        fun create(
            deviceIds: List<String>,
            config: FrameworkConfig = FrameworkConfigLoader.load(),
            deviceConfig: DeviceConfig = DeviceConfigLoader.load()
        ): FrameworkRuntime {
            val selectedDevices = selectDevices(
                availableDevices = deviceConfig.devices,
                requestedIds = deviceIds
            )

            val isAndroidRun = requireSinglePlatform(selectedDevices)

            DeviceConfigValidator.validate(
                DeviceConfig(devices = selectedDevices)
            )

            val devicePool = DevicePool().apply {
                initialize(selectedDevices)
            }

            val serverFactory = AppiumServerFactory(
                appiumJsPath = config.appiumJsPath
            )

            val serverManager = AppiumServerManager(
                serverFactory = serverFactory
            )

            val emulatorManager = AndroidEmulatorManager(
                headless = config.emulatorHeadless
            )

            val driverManager = if (isAndroidRun) {
                createAndroidDriverManager(
                    config = config,
                    serverManager = serverManager,
                    emulatorManager = emulatorManager
                )
            } else {
                createIosDriverManager(
                    config = config,
                    devices = selectedDevices,
                    serverManager = serverManager
                )
            }

            return FrameworkRuntime(
                config = config,
                devices = selectedDevices,
                devicePool = devicePool,
                serverManager = serverManager,
                driverManager = driverManager,
                isAndroidRun = isAndroidRun,
                emulatorManager = emulatorManager,
                simulatorManager = IOSSimulatorManager()
            )
        }

        private fun selectDevices(
            availableDevices: List<Device>,
            requestedIds: List<String>
        ): List<Device> {
            require(requestedIds.isNotEmpty()) {
                "At least one device id must be provided"
            }

            val normalizedIds = requestedIds.map(String::trim)

            require(normalizedIds.none(String::isBlank)) {
                "Device ids must not be blank"
            }

            val duplicateRequestedIds = normalizedIds
                .groupingBy { id -> id }
                .eachCount()
                .filterValues { count -> count > 1 }
                .keys

            require(duplicateRequestedIds.isEmpty()) {
                "Duplicate requested device ids: " +
                        duplicateRequestedIds.joinToString()
            }

            val devicesById = availableDevices.groupBy(Device::id)

            return normalizedIds.map { requestedId ->
                val matchingDevices = devicesById[requestedId]
                    ?: error(
                        // Quotes make stray spaces in an id visible.
                        "Device '$requestedId' was not found in devices.yml. " +
                                "Configured ids: " +
                                availableDevices.joinToString { device -> "'${device.id}'" }
                    )

                require(matchingDevices.size == 1) {
                    "Device id '$requestedId' is configured " +
                            "${matchingDevices.size} times in devices.yml"
                }

                matchingDevices.single()
            }
        }

        /** Fails on a mix of platforms; returns true for an Android run. */
        private fun requireSinglePlatform(
            devices: List<Device>
        ): Boolean {
            val isAndroidRun = devices.all(Device::isAndroid)
            val isIosRun = devices.all(Device::isIos)

            require(isAndroidRun || isIosRun) {
                val configuredPlatforms = devices.joinToString { device ->
                    "${device.id}=${device.platformName}"
                }

                "Devices from different platforms cannot be used " +
                        "in the same run: $configuredPlatforms"
            }

            return isAndroidRun
        }

        private fun createAndroidDriverManager(
            config: FrameworkConfig,
            serverManager: AppiumServerManager,
            emulatorManager: AndroidEmulatorManager
        ): DriverManager {
            val optionsFactory = AndroidOptionsFactory(
                appPath = config.requireAndroidAppPath()
            )

            val driverFactory = AndroidDriverFactory(
                optionsFactory = optionsFactory,
                serverManager = serverManager,
                emulatorManager = emulatorManager
            )

            return DriverManager.forAndroid(driverFactory)
        }

        private fun createIosDriverManager(
            config: FrameworkConfig,
            devices: List<Device>,
            serverManager: AppiumServerManager
        ): DriverManager {
            val hasSimulators = devices.any(Device::isEmulator)
            val hasRealDevices = devices.any { !it.isEmulator }

            // A device type absent from the run gets a blank path,
            // so a stale path in the config does not stop the run.
            val simulatorAppPath = if (hasSimulators) config.requireIosSimulatorAppPath() else ""
            val realDeviceAppPath = if (hasRealDevices) config.requireIosRealDeviceAppPath() else ""

            val optionsFactory = IOSOptionsFactory(
                simulatorAppPath = simulatorAppPath,
                realDeviceAppPath = realDeviceAppPath,
                simulatorHeadless = config.emulatorHeadless
            )

            val driverFactory = IOSDriverFactory(
                optionsFactory = optionsFactory,
                serverManager = serverManager
            )

            return DriverManager.forIos(driverFactory)
        }
    }
}