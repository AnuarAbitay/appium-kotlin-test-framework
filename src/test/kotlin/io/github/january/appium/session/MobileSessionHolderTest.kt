package io.github.january.appium.session

import io.appium.java_client.android.AndroidDriver
import io.appium.java_client.android.options.UiAutomator2Options
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.server.AppiumServerFactory
import io.github.january.appium.server.AppiumServerManager
import io.github.january.appium.testing.androidPhone
import io.github.january.appium.testing.assumeNodeInstalled
import io.github.january.appium.testing.freePort
import io.github.january.appium.testing.writeFakeAppium
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.concurrent.thread

/**
 * The session needs a real driver: it is created on a fake Appium,
 * see [writeFakeAppium]. Skipped where node is not installed.
 */
class MobileSessionHolderTest {

    @AfterEach
    fun clearSession() {
        MobileSessionHolder.clear()
    }

    @Test
    fun `session is visible only in the thread that set it`() {
        MobileSessionHolder.set(session)
        var seenInOtherThread = true

        thread { seenInOtherThread = MobileSessionHolder.isInitialized() }.join()

        assertSame(session, MobileSessionHolder.get())
        assertFalse(seenInOtherThread)
    }

    @Test
    fun `second session in the same thread is refused`() {
        MobileSessionHolder.set(session)

        assertThrows<IllegalStateException> { MobileSessionHolder.set(session) }
    }

    @Test
    fun `cleared session is gone`() {
        MobileSessionHolder.set(session)
        MobileSessionHolder.clear()

        val error = assertThrows<IllegalStateException> { MobileSessionHolder.get() }

        assertTrue("No mobile session in this thread" in error.message.orEmpty(), error.message)
    }

    // Remark 3: a page used from another thread must say why it has no session.
    @Test
    fun `error in another thread explains that pages work only in the test thread`() {
        MobileSessionHolder.set(session)
        var error: Throwable? = null

        thread { error = runCatching { MobileSessionHolder.get() }.exceptionOrNull() }.join()

        val message = error?.message.orEmpty()
        assertTrue("coroutines" in message, message)
    }

    companion object {
        @TempDir
        @JvmStatic
        lateinit var dir: File

        private lateinit var servers: AppiumServerManager
        private lateinit var session: MobileSession

        @JvmStatic
        @BeforeAll
        fun startSession() {
            assumeNodeInstalled()

            val phone = androidPhone.copy(id = "session-phone", serverPort = freePort())

            servers = AppiumServerManager(AppiumServerFactory(writeFakeAppium(dir).path))
            servers.startServersForDevices(listOf(phone))

            val driver = AndroidDriver(servers.getServerUrlForDevice(phone), UiAutomator2Options())
            session = MobileSession(phone, driver, AppLanguage.EN)
        }

        @JvmStatic
        @AfterAll
        fun stopServers() {
            if (::servers.isInitialized) servers.stopAllServers()
        }
    }
}
