package io.github.january.appium.driver

import io.appium.java_client.AppiumDriver
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.driver.factory.AndroidDriverFactory
import io.github.january.appium.driver.factory.IOSDriverFactory
import io.github.january.appium.util.withTimeLimit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import org.apache.logging.log4j.kotlin.logger
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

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

        // DevicePool gives a device to one test at a time and every test
        // quits its session: a session here means that broke somewhere.
        check(!drivers.containsKey(device.id)) {
            "Device '${device.id}' already has a session: " +
                    "quit it before starting another one"
        }

        val driver = createDriverWithRetry(device, appLanguage)
        drivers[device.id] = driver

        return driver
    }

    fun quitDriverForDevice(
        device: Device
    ) {
        val driver = drivers.remove(device.id)
            ?: return

        try {
            quit(driver, device.id)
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
                    quit(driver, deviceId)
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

    // An Appium that stopped answering must not hold the device: the next
    // session start checks the server and restarts a dead one.
    private fun quit(driver: AppiumDriver, deviceId: String) {
        withTimeLimit(QUIT_TIMEOUT, "Quit of the session on '$deviceId'") { driver.quit() }
    }

    private fun createDriverWithRetry(
        device: Device,
        appLanguage: AppLanguage
    ): AppiumDriver {
        var lastFailure: Exception? = null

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
                // 5 s, then 10 s: time for a stuck WDA or UiAutomator2 server to recover.
                Thread.sleep((RETRY_PAUSE * (attempt + 1)).inWholeMilliseconds)
            }
        }

        throw IllegalStateException(
            "Failed to create driver for device '${device.id}' " +
                    "after $MAX_ATTEMPTS attempts: ${lastFailure?.message}",
            lastFailure
        )
    }

    companion object {

        // Limits only session starts: started tests still run in parallel.
        // Not tied to junit parallelism: raise it only on a host that can
        // build WDA or install the app on more devices at once.
        private const val MAX_PARALLEL_SESSION_STARTS = 2
        private const val MAX_ATTEMPTS = 3
        private val RETRY_PAUSE = 5.seconds
        private val QUIT_TIMEOUT = 1.minutes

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