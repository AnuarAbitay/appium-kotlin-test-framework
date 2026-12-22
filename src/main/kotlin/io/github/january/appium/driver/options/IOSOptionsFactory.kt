package io.github.january.appium.driver.options

import io.appium.java_client.ios.options.XCUITestOptions
import io.github.january.appium.config.AppLocale
import io.github.january.appium.device.data.Device
import java.io.File
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

class IOSOptionsFactory(
    private val simulatorAppPath: String,
    private val realDeviceAppPath: String,
    private val language: String,
    private val locale: String,
    private val ocrEnabled: Boolean = false
) {

    /**
     * Real devices whose WebDriverAgent was already built in this run.
     * Building WDA with xcodebuild takes minutes, so only the first
     * session on a device builds it, later sessions reuse the build.
     */
    private val devicesWithBuiltWda: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

    init {
        require(language.isNotBlank()) {
            "iOS language must not be blank"
        }

        require(locale.isNotBlank()) {
            "iOS locale must not be blank"
        }
    }

    /**
     * @param appLocale language of this test; null means the run-wide one.
     */
    fun create(
        device: Device,
        appLocale: AppLocale? = null
    ): XCUITestOptions {
        require(device.isIos) {
            "Device '${device.id}' is not an iOS device"
        }

        val app = resolveApplication(device)

        val bundleId = requireNotNull(device.bundleId) {
            "bundleId is required for iOS device '${device.id}'"
        }.also { value ->
            require(value.isNotBlank()) {
                "bundleId must not be blank for iOS device '${device.id}'"
            }
        }

        val wdaLocalPort = requireNotNull(device.wdaLocalPort) {
            "wdaLocalPort is required for iOS device '${device.id}'"
        }

        val sessionLanguage = appLocale?.language ?: language
        val sessionLocale = appLocale?.locale ?: locale

        val options = XCUITestOptions()
            .setPlatformName(device.platformName)
            .setPlatformVersion(device.platformVersion)
            .setDeviceName(device.deviceName)
            .setAutomationName(device.automationName)
            .setUdid(device.udid)

            .setApp(app.absolutePath)
            .setBundleId(bundleId)

            .setLanguage(sessionLanguage)
            .setLocale(normalizeLocale(sessionLanguage, sessionLocale))

            .setWdaLocalPort(wdaLocalPort)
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

        if (device.isEmulator) {
            applySimulatorOptions(options, device)
        } else {
            applyRealDeviceOptions(options, device)
        }

        if (ocrEnabled) {
            options.withOcrSettings(sessionLanguage)
        }

        return options
    }

    /** Call after a session started, so later sessions reuse the WDA build. */
    fun markWdaBuilt(device: Device) {
        if (!device.isEmulator) {
            devicesWithBuiltWda += device.id
        }
    }

    private fun applySimulatorOptions(
        options: XCUITestOptions,
        device: Device
    ) {
        options
            .setReduceMotion(true)
            // System alerts (permissions, notifications) would block taps.
            .setAutoAcceptAlerts(true)
            // With a hardware keyboard the software one never appears
            // and keyboard-related steps behave unlike a real phone.
            .setConnectHardwareKeyboard(false)
            .setIsHeadless(true)
            .setShowXcodeLog(false)

            // A fresh WDA for every session: slower, but no leftovers
            // of a crashed previous session.
            .setUsePrebuiltWda(false)
            .setUseNewWDA(true)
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
        device: Device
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

    private fun wdaDerivedDataPath(device: Device): String {
        return File(
            System.getProperty("user.home"),
            "Library/Developer/Xcode/DerivedData/AppiumWDA/${device.udid}"
        ).path
    }

    private fun resolveApplication(device: Device): File {
        val configuredPath = if (device.isEmulator) {
            simulatorAppPath
        } else {
            realDeviceAppPath
        }

        val deviceType = if (device.isEmulator) {
            "iOS Simulator"
        } else {
            "iOS real device"
        }

        require(configuredPath.isNotBlank()) {
            "$deviceType application path is not configured"
        }

        val app = File(configuredPath).absoluteFile

        require(app.exists()) {
            "$deviceType application was not found: ${app.path}"
        }

        return app
    }

    /** XCUITest wants `ru_RU`; config may hold `RU` or `ru-RU`. */
    private fun normalizeLocale(
        language: String,
        locale: String
    ): String {
        val normalizedLanguage = language
            .trim()
            .lowercase()

        val normalizedLocale = locale
            .trim()
            .replace('-', '_')

        return if ('_' in normalizedLocale) {
            normalizedLocale
        } else {
            "${normalizedLanguage}_${normalizedLocale.uppercase()}"
        }
    }

    private companion object {
        val NEW_COMMAND_TIMEOUT: Duration =
            Duration.ofMinutes(30)

        const val WDA_STARTUP_RETRIES = 3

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
