package io.github.january.appium.driver

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.device.platforms.AndroidEmulatorManager
import io.github.january.appium.device.platforms.FakeCommands
import io.github.january.appium.device.platforms.failed
import io.github.january.appium.driver.factory.AndroidDriverFactory
import io.github.january.appium.driver.options.AndroidOptionsFactory
import io.github.january.appium.server.AppiumServerFactory
import io.github.january.appium.server.AppiumServerManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket

/**
 * Runs DriverManager with the real Android factory against a fake Appium,
 * see [writeFakeAppium]. Skipped where node is not installed.
 */
class DriverManagerTest {

    @TempDir
    lateinit var dir: File

    private val servers by lazy { AppiumServerManager(AppiumServerFactory(writeFakeAppium(dir).path)) }

    private val phone by lazy { phone("android-phone-1") }

    @AfterEach
    fun stopServers() {
        servers.stopAllServers()
    }

    private fun phone(id: String) = AndroidDevice(
        id = id,
        platformVersion = "15",
        deviceName = "Pixel 9",
        udid = "UDID-$id",
        serverPort = freePort(),
        isEmulator = false,
        systemPort = 8200,
        chromedriverPort = 9515,
        appPackage = "com.example.app",
        appActivity = ".MainActivity"
    )

    private fun manager(): DriverManager {
        val apk = File(dir, "app.apk").apply { writeText("apk") }
        // Real phones never reach the emulator manager.
        val emulators = AndroidEmulatorManager(FakeCommands { failed("not expected") })

        return DriverManager.forAndroid(
            AndroidDriverFactory(AndroidOptionsFactory(apk.path), servers, emulators)
        )
    }

    private fun requests(method: String, urlPrefix: String): List<JsonNode> =
        File(dir, "requests.log").readLines()
            .map(ObjectMapper()::readTree)
            .filter { it["method"].asText() == method && it["url"].asText().startsWith(urlPrefix) }

    @Test
    fun `session is created, quit and created again on the same device`() {
        servers.startServersForDevices(listOf(phone))
        val manager = manager()

        manager.createDriverForDevice(phone, AppLanguage.EN)
        manager.quitDriverForDevice(phone)
        manager.createDriverForDevice(phone, AppLanguage.RU)
        manager.quitDriverForDevice(phone)

        assertEquals(2, requests("POST", "/session").filter { it["url"].asText() == "/session" }.size)
        assertEquals(2, requests("DELETE", "/session/").size)
    }

    @Test
    fun `failed session start is retried`() {
        servers.startServersForDevices(listOf(phone))
        File(dir, "fail-sessions").writeText("1")

        manager().createDriverForDevice(phone, AppLanguage.EN)

        assertEquals(2, requests("POST", "/session").filter { it["url"].asText() == "/session" }.size)
    }

    @Test
    fun `quitAllDrivers closes every open session`() {
        val second = phone("android-phone-2")
        servers.startServersForDevices(listOf(phone, second))
        val manager = manager()

        manager.createDriverForDevice(phone, AppLanguage.EN)
        manager.createDriverForDevice(second, AppLanguage.EN)
        manager.quitAllDrivers()

        assertEquals(2, requests("DELETE", "/session/").size)
    }

    @Test
    fun `Android manager refuses an iPhone`() {
        val iPhone = IOSDevice("ios-1", "18.0", "iPhone 16 Pro", "UDID-ios-1", 4724, true, 8100, "com.example.app")

        val error = assertThrows<IllegalArgumentException> {
            manager().createDriverForDevice(iPhone, AppLanguage.EN)
        }

        assertTrue("configured for Android" in error.message.orEmpty(), error.message)
    }

    // Remark 2: a test must never get the session of another test.
    @Test
    fun `second session on a device that already has one is refused`() {
        servers.startServersForDevices(listOf(phone))
        val manager = manager()

        try {
            manager.createDriverForDevice(phone, AppLanguage.EN)

            assertThrows<IllegalStateException> {
                manager.createDriverForDevice(phone, AppLanguage.RU)
            }
        } finally {
            manager.quitAllDrivers()
        }
    }

    private fun freePort(): Int =
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }

    companion object {
        @JvmStatic
        @BeforeAll
        fun requireNode() {
            assumeTrue(CommandExecutor.execute("node", "--version").isSuccessful, "node is not installed")
        }
    }
}
