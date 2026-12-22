package io.github.january.appium.config

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

data class FrameworkConfig(
    val appiumJsPath: String,

    val androidAppPath: String? = null,

    val iosSimulatorAppPath: String? = null,
    val iosRealDeviceAppPath: String? = null,

    val language: AppLanguage = AppLanguage.DEFAULT,

    // Needs the Appium OCR plugin: `appium plugin install ocr`.
    val ocrEnabled: Boolean = false,

    // How long a test waits for a free device before it fails.
    val deviceWaitTimeout: Duration = DEFAULT_DEVICE_WAIT_TIMEOUT,

    // Android emulators without a window, as on CI. false shows the window.
    val emulatorHeadless: Boolean = true
) {

    init {
        require(appiumJsPath.isNotBlank()) {
            "Appium main.js path must not be blank"
        }

        require(deviceWaitTimeout.isPositive()) {
            "Device wait timeout must be positive, but was $deviceWaitTimeout"
        }
    }

    fun requireAndroidAppPath(): String {
        return requireNotNull(
            androidAppPath?.takeIf(String::isNotBlank)
        ) {
            "Android application path is not configured"
        }
    }

    fun requireIosSimulatorAppPath(): String {
        return requireNotNull(
            iosSimulatorAppPath?.takeIf(String::isNotBlank)
        ) {
            "iOS Simulator application path is not configured"
        }
    }

    fun requireIosRealDeviceAppPath(): String {
        return requireNotNull(
            iosRealDeviceAppPath?.takeIf(String::isNotBlank)
        ) {
            "iOS real device application path is not configured"
        }
    }

    companion object {
        val DEFAULT_DEVICE_WAIT_TIMEOUT: Duration = 15.minutes
    }
}