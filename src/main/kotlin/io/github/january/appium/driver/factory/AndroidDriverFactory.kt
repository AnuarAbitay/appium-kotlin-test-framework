package io.github.january.appium.driver.factory

import io.appium.java_client.android.AndroidDriver
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.platforms.AndroidEmulatorManager
import io.github.january.appium.driver.options.AndroidOptionsFactory
import io.github.january.appium.server.AppiumServerManager

class AndroidDriverFactory(
    private val optionsFactory: AndroidOptionsFactory,
    private val serverManager: AppiumServerManager,
    private val emulatorManager: AndroidEmulatorManager
) {

    fun createDriverForDevice(
        device: AndroidDevice,
        appLanguage: AppLanguage
    ): AndroidDriver {
        check(serverManager.isServerRunningForDevice(device)) {
            "Appium server for Android device '${device.id}' " +
                    "is not running"
        }

        if (device.isEmulator) {
            staggerSessionStart(device)

            // An emulator can drop out of ADB between tests (a crash,
            // a restarted ADB server): check it before installing the app.
            emulatorManager.waitForAvdReady(device.udid)
        }

        serverManager.waitForServerReady(device)

        val options = optionsFactory.create(device, appLanguage)
        val serverUrl = serverManager.getServerUrlForDevice(device)

        val driver = try {
            AndroidDriver(
                serverUrl,
                options
            ).apply {
                try {
                    setSettings(SESSION_SETTINGS)
                } catch (exception: Exception) {
                    runCatching(::quit)
                    throw exception
                }
            }
        } catch (exception: Exception) {
            throw IllegalStateException(
                "Failed to create Android driver " +
                        "for device '${device.id}' " +
                        "using Appium server '$serverUrl'",
                exception
            )
        }

        optionsFactory.markAppInstalled(device)

        return driver
    }

    /**
     * Parallel tests start at the same moment, and the first session
     * on every emulator installs the app with adb: emulators sharing
     * one host slow each other down. A small per-emulator delay (0, 150, 300 ms...)
     * spreads the installs.
     */
    private fun staggerSessionStart(device: AndroidDevice) {
        val avdPort = device.avdPort
            ?: return

        val emulatorIndex = ((avdPort - FIRST_AVD_PORT) / AVD_PORT_STEP)
            .coerceAtLeast(0)

        Thread.sleep(emulatorIndex * STAGGER_STEP_MILLIS)
    }

    private companion object {
        // Emulator console ports go 5554, 5556, ...: adb takes the odd one.
        const val FIRST_AVD_PORT = 5554
        const val AVD_PORT_STEP = 2
        const val STAGGER_STEP_MILLIS = 150L

        // UiAutomator2 waits for the UI to become idle before every
        // action by default; animated apps make that slow and flaky.
        val SESSION_SETTINGS = mapOf(
            "waitForIdleTimeout" to 0,
            "waitForSelectorTimeout" to 5_000,
            "actionAcknowledgmentTimeout" to 0,
            "ignoreUnimportantViews" to true,
            "disableIdLocatorAutocompletion" to true
        )
    }
}
