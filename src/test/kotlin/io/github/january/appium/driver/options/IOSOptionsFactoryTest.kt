package io.github.january.appium.driver.options

import io.appium.java_client.ios.options.XCUITestOptions
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class IOSOptionsFactoryTest {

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

    private val secondSimulator = simulator.copy(
        id = "ios-simulator-2",
        udid = "BBBBBBBB-1111-2222-3333-444444444444",
        wdaLocalPort = 8101
    )

    private val realPhone = simulator.copy(
        id = "ios-phone-1",
        udid = "00008110-000A1B2C3D4E5F6A",
        isEmulator = false
    )

    private fun app(name: String): File =
        File(tempDir, name).apply { mkdirs() }

    private fun factory(
        simulatorApp: String = app("Simulator.app").path,
        realDeviceApp: String = app("Device.app").path
    ) = IOSOptionsFactory(simulatorApp, realDeviceApp)

    private fun XCUITestOptions.cap(name: String): Any? =
        getCapability("appium:$name")

    // Remark 1: a wrong path must stop the run before devices boot,
    // not fail every test with retries.
    @Test
    fun `missing app is reported when the factory is created`() {
        val error = assertThrows<IllegalArgumentException> {
            factory(simulatorApp = File(tempDir, "Missing.app").path, realDeviceApp = "")
        }

        assertTrue(error.message!!.contains("Missing.app"), error.message)
    }

    @Test
    fun `app is picked by device type`() {
        val factory = factory()

        assertEquals(
            File(tempDir, "Simulator.app").absolutePath,
            factory.create(simulator, AppLanguage.EN).cap("app")
        )
        assertEquals(
            File(tempDir, "Device.app").absolutePath,
            factory.create(realPhone, AppLanguage.EN).cap("app")
        )
    }

    // Appium matches platform and driver names ignoring case.
    @Test
    fun `platform and driver are set by the options class`() {
        val options = factory().create(simulator, AppLanguage.EN)

        assertEquals("ios", options.getCapability("platformName").toString().lowercase())
        assertEquals("xcuitest", options.cap("automationName").toString().lowercase())
    }

    @Test
    fun `language and locale come from AppLanguage`() {
        val options = factory().create(simulator, AppLanguage.KK)

        assertEquals("kk", options.cap("language"))
        assertEquals("kk_KZ", options.cap("locale"))
    }

    @Test
    fun `parallel simulators get own WDA port, build folder and bundle id`() {
        val factory = factory()
        val first = factory.create(simulator, AppLanguage.EN)
        val second = factory.create(secondSimulator, AppLanguage.EN)

        assertEquals(8100, first.cap("wdaLocalPort"))
        assertEquals(8101, second.cap("wdaLocalPort"))
        assertNotEquals(first.cap("derivedDataPath"), second.cap("derivedDataPath"))
        assertNotEquals(first.cap("updatedWDABundleId"), second.cap("updatedWDABundleId"))
    }

    @Test
    fun `real phone builds WDA once, later sessions reuse it`() {
        val factory = factory()

        val first = factory.create(realPhone, AppLanguage.EN)
        factory.markWdaBuilt(realPhone)
        val second = factory.create(realPhone, AppLanguage.EN)

        assertNull(first.cap("usePrebuiltWDA"))
        assertEquals(true, second.cap("usePrebuiltWDA"))
        assertEquals("parallel", second.cap("appInstallStrategy"))
    }

    // Remark 2: a fresh WDA install before every test costs time.
    @Test
    fun `by default simulators reuse the running WDA`() {
        val options = factory().create(simulator, AppLanguage.EN)

        assertNotEquals(true, options.cap("useNewWDA"))
    }

    // Remark 3: isHeadless works only when Appium itself boots the simulator.
    @Test
    fun `no isHeadless, the framework boots simulators itself`() {
        val options = factory().create(simulator, AppLanguage.EN)

        assertNull(options.cap("isHeadless"))
    }
}
