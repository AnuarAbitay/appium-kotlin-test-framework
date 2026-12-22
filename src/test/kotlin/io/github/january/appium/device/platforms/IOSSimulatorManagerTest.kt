package io.github.january.appium.device.platforms

import io.github.january.appium.command.CommandResult
import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class IOSSimulatorManagerTest {

    private val simulator = IOSDevice(
        id = "ios-simulator-1",
        platformVersion = "18.0",
        deviceName = "iPhone 16 Pro",
        udid = "F2283521-29AC-4945-BDE0-BB6EE1964950",
        serverPort = 4724,
        isEmulator = true,
        wdaLocalPort = 8100,
        bundleId = "com.example.app"
    )

    @Test
    fun `booted simulator is shut down`() {
        val simctl = FakeSimctl(state = "Booted")

        IOSSimulatorManager(simctl.commands).shutdownSimulators(listOf(simulator))

        assertTrue(simctl.commands.ran("simctl", "shutdown", simulator.udid))
    }

    @Test
    fun `simulator already shut down is left alone`() {
        val simctl = FakeSimctl(state = "Shutdown")

        IOSSimulatorManager(simctl.commands).shutdownSimulators(listOf(simulator))

        assertFalse(simctl.commands.ran("simctl", "shutdown"))
    }

    @Test
    fun `unknown simulator udid is reported`() {
        val simctl = FakeSimctl(state = null)

        val error = assertThrows<IllegalStateException> {
            IOSSimulatorManager(simctl.commands).shutdownSimulators(listOf(simulator))
        }

        assertTrue("was not found" in error.message.orEmpty(), error.message)
    }

    /** A simulator whose iOS version was removed with an Xcode update. */
    @Test
    fun `unavailable simulator is reported with the reason`() {
        val simctl = FakeSimctl(state = "Shutdown", available = false)

        val error = assertThrows<IllegalStateException> {
            IOSSimulatorManager(simctl.commands).bootSimulators(listOf(simulator))
        }

        val message = error.message.orEmpty()

        assertTrue("is unavailable: runtime profile not found" in message, message)
        assertFalse(simctl.commands.ran("simctl", "boot"))
    }

    @Test
    fun `shut down simulator is booted`() {
        val simctl = FakeSimctl(state = "Shutdown")

        IOSSimulatorManager(simctl.commands).bootSimulators(listOf(simulator))

        assertTrue(simctl.commands.ran("simctl", "boot", simulator.udid))
    }

    /**
     * A small simctl with one simulator in [state] next to another one;
     * null means the simulator is not installed.
     */
    private inner class FakeSimctl(
        @Volatile var state: String?,
        private val available: Boolean = true
    ) {

        val commands = FakeCommands(respond = ::answer)

        private fun answer(command: List<String>): CommandResult = when {
            "list" in command -> ok(
                """
                {"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-18-0": [
                  {"udid": "E2691457-3424-4C3E-B59D-8CDA9DB5F1CB", "name": "iPhone 16",
                   "state": "Booted", "isAvailable": true}
                  ${state?.let { ", " + ourSimulator(it) } ?: ""}
                ]}}
                """
            )
            "shutdown" in command -> ok().also { state = "Shutdown" }
            "boot" in command -> ok().also { state = "Booted" }
            else -> ok()
        }

        private fun ourSimulator(state: String): String {
            val unavailable = if (available) "" else ", \"availabilityError\": \"runtime profile not found\""

            return """{"udid": "${simulator.udid}", "name": "iPhone 16 Pro", """ +
                    """"state": "$state", "isAvailable": $available$unavailable}"""
        }
    }
}
