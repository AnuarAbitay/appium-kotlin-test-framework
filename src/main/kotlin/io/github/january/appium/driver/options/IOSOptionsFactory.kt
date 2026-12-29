package io.github.january.appium.driver.options

import io.appium.java_client.ios.options.XCUITestOptions
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.IOSDevice
import java.io.File
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

class IOSOptionsFactory(
    simulatorAppPath: String,
    realDeviceAppPath: String,
    private val simulatorHeadless: Boolean = true
) {

    private val simulatorApp = findApp(simulatorAppPath, SIMULATOR)
    private val realDeviceApp = findApp(realDeviceAppPath, REAL_DEVICE)

    /**
     * Real devices whose WebDriverAgent was already built in this run.
     * Building WDA with xcodebuild takes minutes, so only the first
     * session on a device builds it, later sessions reuse the build.
     */
    private val devicesWithBuiltWda: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

    fun create(
        device: IOSDevice,
        appLanguage: AppLanguage
    ): XCUITestOptions {
        val app = resolveApplication(device)

        val options = XCUITestOptions()
            .setPlatformVersion(device.platformVersion)
            .setDeviceName(device.deviceName)
            .setUdid(device.udid)

            .setApp(app.absolutePath)
            .setBundleId(device.bundleId)

            .setLanguage(appLanguage.language)
            .setLocale(appLanguage.iosLocale)

            .setWdaLocalPort(device.wdaLocalPort)
            // Parallel xcodebuild runs clash on a shared WDA build folder.
            .setDerivedDataPath(wdaDerivedDataPath(device))
            .setWdaStartupRetries(WDA_STARTUP_RETRIES)
            .setWdaStartupRetryInterval(WDA_STARTUP_RETRY_INTERVAL)
            .setWdaLaunchTimeout(WDA_LAUNCH_TIMEOUT)

            // Lifecycle: the app is closed after each session.
            .setShouldTerminateApp(true)
            // Animated apps are never "idle": do not wait for it.
            .setWaitForQuiescence(false)
            .setNewCommandTimeout(NEW_COMMAND_TIMEOUT)
            // At the default 60 keys a second the keyboard drops a letter while
            // it switches case after a capital one: "Mobile" arrives as "Mbile".
            .setMaxTypingFrequency(MAX_TYPING_FREQUENCY)

        if (device.isEmulator) {
            applySimulatorOptions(options, device)
        } else {
            applyRealDeviceOptions(options, device)
        }

        return options
    }

    /** Call after a session started, so later sessions reuse the WDA build. */
    fun markWdaBuilt(device: IOSDevice) {
        if (!device.isEmulator) {
            devicesWithBuiltWda += device.id
        }
    }

    private fun applySimulatorOptions(
        options: XCUITestOptions,
        device: IOSDevice
    ) {
        options
            // The framework boots simulators without a window. Unless told
            // so, Appium restarts the simulator to show one: where it cannot
            // see its own window (Xcode 27 DeviceHub), on every session.
            .setIsHeadless(simulatorHeadless)
            .setReduceMotion(true)
            // System alerts (permissions, notifications) would block taps.
            .setAutoAcceptAlerts(true)
            // With a hardware keyboard the software one never appears
            // and keyboard-related steps behave unlike a real phone.
            .setConnectHardwareKeyboard(false)
            .setShowXcodeLog(false)

            // Reuse the WDA already running on the simulator: reinstalling
            // it costs time on every session. If it does not answer,
            // Appium starts a new one.
            .setUsePrebuiltWda(false)
            .setUseNewWDA(false)
            .setWdaConnectionTimeout(WDA_CONNECTION_TIMEOUT)
            // Several simulators share one Mac: a separate test manager
            // per device avoids XCTest cross-talk between them.
            .setShouldUseSingletonTestManager(false)

        // Own WDA bundle id per simulator: parallel installs of the
        // same bundle id overwrite each other.
        options.setCapability(
            "appium:updatedWDABundleId",
            "$WDA_BUNDLE_ID_PREFIX.${device.udid.take(8)}"
        )
    }

    private fun applyRealDeviceOptions(
        options: XCUITestOptions,
        device: IOSDevice
    ) {
        options
            // Reinstall the app for a clean state, as on simulators.
            .setNoReset(false)
            .setShowIosLog(false)

        if (device.id in devicesWithBuiltWda) {
            options
                .setUsePrebuiltWda(true)
                // Install the app while WDA starts, not after it.
                .setAppInstallStrategy("parallel")
        }
    }

    private fun wdaDerivedDataPath(device: IOSDevice): String {
        return File(
            System.getProperty("user.home"),
            "Library/Developer/Xcode/DerivedData/AppiumWDA/${device.udid}"
        ).path
    }

    private fun resolveApplication(device: IOSDevice): File {
        val app = if (device.isEmulator) simulatorApp else realDeviceApp
        val deviceType = if (device.isEmulator) SIMULATOR else REAL_DEVICE

        return requireNotNull(app) {
            "$deviceType application path is not configured"
        }
    }

    private companion object {
        const val SIMULATOR = "iOS Simulator"
        const val REAL_DEVICE = "iOS real device"

        /**
         * Checks the app at start, before any device boots.
         * A blank path means this device type is not used in the run.
         */
        fun findApp(path: String, deviceType: String): File? {
            if (path.isBlank()) return null

            val app = File(path).absoluteFile

            require(app.exists()) {
                "$deviceType application was not found: ${app.path}"
            }

            return app
        }

        val NEW_COMMAND_TIMEOUT: Duration =
            Duration.ofMinutes(30)

        const val WDA_STARTUP_RETRIES = 3

        const val MAX_TYPING_FREQUENCY = 20

        val WDA_STARTUP_RETRY_INTERVAL: Duration =
            Duration.ofSeconds(10)

        val WDA_LAUNCH_TIMEOUT: Duration =
            Duration.ofSeconds(120)

        val WDA_CONNECTION_TIMEOUT: Duration =
            Duration.ofSeconds(120)

        const val WDA_BUNDLE_ID_PREFIX =
            "com.facebook.WebDriverAgentRunner"
    }
}
