package io.github.january.appium.junit

import io.github.january.appium.config.AppLanguage
import io.github.january.appium.config.FrameworkConfig
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.runtime.FrameworkRuntime
import io.github.january.appium.runtime.FrameworkRuntimeHolder
import io.github.january.appium.session.MobileSessionHolder
import io.github.january.appium.testing.androidPhone
import io.github.january.appium.testing.assumeNodeInstalled
import io.github.january.appium.testing.freePort
import io.github.january.appium.testing.writeFakeAppium
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIf
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.fail
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedClass
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.discovery.DiscoverySelectors.selectClass
import org.junit.platform.testkit.engine.EngineTestKit
import org.junit.platform.testkit.engine.Events
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * Runs small test classes with [MobileTestExtension] through JUnit itself,
 * on a runtime with one real phone and a fake Appium, see [writeFakeAppium].
 * Skipped where node is not installed.
 */
class MobileTestExtensionTest {

    @AfterEach
    fun cleanFakeAppium() {
        File(dir, "requests.log").delete()
        File(dir, "fail-quit").delete()
    }

    @Test
    fun `passing test quits its session, frees the device and takes no screenshot`() {
        run(PassingTest::class.java).assertStatistics { it.succeeded(1) }

        assertTrue(requests().any { it.startsWith("DELETE /session/") }, requests().toString())
        assertTrue(requests().none { it.endsWith("/screenshot") }, requests().toString())
        assertTrue(requests().none { it.endsWith("/source") }, requests().toString())
        assertDeviceIsFree()
    }

    @Test
    fun `failed test gets a screenshot and the page source`() {
        run(FailingTest::class.java).assertStatistics { it.failed(1) }

        assertTrue(requests().any { it.endsWith("/source") }, requests().toString())

        assertTrue(requests().any { it.endsWith("/screenshot") }, requests().toString())
        assertDeviceIsFree()
    }

    @Test
    fun `failed session start gives the device back`() {
        // A session left on the device: the next start on it is refused.
        runtime.driverManager.createDriverForDevice(phone, AppLanguage.EN)

        val error = failure(run(PassingTest::class.java))

        assertTrue("Failed to initialize mobile session" in error.message.orEmpty(), error.message)
        assertDeviceIsFree()
    }

    // Remark 1: the attachments must show the screen of the failure,
    // not the one after the test's own @AfterEach.
    @Test
    fun `screenshot and page source are taken before the test's own AfterEach`() {
        run(FailingTestWithCleanup::class.java).assertStatistics { it.failed(1) }

        val screenshot = requests().indexOfFirst { it.endsWith("/screenshot") }
        val source = requests().indexOfFirst { it.endsWith("/source") }
        val back = requests().indexOfFirst { it.endsWith("/back") }
        assertTrue(screenshot in 0 until back, requests().toString())
        assertTrue(source in 0 until back, requests().toString())
    }

    // Remark 2: a skipped test did not fail, it needs no screenshot.
    @Test
    fun `skipped test gets no screenshot`() {
        run(SkippedTest::class.java).assertStatistics { it.aborted(1) }

        assertTrue(requests().none { it.endsWith("/screenshot") }, requests().toString())
    }

    @Test
    fun `failed BeforeEach gets a screenshot and the page source`() {
        run(FailingSetupTest::class.java).assertStatistics { it.failed(1) }

        assertTrue(requests().any { it.endsWith("/screenshot") }, requests().toString())
        assertTrue(requests().any { it.endsWith("/source") }, requests().toString())
        assertDeviceIsFree()
    }

    @Test
    fun `test skipped in BeforeEach gets no screenshot`() {
        run(SkippedSetupTest::class.java).assertStatistics { it.aborted(1) }

        assertTrue(requests().none { it.endsWith("/screenshot") }, requests().toString())
    }

    @Test
    fun `language of a parameterized class reaches its parameterized tests`() {
        run(LanguageClassTest::class.java)
            .assertStatistics { it.succeeded(AppLanguage.entries.size.toLong()) }
    }

    // Remark 3: without a runtime the error is reported once, not again as Suppressed.
    @Test
    fun `missing runtime is reported once`() {
        val error = failure(run(PassingTest::class.java, withRuntime = false))

        assertTrue("has not been initialized" in error.message.orEmpty(), error.message)
        assertEquals(emptyList<Throwable>(), error.suppressed.toList())
    }

