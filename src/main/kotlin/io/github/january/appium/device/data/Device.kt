package io.github.january.appium.device.data

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * One device from devices.yml. `platformName` picks the class:
 * `Android` -> [AndroidDevice], `iOS` -> [IOSDevice]. Each class holds
 * only the fields of its platform, so a field of the other platform
 * in devices.yml fails at load time like a typo.
 *
 * @property id Name of the device in this framework, used in logs and to pick devices for a run.
 * @property deviceName Android: AVD name the emulator is started with. iOS: simulator or phone name.
 * @property udid Address of the device: `emulator-5554` for an Android emulator,
 * the UDID from `xcrun simctl list` or Finder on iOS.
 * @property serverPort Port of the Appium server that drives this device; one server per device.
 * @property isEmulator true for an Android emulator or an iOS simulator, false for a real phone.
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.PROPERTY,
    property = "platformName"
)
@JsonSubTypes(
    JsonSubTypes.Type(AndroidDevice::class, name = AndroidDevice.PLATFORM_NAME),
    JsonSubTypes.Type(IOSDevice::class, name = IOSDevice.PLATFORM_NAME)
)
sealed class Device {
    abstract val id: String
    abstract val platformVersion: String
    abstract val deviceName: String
    abstract val udid: String
    abstract val serverPort: Int
    abstract val isEmulator: Boolean

    /** Appium `platformName`, set by the class. */
    abstract val platformName: String

    /** Appium `automationName`: the driver of the platform, set by the class. */
    abstract val automationName: String

    val isAndroid: Boolean
        get() = this is AndroidDevice

    val isIos: Boolean
        get() = this is IOSDevice
}

/**
 * @property avdPort Emulator console port (even, 5554, 5556, ...); adb takes the next one.
 * Only for emulators.
 * @property systemPort Port of the UiAutomator2 server on the host, unique per device.
 * @property chromedriverPort Port of Chromedriver for WebViews, unique per device.
 * @property appPackage Package of the app under test.
 * @property appActivity Launch activity of the app under test.
 */
data class AndroidDevice(
    override val id: String,
    override val platformVersion: String,
    override val deviceName: String,
    override val udid: String,
    override val serverPort: Int,
    override val isEmulator: Boolean,
    val systemPort: Int,
    val chromedriverPort: Int,
    val appPackage: String,
    val appActivity: String,
    val avdPort: Int? = null
) : Device() {
    override val platformName: String
        get() = PLATFORM_NAME

    override val automationName: String
        get() = "UiAutomator2"

    companion object {
        const val PLATFORM_NAME = "Android"
    }
}

/**
 * @property wdaLocalPort Port of WebDriverAgent on the host, unique per device.
 * @property bundleId Bundle id of the app under test.
 */
data class IOSDevice(
    override val id: String,
    override val platformVersion: String,
    override val deviceName: String,
    override val udid: String,
    override val serverPort: Int,
    override val isEmulator: Boolean,
    val wdaLocalPort: Int,
    val bundleId: String
) : Device() {
    override val platformName: String
        get() = PLATFORM_NAME

    override val automationName: String
        get() = "XCUITest"

    companion object {
        const val PLATFORM_NAME = "iOS"
    }
}
