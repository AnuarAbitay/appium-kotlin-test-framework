package io.github.january.appium.config

data class FrameworkConfig(
    val appiumJsPath: String,

    val androidAppPath: String? = null,

    val iosSimulatorAppPath: String? = null,
    val iosRealDeviceAppPath: String? = null,

    val language: AppLanguage = AppLanguage.DEFAULT,

    // Needs the Appium OCR plugin: `appium plugin install ocr`.
    val ocrEnabled: Boolean = false
) {

    init {
        require(appiumJsPath.isNotBlank()) {
            "Appium main.js path must not be blank"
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
}