    // Remark 4: DriverManager already says which device failed to quit.
    @Test
    fun `failed quit is reported once`() {
        File(dir, "fail-quit").writeText("")

        val messages = messages(failure(run(PassingTest::class.java)))

        assertEquals(1, messages.count { "Failed to quit driver" in it }, messages.toString())
        assertDeviceIsFree()
    }

    private fun run(probe: Class<*>, withRuntime: Boolean = true): Events {
        if (withRuntime) FrameworkRuntimeHolder.set(runtime)
        try {
            return EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(probe))
                .configurationParameter(PROBE, "true")
                .execute()
                .testEvents()
        } finally {
            FrameworkRuntimeHolder.clear()
        }
    }

    private fun failure(events: Events): Throwable =
        events.failed().list().single()
            .getRequiredPayload(TestExecutionResult::class.java)
            .throwable.get()

    /** Messages of the error and of everything attached to it. */
    private fun messages(error: Throwable): List<String> =
        listOf(error.message.orEmpty()) +
                (error.suppressed.toList() + listOfNotNull(error.cause)).flatMap(::messages)

    /** "METHOD /url" of every request the fake Appium got, in order. */
    private fun requests(): List<String> =
        File(dir, "requests.log").takeIf(File::exists)?.readLines().orEmpty()
            .map { Regex("\"method\":\"(\\w+)\",\"url\":\"([^\"]+)\"").find(it)!!.destructured }
            .map { (method, url) -> "$method $url" }

    private fun assertDeviceIsFree() {
        runtime.devicePool.release(runtime.devicePool.acquire(1.seconds))
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    class PassingTest {
        @Test
        fun test() = Unit
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    class FailingTest {
        @Test
        fun test(): Unit = fail("test failed")
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    class FailingTestWithCleanup {
        @Test
        fun test(): Unit = fail("test failed")

        @AfterEach
        fun goBack() {
            MobileSessionHolder.get().driver.navigate().back()
        }
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    class SkippedTest {
        @Test
        fun test() = assumeTrue(false, "not for this device")
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    class FailingSetupTest {
        @BeforeEach
        fun setUp(): Unit = fail("setup failed")

        @Test
        fun test() = Unit
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    class SkippedSetupTest {
        @BeforeEach
        fun setUp() = assumeTrue(false, "not for this device")

        @Test
        fun test() = Unit
    }

    @EnabledIf(GATE)
    @ExtendWith(MobileTestExtension::class)
    @ParameterizedClass
    @EnumSource(AppLanguage::class)
    class LanguageClassTest(private val language: AppLanguage) {
        @ParameterizedTest
        @ValueSource(strings = ["card"])
        fun test(payment: String) {
            val session = MobileSessionHolder.get()

            assertEquals(language, session.appLanguage)
            assertEquals(listOf(payment, language), session.testParameters)
        }
    }

    companion object {
        private const val PROBE = "mobile-test-extension-probe"

        // Test classes above run only from these tests, never on their own.
        const val GATE = "io.github.january.appium.junit.MobileTestExtensionTest#underTestKit"

        @JvmStatic
        fun underTestKit(context: ExtensionContext): Boolean =
            context.getConfigurationParameter(PROBE).isPresent

        @TempDir
        @JvmStatic
        lateinit var dir: File

        private val phone by lazy {
            androidPhone.copy(serverPort = freePort())
        }

        private lateinit var runtime: FrameworkRuntime

        @JvmStatic
        @BeforeAll
        fun startRuntime() {
            assumeNodeInstalled()

            val config = FrameworkConfig(
                appiumJsPath = writeFakeAppium(dir).path,
                androidAppPath = File(dir, "app.apk").apply { writeText("apk") }.path,
                deviceWaitTimeout = 2.seconds
            )

            runtime = FrameworkRuntime.create(listOf(phone.id), config, DeviceConfig(listOf(phone)))
            runtime.start()
        }

        @JvmStatic
        @AfterAll
        fun stopRuntime() {
            if (::runtime.isInitialized) runtime.stop()
        }
    }
}
