package io.github.january.appium.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.time.Duration

class FrameworkConfigTest {

    @Test
    fun `blank Appium path is rejected`() {
        assertThrows<IllegalArgumentException> {
            FrameworkConfig(appiumJsPath = "  ")
        }
    }

    @Test
    fun `missing app path gives a clear error`() {
        val config = FrameworkConfig(appiumJsPath = "/tmp/appium.js", androidAppPath = " ")

        val error = assertThrows<IllegalArgumentException> {
            config.requireAndroidAppPath()
        }

        assertEquals("Android application path is not configured", error.message)
    }

    @Test
    fun `configured app path is returned`() {
        val config = FrameworkConfig(
            appiumJsPath = "/tmp/appium.js",
            iosSimulatorAppPath = "/tmp/app.app"
        )

        assertEquals("/tmp/app.app", config.requireIosSimulatorAppPath())
    }

    @Test
    fun `zero device wait timeout is rejected`() {
        assertThrows<IllegalArgumentException> {
            FrameworkConfig(appiumJsPath = "/tmp/appium.js", deviceWaitTimeout = Duration.ZERO)
        }
    }

    @Test
    fun `run-wide language defaults to RU`() {
        assertEquals(AppLanguage.RU, FrameworkConfig(appiumJsPath = "/tmp/appium.js").language)
    }

    @Test
    fun `each language gives the codes Android, iOS and OCR expect`() {
        assertEquals(listOf("en", "US", "en_US", "eng"), AppLanguage.EN.codes())
        assertEquals(listOf("ru", "RU", "ru_RU", "rus"), AppLanguage.RU.codes())
        assertEquals(listOf("kk", "KZ", "kk_KZ", "kaz"), AppLanguage.KK.codes())
    }

    private fun AppLanguage.codes() = listOf(language, country, iosLocale, ocrLanguage)
}
