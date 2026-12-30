package io.github.january.appium.junit

import io.github.january.appium.config.AppLanguage
import io.github.january.appium.config.FrameworkConfig
import io.github.january.appium.runtime.FrameworkRuntimeHolder
import io.github.january.appium.session.MobileSession
import io.github.january.appium.session.MobileSessionHolder
import io.github.january.appium.util.withTimeLimit
import io.qameta.allure.Allure
import io.qameta.allure.AttachmentOptions
import org.openqa.selenium.OutputType
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.AfterTestExecutionCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler
import org.junit.jupiter.params.ParameterInfo
import org.apache.logging.log4j.kotlin.logger
import org.opentest4j.TestAbortedException
import kotlin.time.Duration.Companion.minutes

class MobileTestExtension :
    BeforeEachCallback,
    LifecycleMethodExecutionExceptionHandler,
    AfterTestExecutionCallback,
    AfterEachCallback {

    override fun beforeEach(context: ExtensionContext) {
        check(!MobileSessionHolder.isInitialized()) {
            "Mobile session was not cleared before test " +
                    "'${context.displayName}'"
        }

        val runtime = FrameworkRuntimeHolder.get()

        check(runtime.isStarted()) {
            "FrameworkRuntime must be started before running mobile tests"
        }

        val testParameters = testParameters(context)

        val appLanguage = sessionAppLanguage(testParameters, runtime.config)

        val device = runtime.devicePool.acquire(runtime.config.deviceWaitTimeout)

        logger.info { "Test '${context.displayName}' runs on '${device.id}'" }

        try {
            // The same test in an Android and an iOS suite looks alike in the report.
            Allure.parameter("platform", "${device.platformName} ${device.platformVersion}")
            // Which device of the pool ran the test is chance: kept out of the test's history.
            Allure.parameter("device", "${device.deviceName} (${device.id})", true)

            val driver = runtime.driverManager
                .createDriverForDevice(device, appLanguage)

            val session = MobileSession(
                device = device,
                driver = driver,
                appLanguage = appLanguage,
                testParameters = testParameters
            )

            MobileSessionHolder.set(session)

            context.getStore(NAMESPACE)
                .put(SESSION_KEY, session)
        } catch (exception: Exception) {
            MobileSessionHolder.clear()

            runCatching {
                runtime.driverManager
                    .quitDriverForDevice(device)
            }.exceptionOrNull()
                ?.let(exception::addSuppressed)

            runCatching {
                runtime.devicePool.release(device)
            }.exceptionOrNull()
                ?.let(exception::addSuppressed)

            throw IllegalStateException(
                "Failed to initialize mobile session " +
                        "for test '${context.displayName}' " +
                        "on device '${device.id}'",
                exception
            )
        }
    }

    // A failed @BeforeEach of the test class: the test itself never runs,
    // so afterTestExecution is not called.
    override fun handleBeforeEachMethodExecutionException(
        context: ExtensionContext,
        throwable: Throwable
    ) {
        attachFailureState(context, throwable)
        throw throwable
    }

    // Right after the test, before its own @AfterEach:
    // the screen still shows where the test failed.
    override fun afterTestExecution(context: ExtensionContext) {
        context.executionException.ifPresent { attachFailureState(context, it) }
    }

    override fun afterEach(context: ExtensionContext) {
        val session = context.getStore(NAMESPACE)
            .remove(
                SESSION_KEY,
                MobileSession::class.java
            )

        // No session: beforeEach failed and already reported why.
        if (session == null) {
            MobileSessionHolder.clear()
            return
        }

        val runtime = FrameworkRuntimeHolder.get()

        val failures = mutableListOf<Throwable>()

        try {
            runtime.driverManager
                .quitDriverForDevice(session.device)
        } catch (exception: Exception) {
            // DriverManager already names the device.
            failures += exception
        }

        MobileSessionHolder.clear()

        try {
            runtime.devicePool.release(session.device)
        } catch (exception: Exception) {
            failures += IllegalStateException(
                "Failed to release device " +
                        "'${session.device.id}'",
                exception
            )
        }

        if (failures.isNotEmpty()) {
            val cleanupException = IllegalStateException(
                "Mobile session cleanup failed after test " +
                        "'${context.displayName}'"
            )

            failures.forEach(cleanupException::addSuppressed)

            throw cleanupException
        }
    }

    private fun testParameters(
        context: ExtensionContext
    ): List<Any?> {
        // ParameterInfo.get finds only the closest arguments. Walk up the contexts
        // to also get those of an enclosing @ParameterizedClass; the test's own go first.
        return generateSequence(context) { it.parent.orElse(null) }
            .mapNotNull { ParameterInfo.get(it) }
            .distinct()
            .flatMap { it.arguments.toList() }
            .toList()
    }

    // A test skipped by an assumption did not fail: it gets no attachments.
    private fun attachFailureState(context: ExtensionContext, failure: Throwable) {
        if (failure is TestAbortedException) return

        context.getStore(NAMESPACE)
            .get(SESSION_KEY, MobileSession::class.java)
            ?.let(::attachFailureState)
    }

    // Best effort: a dead session must not hide the test failure,
    // and a failed screenshot must not cost the page source.
    // Each has a time limit: an Appium that stopped answering must not hold the device.
    private fun attachFailureState(session: MobileSession) {
        try {
            val screenshot = withTimeLimit(FAILURE_STATE_TIMEOUT, "Screenshot on '${session.device.id}'") {
                session.driver.getScreenshotAs(OutputType.BYTES)
            }

            Allure.attachment(
                "Screenshot on failure (${session.device.id})",
                "image/png",
                screenshot.inputStream(),
                AttachmentOptions.withFileExtension("png")
            )
        } catch (_: Throwable) {
        }

        // The element tree: shows why a locator found nothing.
        try {
            val pageSource = withTimeLimit(FAILURE_STATE_TIMEOUT, "Page source on '${session.device.id}'") {
                session.driver.pageSource
            }

            Allure.attachment(
                "Page source on failure (${session.device.id})",
                "text/xml",
                pageSource,
                AttachmentOptions.withFileExtension("xml")
            )
        } catch (_: Throwable) {
        }
    }

    private companion object {

        val NAMESPACE: ExtensionContext.Namespace =
            ExtensionContext.Namespace.create(
                MobileTestExtension::class.java
            )

        const val SESSION_KEY = "mobile-session"

        // A screenshot or the element tree of a heavy screen takes seconds.
        val FAILURE_STATE_TIMEOUT = 1.minutes
    }
}

/**
 * Language of the session: an [AppLanguage] argument of the test wins,
 * otherwise the run-wide language from [FrameworkConfig]. Chosen once,
 * so the driver and the pages always see the same value.
 */
internal fun sessionAppLanguage(
    testParameters: List<Any?>,
    config: FrameworkConfig
): AppLanguage {
    return testParameters.filterIsInstance<AppLanguage>().firstOrNull()
        ?: config.language
}
