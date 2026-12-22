package io.github.january.appium.junit

import io.github.january.appium.config.AppLanguage
import io.github.january.appium.config.FrameworkConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SessionAppLanguageTest {

    private val config = FrameworkConfig(
        appiumJsPath = "/tmp/appium.js",
        language = AppLanguage.RU
    )

    @Test
    fun `AppLanguage argument of the test wins`() {
        val language = sessionAppLanguage(
            testParameters = listOf(AppLanguage.EN, "Settings"),
            config = config
        )

        assertEquals(AppLanguage.EN, language)
    }

    @Test
    fun `regular test gets the run-wide language`() {
        val language = sessionAppLanguage(
            testParameters = emptyList(),
            config = config
        )

        assertEquals(AppLanguage.RU, language)
    }

    @Test
    fun `two-letter strings are not mistaken for a language`() {
        val language = sessionAppLanguage(
            testParameters = listOf("en", "US", "ok"),
            config = config
        )

        assertEquals(AppLanguage.RU, language)
    }
}
