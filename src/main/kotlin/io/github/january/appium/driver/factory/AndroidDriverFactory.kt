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
        serverManager.ensureServerRunning(device)

        if (device.isEmulator) {
            // An emulator can crash or drop out of ADB between tests
            // (a restarted ADB server): check it before the session.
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
            // Selenium adds host and build info after the first line.
            val reason = exception.message?.lineSequence()?.firstOrNull()

            throw IllegalStateException(
                "Failed to create Android driver " +
                        "for device '${device.id}' " +
                        "using Appium server '$serverUrl': $reason",
                exception
            )
        }

        optionsFactory.markAppInstalled(device)

        return driver
    }

    private companion object {
        /**
         * UiAutomator2 settings applied to every session. Everything else
         * stays at Appium defaults, so locators work as in Appium Inspector.
         *
         * An app on Jetpack Compose whose test tags have no `package:id/`
         * prefix needs `driver.setSetting("disableIdLocatorAutocompletion", true)`:
         * otherwise Appium adds the prefix to `AppiumBy.id` and finds nothing.
         */
        val SESSION_SETTINGS = mapOf(
            // Do not wait for the UI to become idle before every action:
            // animated apps never become idle, every action gets slow.
            "waitForIdleTimeout" to 0,
            // Do not wait for the system to confirm a tap or typed text:
            // the action still runs, explicit waits in pages check its result.
            "actionAcknowledgmentTimeout" to 0
        )
    }
}
