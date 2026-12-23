package io.github.january.appium

import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.util.Properties

class ReportSetupTest {

    // Remark 1: unit tests of the framework must not fill the report of device tests.
    @Test
    fun `unit tests write Allure results apart from device tests`() {
        val properties = Properties().apply {
            ReportSetupTest::class.java.getResourceAsStream("/allure.properties")!!.use(::load)
        }
        val deviceResults = properties.getProperty("allure.results.directory")

        // A system property wins over allure.properties in Allure.
        val unitResults = System.getProperty("allure.results.directory") ?: deviceResults

        assertNotEquals(deviceResults, unitResults)
    }
}
