package io.github.january.appium.device.platforms

import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.command.CommandRunner
import com.fasterxml.jackson.databind.ObjectMapper
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.util.waitUntil
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.apache.logging.log4j.kotlin.logger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Boots and shuts down iOS simulators through [commands]. */
class IOSSimulatorManager(
    private val commands: CommandRunner = CommandExecutor
) {

    fun bootSimulators(
        devices: List<Device>
    ) = runBlocking {
        val iosSimulators = devices
            .filterIsInstance<IOSDevice>()
            .filter(Device::isEmulator)

        if (iosSimulators.isEmpty()) {
            return@runBlocking
        }

        shutdownSimulatorsInternal(iosSimulators)

        iosSimulators
            .map { device ->
                async(IO) {
                    bootSimulator(device)
                }
            }
            .awaitAll()
    }

    fun shutdownSimulators(
        devices: List<Device>
    ) = runBlocking {
        val iosSimulators = devices
            .filterIsInstance<IOSDevice>()
            .filter(Device::isEmulator)

        shutdownSimulatorsInternal(iosSimulators)
    }

    private suspend fun shutdownSimulatorsInternal(
        devices: List<IOSDevice>
    ) = coroutineScope {
        devices
            .map { device ->
                async(IO) {
                    shutdownSimulator(device)
                }
            }
            .awaitAll()
    }

    private fun bootSimulator(
        device: IOSDevice
    ) {
        val stateBeforeBoot = getSimulatorState(device)

        check(stateBeforeBoot == SimulatorState.Shutdown) {
            "iOS simulator '${device.id}' must be shutdown before boot, " +
                    "but current state is $stateBeforeBoot"
        }

        val result = commands.execute(
            "xcrun",
            "simctl",
            "boot",
            device.udid,
            timeout = BOOT_COMMAND_TIMEOUT
        )

        val stateAfterCommand = getSimulatorState(device)

        check(
            result.isSuccessful ||
                    stateAfterCommand == SimulatorState.Booted
        ) {
            "Failed to boot iOS simulator '${device.id}'. " +
                    "Exit code: ${result.exitCode}. " +
                    "Output: ${result.output}"
        }

        waitUntilBooted(device)

        logger.info { "iOS simulator '${device.id}' is booted" }
    }

    private fun shutdownSimulator(
        device: IOSDevice
    ) {
        when (val currentState = getSimulatorState(device)) {
            SimulatorState.Absent -> {
                error(
                    "iOS simulator '${device.id}' with UDID " +
                            "'${device.udid}' was not found"
                )
            }

            is SimulatorState.Unavailable -> {
                error(
                    "iOS simulator '${device.id}' with UDID '${device.udid}' " +
                            "is unavailable: ${currentState.reason}. " +
                            "Install its iOS version in Xcode or pick another simulator"
                )
            }

            SimulatorState.Shutdown -> {
                return
            }

            SimulatorState.Booted,
            SimulatorState.Transitioning -> {
                val result = commands.execute(
                    "xcrun",
                    "simctl",
                    "shutdown",
                    device.udid,
                    timeout = SHUTDOWN_COMMAND_TIMEOUT
                )

                val stateAfterCommand = getSimulatorState(device)

                check(
                    result.isSuccessful ||
                            stateAfterCommand == SimulatorState.Shutdown
                ) {
                    "Failed to shutdown iOS simulator '${device.id}'. " +
                            "Current state: $currentState. " +
                            "Exit code: ${result.exitCode}. " +
                            "Output: ${result.output}"
                }
            }
        }

        val shutdownCompleted = waitUntil(
            timeout = SHUTDOWN_TIMEOUT,
            pollInterval = POLL_INTERVAL
        ) {
            getSimulatorState(device) == SimulatorState.Shutdown
        }

        check(shutdownCompleted) {
            "iOS simulator '${device.id}' did not reach Shutdown state " +
                    "within $SHUTDOWN_TIMEOUT. " +
                    "Current state: ${getSimulatorState(device)}"
        }
    }

    private fun waitUntilBooted(
        device: IOSDevice
    ) {
        val result = commands.execute(
            "xcrun",
            "simctl",
            "bootstatus",
            device.udid,
            "-b",
            timeout = BOOT_TIMEOUT
        )

        check(
            result.isSuccessful &&
                    getSimulatorState(device) == SimulatorState.Booted
        ) {
            "iOS simulator '${device.id}' did not finish booting " +
                    "within $BOOT_TIMEOUT. " +
                    "Exit code: ${result.exitCode}. " +
                    "Output: ${result.output}"
        }
    }

    private fun getSimulatorState(
        device: IOSDevice
    ): SimulatorState {
        val result = commands.execute(
            "xcrun",
            "simctl",
            "list",
            "devices",
            "--json"
        )

        check(result.isSuccessful) {
            "Failed to get iOS simulator list. " +
                    "Exit code: ${result.exitCode}. " +
                    "Output: ${result.output}"
        }

        // {"devices": {"<runtime>": [{"udid": ..., "state": "Booted", "isAvailable": true}]}}
        // stdout alone: a warning of an Xcode tool on stderr is not JSON.
        val simulator = JSON.readTree(result.stdout)
            .path("devices")
            .flatMap { runtimeDevices -> runtimeDevices }
            .firstOrNull { node -> node.path("udid").asText() == device.udid }
            ?: return SimulatorState.Absent

        if (!simulator.path("isAvailable").asBoolean(true)) {
            return SimulatorState.Unavailable(
                reason = simulator.path("availabilityError").asText()
                    .ifBlank { "simctl marks it unavailable" }
            )
        }

        return when (simulator.path("state").asText()) {
            "Booted" -> SimulatorState.Booted
            "Shutdown" -> SimulatorState.Shutdown
            else -> SimulatorState.Transitioning
        }
    }

    private sealed interface SimulatorState {
        data object Absent : SimulatorState
        data object Shutdown : SimulatorState
        data object Booted : SimulatorState
        data object Transitioning : SimulatorState
        data class Unavailable(val reason: String) : SimulatorState
    }

    private companion object {
        val BOOT_TIMEOUT = 2.minutes
        val BOOT_COMMAND_TIMEOUT = 30.seconds

        val SHUTDOWN_TIMEOUT = 30.seconds
        val SHUTDOWN_COMMAND_TIMEOUT = 30.seconds

        val POLL_INTERVAL = 500.milliseconds

        val JSON = ObjectMapper()
    }
}