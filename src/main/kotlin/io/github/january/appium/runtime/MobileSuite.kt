package io.github.january.appium.runtime

/**
 * Starts and stops the framework around a JUnit Platform suite.
 *
 * ```
 * @Suite
 * @SelectPackages("tests.checkout")
 * object CheckoutAndroidSuite {
 *     @JvmStatic @BeforeSuite
 *     fun start() = MobileSuite.start("android-emulator-1", "android-emulator-2")
 *
 *     @JvmStatic @AfterSuite
 *     fun stop() = MobileSuite.stop()
 * }
 * ```
 *
 * Device ids refer to `devices.yml`. All devices of one suite
 * must belong to the same platform.
 */
object MobileSuite {

    fun start(vararg deviceIds: String) {
        val runtime = FrameworkRuntime.create(deviceIds.toList())

        runtime.start()

        try {
            FrameworkRuntimeHolder.set(runtime)
        } catch (exception: Exception) {
            runCatching(runtime::stop)
                .exceptionOrNull()
                ?.let(exception::addSuppressed)

            throw exception
        }
    }

    fun stop() {
        val runtime = FrameworkRuntimeHolder.getOrNull()
            ?: return

        try {
            runtime.stop()
        } finally {
            FrameworkRuntimeHolder.clear()
        }
    }
}
