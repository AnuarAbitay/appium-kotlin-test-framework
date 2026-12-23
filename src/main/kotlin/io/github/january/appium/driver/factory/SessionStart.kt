package io.github.january.appium.driver.factory

import io.appium.java_client.AppiumDriver
import io.github.january.appium.device.data.Device
import io.github.january.appium.server.AppiumServerManager
import java.net.URL

/**
 * Steps every platform takes to start a session: makes sure the Appium
 * server of [device] runs and answers, then [create]s the driver on it.
 * A failure names the reason from Appium.
 */
internal fun <D : AppiumDriver> startSession(
    device: Device,
    serverManager: AppiumServerManager,
    create: (serverUrl: URL) -> D
): D {
    serverManager.ensureServerRunning(device)
    serverManager.waitForServerReady(device)

    val serverUrl = serverManager.getServerUrlForDevice(device)

    return try {
        create(serverUrl)
    } catch (exception: Exception) {
        // Selenium adds host and build info after the first line.
        val reason = exception.message?.lineSequence()?.firstOrNull()

        throw IllegalStateException(
            "Failed to create ${device.platformName} driver for device '${device.id}' " +
                    "using Appium server '$serverUrl': $reason",
            exception
        )
    }
}
