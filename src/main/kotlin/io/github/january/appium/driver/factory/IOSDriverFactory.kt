package io.github.january.appium.driver.factory

import io.appium.java_client.ios.IOSDriver
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.driver.options.IOSOptionsFactory
import io.github.january.appium.server.AppiumServerManager

class IOSDriverFactory(
    private val optionsFactory: IOSOptionsFactory,
    private val serverManager: AppiumServerManager
) {

    fun createDriverForDevice(
        device: IOSDevice,
        appLanguage: AppLanguage
    ): IOSDriver {
        serverManager.ensureServerRunning(device)

        serverManager.waitForServerReady(device)

        val options = optionsFactory.create(device, appLanguage)
        val serverUrl = serverManager.getServerUrlForDevice(device)

        val driver = try {
            IOSDriver(
                serverUrl,
                options
            )
        } catch (exception: Exception) {
            // Selenium adds host and build info after the first line.
            val reason = exception.message?.lineSequence()?.firstOrNull()

            throw IllegalStateException(
                "Failed to create iOS driver " +
                        "for device '${device.id}' " +
                        "using Appium server '$serverUrl': $reason",
                exception
            )
        }

        optionsFactory.markWdaBuilt(device)

        return driver
    }
}
