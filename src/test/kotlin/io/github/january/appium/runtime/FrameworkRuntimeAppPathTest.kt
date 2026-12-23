package io.github.january.appium.runtime

import io.github.january.appium.config.FrameworkConfig
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FrameworkRuntimeAppPathTest {

    @TempDir
    lateinit var tempDir: File

    private val simulator = IOSDevice(
        id = "ios-simulator-1",
        platformVersion = "18.0",
        deviceName = "iPhone 16 Pro",
        udid = "AAAAAAAA-1111-2222-3333-444444444444",
        serverPort = 4724,
        isEmulator = true,
        wdaLocalPort = 8100,
        bundleId = "com.example.app"
    )

    private fun config(simulatorApp: String, realDeviceApp: String) = FrameworkConfig(
        appiumJsPath = File(tempDir, "appium.js").apply { writeText("") }.path,
        iosSimulatorAppPath = simulatorApp,
        iosRealDeviceAppPath = realDeviceApp
    )

    private fun create(config: FrameworkConfig) =
        FrameworkRuntime.create(listOf(simulator.id), config, DeviceConfig(listOf(simulator)))

    @Test
    fun `wrong app path stops the run before devices boot`() {
        val error = assertThrows<IllegalArgumentException> {
            create(config(simulatorApp = "/no/such/App.app", realDeviceApp = ""))
        }

        assertTrue(error.message!!.contains("/no/such/App.app"), error.message)
    }

    @Test
    fun `stale path of an unused device type does not stop the run`() {
        val simulatorApp = File(tempDir, "Simulator.app").apply { mkdirs() }.path

        assertDoesNotThrow {
            create(config(simulatorApp = simulatorApp, realDeviceApp = "/old/Device.app"))
        }
    }
}
