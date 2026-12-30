package io.github.january.appium.device.platforms

import io.github.january.appium.command.CommandResult
import io.github.january.appium.testing.FakeCommands
import io.github.january.appium.testing.iosSimulator
import io.github.january.appium.testing.ok
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class IOSSimulatorManagerTest {

    private val simulator = iosSimulator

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

    // Xcode tools print warnings on stderr now and then: the list must still be read.
    @Test
    fun `warning on stderr does not break the simulator list`() {
        val simctl = FakeSimctl(state = "Shutdown", warning = "objc[1]: Class SimDevice is implemented in both")

        IOSSimulatorManager(simctl.commands).bootSimulators(listOf(simulator))

        assertTrue(simctl.commands.ran("simctl", "boot", simulator.udid))
    }

    /**
     * A small simctl with one simulator in [state] next to another one;
     * null means the simulator is not installed. [warning] goes to stderr of the list.
     */
    private inner class FakeSimctl(
        @Volatile var state: String?,
        private val available: Boolean = true,
        private val warning: String? = null
    ) {

        val commands = FakeCommands(respond = ::answer)

        private fun answer(command: List<String>): CommandResult = when {
            "list" in command -> {
                val list = """
                {"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-18-0": [
                  {"udid": "E2691457-3424-4C3E-B59D-8CDA9DB5F1CB", "name": "iPhone 16",
                   "state": "Booted", "isAvailable": true}
                  ${state?.let { ", " + ourSimulator(it) } ?: ""}
                ]}}
                """

                CommandResult(0, output = listOfNotNull(warning, list).joinToString("\n"), stdout = list)
            }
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
