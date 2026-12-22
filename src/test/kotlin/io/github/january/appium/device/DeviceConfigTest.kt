package io.github.january.appium.device

import io.github.january.appium.config.FrameworkConfig
import io.github.january.appium.device.config.DeviceConfigLoader
import io.github.january.appium.device.config.DeviceConfigValidator
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.runtime.FrameworkRuntime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** devices.yml files for these tests live in src/test/resources/testdata/devices. */
class DeviceConfigTest {

    @Test
    fun `example devices yml loads and is valid`() {
        val config = DeviceConfigLoader.load()

        DeviceConfigValidator.validate(config)

        assertEquals(listOf("android-emulator-1", "ios-simulator-1"), config.devices.map(Device::id))
    }

    @Test
    fun `platform name picks the device type and its driver`() {
        val (android, ios) = DeviceConfigLoader.load().devices

        assertInstanceOf(AndroidDevice::class.java, android)
        assertEquals("UiAutomator2", android.automationName)

        assertInstanceOf(IOSDevice::class.java, ios)
        assertEquals("XCUITest", ios.automationName)
    }

    @Test
    fun `misspelled platform lists the supported ones`() {
        val error = assertThrows<IllegalArgumentException> {
            DeviceConfigLoader.load("testdata/devices/lowercase-platform.yml")
        }

        val message = error.message.orEmpty()

        assertTrue("'ios'" in message, message)
        assertTrue("[Android, iOS]" in message, message)
    }

    @Test
    fun `field of the other platform fails like a typo`() {
        val error = assertThrows<IllegalArgumentException> {
            DeviceConfigLoader.load("testdata/devices/ios-field-on-android.yml")
        }

        assertTrue("bundleId" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `unknown key fails and names it`() {
        val error = assertThrows<IllegalArgumentException> {
            DeviceConfigLoader.load("testdata/devices/unknown-key.yml")
        }

        assertTrue("automationName" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `missing required field fails and names it`() {
        val error = assertThrows<IllegalArgumentException> {
            DeviceConfigLoader.load("testdata/devices/missing-version.yml")
        }

        assertTrue("platformVersion" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `missing file gives a clear error`() {
        val error = assertThrows<IllegalStateException> {
            DeviceConfigLoader.load("testdata/devices/no-such-file.yml")
        }

        assertTrue("was not found in classpath" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `unquoted version keeps its trailing zero`() {
        val device = DeviceConfigLoader.load("testdata/devices/unquoted-version.yml").devices.single()

        assertEquals("17.10", device.platformVersion)
    }

    /** Otherwise the simulator is silently run as a real iPhone. */
    @Test
    fun `simulator without isEmulator is rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            DeviceConfigValidator.validate(
                DeviceConfigLoader.load("testdata/devices/simulator-without-is-emulator.yml")
            )
        }

        assertTrue("isEmulator: required field must be set" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `hidden adb port of an emulator counts as a used port`() {
        val emulator = androidEmulator()
        val other = iosSimulator().copy(wdaLocalPort = 5555)

        val error = assertThrows<IllegalArgumentException> {
            validate(emulator, other)
        }

        assertTrue("5555 is used by" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `emulator udid must match its avd port`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(androidEmulator().copy(udid = "emulator-5556"))
        }

        assertTrue("requires udid='emulator-5554'" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `unknown device id lists configured ids with visible spaces`() {
        val deviceConfig = DeviceConfig(listOf(androidEmulator().copy(id = " android-emulator-1")))

        val error = assertThrows<IllegalStateException> {
            FrameworkRuntime.create(
                deviceIds = listOf("android-emulator-1"),
                config = FrameworkConfig(appiumJsPath = "/tmp/appium.js"),
                deviceConfig = deviceConfig
            )
        }

        assertTrue("Configured ids: ' android-emulator-1'" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `id used twice in devices yml is rejected when picked`() {
        val deviceConfig = DeviceConfig(listOf(androidEmulator(), secondEmulator().copy(id = "android-emulator-1")))

        val error = assertThrows<IllegalArgumentException> {
            FrameworkRuntime.create(
                deviceIds = listOf("android-emulator-1"),
                config = FrameworkConfig(appiumJsPath = "/tmp/appium.js"),
                deviceConfig = deviceConfig
            )
        }

        assertTrue("configured 2 times" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `parse error says where in the file it is`() {
        val error = assertThrows<IllegalArgumentException> {
            DeviceConfigLoader.load("testdata/devices/typo-in-second-device.yml")
        }

        val message = error.message.orEmpty()

        assertTrue(Regex("line \\d+") in message, message)
        assertTrue("devices[1]" in message, message)
    }

    @Test
    fun `validator reports every problem at once`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(iosSimulator().copy(platformVersion = " ", bundleId = " "))
        }

        val message = error.message.orEmpty()

        assertTrue("platformVersion" in message, message)
        assertTrue("bundleId" in message, message)
    }

    @Test
    fun `empty device list is rejected`() {
        val error = assertThrows<IllegalArgumentException> { validate() }

        assertTrue("At least one device" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `two devices on one Appium port are rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(androidEmulator(), secondEmulator().copy(serverPort = 4723))
        }

        assertTrue("4723 is used by" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `two devices with one udid are rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(iosSimulator(), iosSimulator().copy(id = "ios-simulator-2", serverPort = 4725, wdaLocalPort = 8101))
        }

        assertTrue("Duplicate device UDIDs" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `odd avd port is rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(androidEmulator().copy(avdPort = 5555, udid = "emulator-5555"))
        }

        assertTrue("must be an even number" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `emulator without avd port is rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(androidEmulator().copy(avdPort = null))
        }

        assertTrue("avdPort is required" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `real Android phone with avd port is rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(androidEmulator().copy(isEmulator = false, udid = "R58M12345"))
        }

        assertTrue("avdPort must not be configured" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `port out of range is rejected`() {
        val error = assertThrows<IllegalArgumentException> {
            validate(iosSimulator().copy(wdaLocalPort = 70000))
        }

        assertTrue("between 1 and 65535" in error.message.orEmpty(), error.message)
    }

    private fun secondEmulator() = androidEmulator().copy(
        id = "android-emulator-2",
        udid = "emulator-5556",
        avdPort = 5556,
        serverPort = 4724,
        systemPort = 8201,
        chromedriverPort = 9516
    )

    private fun validate(vararg devices: Device) =
        DeviceConfigValidator.validate(DeviceConfig(devices.toList()))

    private fun androidEmulator() = AndroidDevice(
        id = "android-emulator-1",
        platformVersion = "15",
        deviceName = "Pixel_9",
        udid = "emulator-5554",
        serverPort = 4723,
        isEmulator = true,
        avdPort = 5554,
        systemPort = 8200,
        chromedriverPort = 9515,
        appPackage = "com.example.app",
        appActivity = "com.example.app.MainActivity"
    )

    private fun iosSimulator() = IOSDevice(
        id = "ios-simulator-1",
        platformVersion = "18.0",
        deviceName = "iPhone 16 Pro",
        udid = "SIMULATOR_UDID",
        serverPort = 4724,
        isEmulator = true,
        wdaLocalPort = 8100,
        bundleId = "com.example.app"
    )
}
