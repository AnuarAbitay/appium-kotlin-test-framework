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
        val options = optionsFactory.create(device, appLanguage)

        return startSession(device, serverManager) { serverUrl -> IOSDriver(serverUrl, options) }
            .also { optionsFactory.markWdaBuilt(device) }
    }
}
