package io.github.january.appium.runtime

import io.github.january.appium.config.FrameworkConfig
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.time.Duration.Companion.seconds

class FrameworkRuntimePlatformTest {

    @TempDir
    lateinit var tempDir: File

    private val phone = AndroidDevice(
        id = "android-phone-1",
        platformVersion = "15",
        deviceName = "Pixel 9",
        udid = "PHONE-1",
        serverPort = 4723,
        isEmulator = false,
        systemPort = 8200,
        chromedriverPort = 9515,
        appPackage = "com.example.app",
        appActivity = ".MainActivity"
    )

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

    private val config by lazy {
        FrameworkConfig(
            appiumJsPath = File(tempDir, "appium.js").apply { writeText("") }.path,
            androidAppPath = File(tempDir, "app.apk").apply { writeText("apk") }.path,
            iosSimulatorAppPath = File(tempDir, "App.app").apply { mkdirs() }.path
        )
    }

    private fun create(vararg ids: String) =
        FrameworkRuntime.create(ids.toList(), config, DeviceConfig(listOf(phone, simulator)))

    @Test
    fun `Android and iOS devices cannot run together`() {
        val error = assertThrows<IllegalArgumentException> { create(phone.id, simulator.id) }

        assertTrue("different platforms" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `run of one platform is created`() {
        assertDoesNotThrow { create(phone.id) }
        assertDoesNotThrow { create(simulator.id) }
    }

    // The simulator udid does not exist: boot fails, start must undo what it did.
    @Test
    fun `failed start cleans up and cannot be started again`() {
        val runtime = create(simulator.id)

        assertThrows<IllegalStateException> { runtime.start() }

        assertFalse(runtime.isStarted())
        val poolError = assertThrows<IllegalStateException> { runtime.devicePool.acquire(1.seconds) }
        assertTrue("has not been initialized" in poolError.message.orEmpty(), poolError.message)
        assertThrows<IllegalStateException> { runtime.start() }
    }
}
