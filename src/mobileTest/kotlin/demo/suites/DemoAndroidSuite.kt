package demo.suites

import io.github.january.appium.runtime.MobileSuite
import org.junit.platform.suite.api.AfterSuite
import org.junit.platform.suite.api.BeforeSuite
import org.junit.platform.suite.api.SelectPackages
import org.junit.platform.suite.api.Suite

/** The demo tests on the devices named here; ids come from devices.yml. */
@Suite
@SelectPackages("demo.tests")
object DemoAndroidSuite {

    @JvmStatic
    @BeforeSuite
    fun start() = MobileSuite.start("android-emulator-1")

    @JvmStatic
    @AfterSuite
    fun stop() = MobileSuite.stop()
}
