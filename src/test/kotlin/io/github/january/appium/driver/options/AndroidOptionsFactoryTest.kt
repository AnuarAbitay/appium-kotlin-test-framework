package io.github.january.appium.driver.options

import io.appium.java_client.android.options.UiAutomator2Options
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AndroidOptionsFactoryTest {

    @TempDir
    lateinit var tempDir: File

    private val emulator = AndroidDevice(
        id = "android-emulator-1",
        platformVersion = "15",
        deviceName = "Pixel_9",
        udid = "emulator-5554",
        serverPort = 4723,
        isEmulator = true,
        systemPort = 8200,
        chromedriverPort = 9515,
        appPackage = "com.example.app",
        appActivity = ".MainActivity",
        avdPort = 5554
    )

    private val realPhone = emulator.copy(
        id = "android-phone-1",
        udid = "R58M123ABC",
        isEmulator = false,
        avdPort = null
    )

    private fun factory(): AndroidOptionsFactory {
        val apk = File(tempDir, "app.apk").apply { writeText("apk") }
        return AndroidOptionsFactory(apk.path)
    }

    private fun UiAutomator2Options.cap(name: String): Any? =
        getCapability("appium:$name")

    @Test
    fun `missing apk is reported when the factory is created`() {
        val error = assertThrows<IllegalArgumentException> {
            AndroidOptionsFactory(File(tempDir, "missing.apk").path)
        }

        assertTrue(error.message!!.contains("missing.apk"), error.message)
    }

    @Test
    fun `device fields and own helper ports go to the session`() {
        val options = factory().create(emulator, AppLanguage.EN)

        assertEquals("android", options.getCapability("platformName").toString().lowercase())
        assertEquals("uiautomator2", options.cap("automationName").toString().lowercase())
        assertEquals("emulator-5554", options.cap("udid"))
        assertEquals("com.example.app", options.cap("appPackage"))
        assertEquals(".MainActivity", options.cap("appActivity"))
        assertEquals(".MainActivity", options.cap("appWaitActivity"))
        assertEquals(8200, options.cap("systemPort"))
        assertEquals(9515, options.cap("chromedriverPort"))
        assertEquals(File(tempDir, "app.apk").absolutePath, options.cap("app"))
    }

    @Test
    fun `language and country come from AppLanguage`() {
        val options = factory().create(emulator, AppLanguage.KK)

        assertEquals("kk", options.cap("language"))
        assertEquals("KZ", options.cap("locale"))
    }

    @Test
    fun `first session on a device installs the current build`() {
        val options = factory().create(emulator, AppLanguage.EN)

        assertEquals(true, options.cap("enforceAppInstall"))
        assertEquals(false, options.cap("fullReset"))
        assertEquals(false, options.cap("noReset"))
    }

    @Test
    fun `later sessions only clear app data`() {
        val factory = factory()
        factory.markAppInstalled(emulator)

        val sameDevice = factory.create(emulator, AppLanguage.EN)
        val otherDevice = factory.create(realPhone, AppLanguage.EN)

        assertEquals(false, sameDevice.cap("enforceAppInstall"))
        assertEquals(false, sameDevice.cap("fullReset"))
        assertEquals(false, sameDevice.cap("noReset"))
        assertEquals(true, otherDevice.cap("enforceAppInstall"))
    }

    // Remark 3: isHeadless works only when Appium itself starts the emulator.
    @Test
    fun `no isHeadless, the emulator window is set by EMULATOR_HEADLESS`() {
        val options = factory().create(emulator, AppLanguage.EN)

        assertNull(options.cap("isHeadless"))
    }

    // Remark 3: a real phone can have a PIN lock screen.
    @Test
    fun `unlock is skipped on emulators only`() {
        val onEmulator = factory().create(emulator, AppLanguage.EN)
        val onPhone = factory().create(realPhone, AppLanguage.EN)

        assertEquals(true, onEmulator.cap("skipUnlock"))
        assertFalse(onPhone.cap("skipUnlock") == true)
    }
}
