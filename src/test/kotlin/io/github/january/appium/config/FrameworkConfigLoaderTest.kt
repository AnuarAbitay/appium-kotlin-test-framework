package io.github.january.appium.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.time.Duration.Companion.minutes

/**
 * Reads src/test/resources/config.properties: it holds a Cyrillic
 * Android app path and FRAMEWORK_LANGUAGE=kk, and no Appium path,
 * so each test sets the values it needs as -D properties.
 */
class FrameworkConfigLoaderTest {

    /** Environment variables beat the file and cannot be changed from the JVM. */
    @BeforeEach
    fun noFrameworkVariablesInEnvironment() {
        listOf(
            "APPIUM_JS_PATH", "ANDROID_APP_PATH", "IOS_SIMULATOR_APP_PATH",
            "IOS_REAL_DEVICE_APP_PATH", "FRAMEWORK_LANGUAGE", "DEVICE_WAIT_TIMEOUT", "EMULATOR_HEADLESS"
        ).forEach { name ->
            assumeTrue(System.getenv(name) == null, "$name is set in the environment")
        }
    }

    @Test
    fun `system property wins over the file`() {
        val config = load("android.app.path" to "/tmp/other.apk")

        assertEquals("/tmp/other.apk", config.androidAppPath)
    }

    @Test
    fun `blank system property falls back to the file`() {
        val config = load("framework.language" to "   ")

        assertEquals(AppLanguage.KK, config.language)
    }

    @Test
    fun `value missing everywhere uses the default`() {
        val config = load()

        assertEquals(true, config.emulatorHeadless)
    }

    @Test
    fun `language name is read in any case`() {
        assertEquals(AppLanguage.EN, load("framework.language" to "en").language)
        assertEquals(AppLanguage.EN, load("framework.language" to "EN").language)
    }

    @Test
    fun `unknown language lists the supported ones`() {
        val error = assertThrows<IllegalArgumentException> {
            load("framework.language" to "eng")
        }

        val message = error.message.orEmpty()

        assertTrue("EN, RU, KK" in message, message)
        assertTrue("framework.language" in message, message)
    }

    @Test
    fun `missing Appium path names all three ways to set it`() {
        val error = assertThrows<IllegalArgumentException> {
            FrameworkConfigLoader.load()
        }

        val message = error.message.orEmpty()

        assertTrue("appium.js.path" in message, message)
        assertTrue("APPIUM_JS_PATH" in message, message)
        assertTrue("config.properties" in message, message)
    }

    @Test
    fun `device wait timeout defaults to 15 minutes`() {
        assertEquals(15.minutes, load().deviceWaitTimeout)
    }

    @Test
    fun `device wait timeout is read in human form`() {
        assertEquals(90.minutes, load("framework.device.wait.timeout" to "1h 30m").deviceWaitTimeout)
    }

    @Test
    fun `unreadable device wait timeout names where it came from`() {
        val error = assertThrows<IllegalArgumentException> {
            load("framework.device.wait.timeout" to "soon")
        }

        val message = error.message.orEmpty()

        assertTrue("'soon'" in message, message)
        assertTrue("DEVICE_WAIT_TIMEOUT" in message, message)
    }

    @Test
    fun `emulator runs without a window by default`() {
        assertTrue(load().emulatorHeadless)
    }

    @Test
    fun `emulator window can be turned on`() {
        assertFalse(load("framework.emulator.headless" to "false").emulatorHeadless)
    }

    @Test
    fun `flag is case-insensitive`() {
        val config = load("framework.emulator.headless" to "FALSE")

        assertFalse(config.emulatorHeadless)
    }

    @Test
    fun `flag other than true or false is rejected`() {
        assertThrows<IllegalArgumentException> {
            load("framework.emulator.headless" to "yes")
        }
    }

    /** config.properties is read as UTF-8, not ISO-8859-1. */
    @Test
    fun `non-ASCII path from the file is read as written`() {
        val config = load()

        assertEquals("/Users/Тест/app.apk", config.androidAppPath)
    }

    /** The error names the -D property too, not only the environment variable. */
    @Test
    fun `invalid flag from a system property names that property`() {
        val error = assertThrows<IllegalArgumentException> {
            load("framework.emulator.headless" to "yes")
        }

        val message = error.message.orEmpty()

        assertTrue("framework.emulator.headless" in message, message)
    }

    private fun load(vararg properties: Pair<String, String>): FrameworkConfig {
        return withSystemProperties("appium.js.path" to "/tmp/appium.js", *properties) {
            FrameworkConfigLoader.load()
        }
    }

    private fun <T> withSystemProperties(
        vararg properties: Pair<String, String>,
        block: () -> T
    ): T {
        val previous = properties.associate { (name, _) -> name to System.getProperty(name) }

        properties.forEach { (name, value) -> System.setProperty(name, value) }

        try {
            return block()
        } finally {
            previous.forEach { (name, value) ->
                if (value == null) System.clearProperty(name) else System.setProperty(name, value)
            }
        }
    }
}
