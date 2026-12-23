package io.github.january.appium.driver

import io.appium.java_client.AppiumDriver
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.driver.factory.AndroidDriverFactory
import io.github.january.appium.driver.factory.IOSDriverFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import org.apache.logging.log4j.kotlin.logger

class DriverManager private constructor(
    private val platformName: String,
    private val supportsDevice: (Device) -> Boolean,
    private val driverFactory: (Device, AppLanguage) -> AppiumDriver
) {

    private val drivers =
        ConcurrentHashMap<String, AppiumDriver>()

    // Starting many sessions at once overloads the host (WDA builds,
    // UiAutomator2 installs), so only a few start at the same time.
    private val sessionStartPermits =
        Semaphore(MAX_PARALLEL_SESSION_STARTS, true)

    fun createDriverForDevice(
        device: Device,
        appLanguage: AppLanguage
    ): AppiumDriver {
        require(supportsDevice(device)) {
            "DriverManager is configured for $platformName, " +
                    "but device '${device.id}' uses platform " +
                    "'${device.platformName}'"
        }

        drivers[device.id]?.let { existingDriver ->
            return existingDriver
        }

        val createdDriver = createDriverWithRetry(device, appLanguage)

        val existingDriver = drivers.putIfAbsent(
            device.id,
            createdDriver
        )

        if (existingDriver != null) {
            runCatching {
                createdDriver.quit()
            }

            return existingDriver
        }

        return createdDriver
    }

    fun getDriverForDevice(
        device: Device
    ): AppiumDriver {
        return drivers[device.id]
            ?: error(
                "Driver for device '${device.id}' " +
                        "has not been created"
            )
    }

    fun hasDriverForDevice(
        device: Device
    ): Boolean {
        return drivers.containsKey(device.id)
    }

    fun quitDriverForDevice(
        device: Device
    ) {
        val driver = drivers.remove(device.id)
            ?: return

        try {
            driver.quit()
        } catch (exception: Exception) {
            throw IllegalStateException(
                "Failed to quit driver for device '${device.id}'",
                exception
            )
        }
    }

    fun quitAllDrivers() {
        val failures = mutableListOf<Throwable>()

        drivers.entries
            .toList()
            .forEach { (deviceId, driver) ->
                try {
                    driver.quit()
                } catch (exception: Exception) {
                    failures += IllegalStateException(
                        "Failed to quit driver for device '$deviceId'",
                        exception
                    )
                } finally {
                    drivers.remove(deviceId)
                }
            }

        check(failures.isEmpty()) {
            buildString {
                append("Failed to quit ")
                append(failures.size)
                append(" driver(s): ")

                append(
                    failures.joinToString { failure ->
                        failure.message.orEmpty()
                    }
                )
            }
        }
    }

    private fun createDriverWithRetry(
        device: Device,
        appLanguage: AppLanguage
    ): AppiumDriver {
        var lastFailure: Exception? = null
        var backoffMillis = INITIAL_BACKOFF_MILLIS

        repeat(MAX_ATTEMPTS) { attempt ->
            sessionStartPermits.acquire()

            try {
                return driverFactory(device, appLanguage).also {
                    logger.info { "Session started on '${device.id}'" }
                }
            } catch (exception: Exception) {
                logger.warn {
                    "Session start ${attempt + 1}/$MAX_ATTEMPTS " +
                            "on '${device.id}' failed: ${exception.message}"
                }

                lastFailure?.let(exception::addSuppressed)
                lastFailure = exception
            } finally {
                sessionStartPermits.release()
            }

            if (attempt < MAX_ATTEMPTS - 1) {
                Thread.sleep(backoffMillis)
                backoffMillis = (backoffMillis * 2)
                    .coerceAtMost(MAX_BACKOFF_MILLIS)
            }
        }

        throw IllegalStateException(
            "Failed to create driver for device '${device.id}' " +
                    "after $MAX_ATTEMPTS attempts: ${lastFailure?.message}",
            lastFailure
        )
    }

    companion object {

        private const val MAX_PARALLEL_SESSION_STARTS = 2
        private const val MAX_ATTEMPTS = 3
        private const val INITIAL_BACKOFF_MILLIS = 5_000L
        private const val MAX_BACKOFF_MILLIS = 30_000L

        fun forAndroid(
            androidDriverFactory: AndroidDriverFactory
        ): DriverManager {
            return DriverManager(
                platformName = AndroidDevice.PLATFORM_NAME,
                supportsDevice = Device::isAndroid,
                // createDriverForDevice checks supportsDevice first.
                driverFactory = { device, appLanguage ->
                    androidDriverFactory
                        .createDriverForDevice(device as AndroidDevice, appLanguage)
                }
            )
        }

        fun forIos(
            iosDriverFactory: IOSDriverFactory
        ): DriverManager {
            return DriverManager(
                platformName = IOSDevice.PLATFORM_NAME,
                supportsDevice = Device::isIos,
                // createDriverForDevice checks supportsDevice first.
                driverFactory = { device, appLanguage ->
                    iosDriverFactory
                        .createDriverForDevice(device as IOSDevice, appLanguage)
                }
            )
        }
    }
}