package io.github.january.appium.device.platforms

import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.command.CommandRunner
import io.github.january.appium.device.platforms.AndroidEmulatorManager.AdbDeviceState.ABSENT
import io.github.january.appium.device.platforms.AndroidEmulatorManager.AdbDeviceState.OFFLINE
import io.github.january.appium.device.platforms.AndroidEmulatorManager.AdbDeviceState.ONLINE
import io.github.january.appium.device.platforms.AndroidEmulatorManager.AdbDeviceState.UNAUTHORIZED
import io.github.january.appium.device.platforms.AndroidEmulatorManager.AdbDeviceState.UNKNOWN
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.util.keepLog
import io.github.january.appium.util.waitUntil
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.apache.logging.log4j.kotlin.logger
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Starts, prepares and stops Android emulators through [commands]. */
class AndroidEmulatorManager(
    private val commands: CommandRunner = CommandExecutor,
    // false opens an emulator window: handy to watch a test locally.
    private val headless: Boolean = true
) {

    /**
     * Emulators started in this run, by device id. Shutdown stops the
     * process when ADB cannot: `emu kill` hung, or the emulator is missing
     * from a just-restarted ADB server. `emulator` execs into qemu, so
     * this is the emulator process itself.
     */
    private val emulatorProcesses = ConcurrentHashMap<String, Process>()

    fun bootEmulators(
        devices: List<Device>
    ) = runBlocking {
        val androidEmulators = devices
            .filterIsInstance<AndroidDevice>()
            .filter(Device::isEmulator)

        if (androidEmulators.isEmpty()) {
            return@runBlocking
        }

        shutdownEmulatorsInternal(androidEmulators)

        androidEmulators
            .map { device ->
                async(IO) {
                    startAndPrepareEmulator(device)
                }
            }
            .awaitAll()
    }

    fun shutdownEmulators(
        devices: List<Device>
    ) = runBlocking {
        val androidEmulators = devices
            .filterIsInstance<AndroidDevice>()
            .filter(Device::isEmulator)

        shutdownEmulatorsInternal(androidEmulators)
    }

    /**
     * Checks before a session that an emulator booted earlier still works.
     * Waits while it is offline or busy. Unlike at boot, an emulator missing
     * from ADB here has crashed or was closed and never comes back by itself,
     * so after [GONE_GRACE] it fails at once instead of waiting [timeout].
     * The grace covers an ADB server restart: emulators reappear in seconds.
     */
    fun waitForAvdReady(
        udid: String,
        timeout: Duration = 2.minutes
    ) {
        var missingSince: TimeMark? = null

        val isReady = waitUntil(timeout, pollInterval = 1.seconds) {
            if (getAdbDeviceState(udid) != ABSENT) {
                missingSince = null
                return@waitUntil isDeviceReady(udid)
            }

            val since = missingSince
                ?: TimeSource.Monotonic.markNow().also { missingSince = it }

            check(since.elapsedNow() < GONE_GRACE) {
                "Android emulator '$udid' is gone from ADB: it crashed or was closed. " +
                        "Start it again or restart the run"
            }

            false
        }

        check(isReady) {
            "Android emulator '$udid' was not ready within $timeout. " +
                    "Current ADB state: ${getAdbDeviceState(udid)}"
        }
    }

    private suspend fun shutdownEmulatorsInternal(
        devices: List<Device>
    ) = coroutineScope {
        if (devices.isEmpty()) {
            return@coroutineScope
        }

        startAdbServer()

        devices
            .map { device ->
                async(IO) {
                    shutdownEmulator(device)
                }
            }
            .awaitAll()
    }

    /**
     * Once, before adb is called for several devices at the same time: every adb
     * client starts a missing ADB server by itself, and all but one of them fail.
     * A server that is already running is left as it is.
     */
    private fun startAdbServer() {
        val result = commands.execute("adb", "start-server")

        check(result.isSuccessful) {
            "Failed to start the ADB server. " +
                    "Exit code: ${result.exitCode}. " +
                    "Output: ${result.output}"
        }
    }

    private fun startAndPrepareEmulator(
        device: AndroidDevice
    ) {
        check(getAdbDeviceState(device.udid) == ABSENT) {
            "Android emulator '${device.id}' is still visible in ADB " +
                    "before startup"
        }

        logger.info { "Boot Android emulator '${device.id}' (${device.deviceName})" }

        val logFile = File(EMULATOR_LOG_DIR, "${device.id}.log")
        keepLog(logFile, "earlier")
        val emulator = startEmulator(device, logFile)
        emulatorProcesses[device.id] = emulator

        val isReady = waitUntil(
            timeout = BOOT_TIMEOUT,
            pollInterval = BOOT_POLL_INTERVAL
        ) {
            check(emulator.isAlive) {
                "Android emulator '${device.id}' exited with code ${emulator.exitValue()} " +
                        "during boot. Last output:\n${lastLines(logFile)}\n" +
                        "Full log: ${logFile.absolutePath}"
            }

            isDeviceReady(device.udid)
        }

        check(isReady) {
            "Android emulator '${device.id}' was not ready within $BOOT_TIMEOUT. " +
                    "Current ADB state: ${getAdbDeviceState(device.udid)}. " +
                    "Emulator log: ${logFile.absolutePath}"
        }

        setDeviceName(
            udid = device.udid,
            name = device.deviceName
        )

        prepareDevice(device.udid)
        resetNetworkViaWifi(device.udid)

        logger.info { "Android emulator '${device.id}' is ready" }
    }

    private fun shutdownEmulator(
        device: Device
    ) {
        try {
            shutdownEmulatorViaAdb(device)
        } finally {
            stopEmulatorProcess(device.id)
        }
    }

    private fun stopEmulatorProcess(
        deviceId: String
    ) {
        val process = emulatorProcesses.remove(deviceId)
            ?: return

        // After a clean `emu kill` the process exits by itself.
        if (process.waitFor(PROCESS_EXIT_TIMEOUT.inWholeMilliseconds, MILLISECONDS)) {
            return
        }

        logger.warn { "Android emulator '$deviceId' did not exit through ADB, stopping its process" }

        process.destroy()

        if (!process.waitFor(PROCESS_EXIT_TIMEOUT.inWholeMilliseconds, MILLISECONDS)) {
            process.destroyForcibly()
        }
    }

    private fun shutdownEmulatorViaAdb(
        device: Device
    ) {
        val currentState = getAdbDeviceState(device.udid)

        if (currentState == ABSENT) {
            return
        }

        val shutdownResult = commands.execute(
            "adb",
            "-s",
            device.udid,
            "emu",
            "kill",
            timeout = EMULATOR_KILL_COMMAND_TIMEOUT
        )

        val stateAfterCommand = getAdbDeviceState(device.udid)

        check(
            shutdownResult.isSuccessful ||
                    stateAfterCommand == ABSENT
        ) {
            "Failed to stop Android emulator '${device.id}'. " +
                    "ADB state: $currentState. " +
                    "Exit code: ${shutdownResult.exitCode}. " +
                    "Output: ${shutdownResult.output}"
        }

        val disconnected = waitUntil(
            timeout = SHUTDOWN_TIMEOUT,
            pollInterval = SHUTDOWN_POLL_INTERVAL
        ) {
            getAdbDeviceState(device.udid) == ABSENT
        }

        check(disconnected) {
            "Android emulator '${device.id}' did not disconnect " +
                    "within $SHUTDOWN_TIMEOUT"
        }
    }

    private fun startEmulator(
        device: AndroidDevice,
        logFile: File
    ): Process {
        val avdName = device.deviceName

        val consolePort = requireNotNull(device.avdPort) {
            "avdPort is required for Android emulator '${device.id}'"
        }

        val adbPort = consolePort + 1

        val arguments = buildList {
            add("emulator")
            addAll(listOf("-avd", avdName))
            addAll(listOf("-ports", "$consolePort,$adbPort"))

            if (headless) {
                add("-no-window")
            }

            // Software rendering works everywhere, including CI without a GPU.
            addAll(listOf("-gpu", "swiftshader_indirect", "-feature", "-Vulkan"))

            // A clean device for every run.
            addAll(listOf("-wipe-data", "-no-snapshot-load", "-no-snapshot-save"))

            addAll(listOf("-no-audio", "-no-boot-anim", "-camera-back", "none", "-camera-front", "none"))
            addAll(listOf("-netspeed", "full", "-netdelay", "none", "-skip-adb-auth"))
        }

        return commands.startInBackground(
            *arguments.toTypedArray(),
            outputFile = logFile
        )
    }

    private fun lastLines(file: File): String {
        if (!file.exists()) {
            return "(no output)"
        }

        return file.readLines()
            .takeLast(LOG_LINES_IN_ERROR)
            .joinToString("\n")
            .ifBlank { "(no output)" }
    }

    private fun isDeviceReady(
        udid: String
    ): Boolean {
        return isAdbConnected(udid) &&
                isBootCompleted(udid) &&
                isPackageManagerReady(udid)
    }

    private fun isAdbConnected(
        udid: String
    ): Boolean {
        val result = commands.execute(
            "adb",
            "-s",
            udid,
            "get-state"
        )

        return result.isSuccessful &&
                result.output.trim() == "device"
    }

    private fun isBootCompleted(
        udid: String
    ): Boolean {
        val result = commands.execute(
            "adb",
            "-s",
            udid,
            "shell",
            "getprop",
            "sys.boot_completed"
        )

        return result.isSuccessful &&
                result.output.trim() == "1"
    }

    private fun isPackageManagerReady(
        udid: String
    ): Boolean {
        val result = commands.execute(
            "adb",
            "-s",
            udid,
            "shell",
            "pm",
            "path",
            "android"
        )

        return result.isSuccessful &&
                result.output.contains("package:")
    }

    private fun getAdbDeviceState(
        udid: String
    ): AdbDeviceState {
        val result = commands.execute(
            "adb",
            "devices"
        )

        check(result.isSuccessful) {
            "Failed to get Android devices. " +
                    "Exit code: ${result.exitCode}. " +
                    "Output: ${result.output}"
        }

        val deviceLine = result.output
            .lineSequence()
            .map(String::trim)
            .firstOrNull { line ->
                line.startsWith("$udid\t") ||
                        line.startsWith("$udid ")
            }
            ?: return ABSENT

        val state = deviceLine
            .removePrefix(udid)
            .trim()
            .substringBefore(' ')
            .lowercase()

        return when (state) {
            "device" -> ONLINE
            "offline" -> OFFLINE
            "unauthorized" -> UNAUTHORIZED
            else -> UNKNOWN
        }
    }

    private fun setDeviceName(
        udid: String,
        name: String
    ) {
        val result = commands.execute(
            "adb",
            "-s",
            udid,
            "shell",
            "settings",
            "put",
            "global",
            "device_name",
            name
        )

        check(result.isSuccessful) {
            "Failed to set device name '$name' for '$udid'. " +
                    "Exit code: ${result.exitCode}. " +
                    "Output: ${result.output}"
        }
    }

    private fun prepareDevice(
        udid: String
    ) {
        // namespace, key, value for `adb shell settings put`
        val settings = listOf(
            "global window_animation_scale 0",
            "global transition_animation_scale 0",
            "global animator_duration_scale 0",
            "system screen_brightness_mode 0",
            "system screen_brightness 255",
            "global stay_on_while_plugged_in 3",
            "system screen_off_timeout 2147483647",
            "system accelerometer_rotation 0"
        ).map { setting -> listOf("shell", "settings", "put") + setting.split(" ") } +
                listOf(listOf("shell", "logcat", "-G", "2M"))

        settings.forEach { command ->
            val result = commands.execute(
                "adb",
                "-s",
                udid,
                *command.toTypedArray()
            )

            if (!result.isSuccessful) {
                logger.warn {
                    "Device setting '${command.joinToString(" ")}' failed on $udid: " +
                            result.output.trim()
                }
            }
        }
    }

    /** Turns Wi-Fi off and on: an emulator sometimes boots without network. */
    private fun resetNetworkViaWifi(
        udid: String
    ) {
        val reconnected =
            switchWifi(udid, action = "disable", expectedStatus = "disabled") &&
                    switchWifi(udid, action = "enable", expectedStatus = "enabled") &&
                    waitForWifiConnection(udid)

        if (!reconnected) {
            logger.warn {
                "Wi-Fi did not reconnect on $udid: tests that need network may fail"
            }
        }
    }

    private fun switchWifi(
        udid: String,
        action: String,
        expectedStatus: String
    ): Boolean {
        val result = commands.execute(
            "adb",
            "-s",
            udid,
            "shell",
            "svc",
            "wifi",
            action
        )

        return result.isSuccessful &&
                waitForWifiStatus(
                    udid = udid,
                    expectedStatus = expectedStatus
                )
    }

    private fun waitForWifiStatus(
        udid: String,
        expectedStatus: String,
        timeout: Duration = 5.seconds
    ): Boolean {
        return waitUntil(timeout) {
            val result = commands.execute(
                "adb",
                "-s",
                udid,
                "shell",
                "dumpsys",
                "wifi"
            )

            if (!result.isSuccessful) {
                return@waitUntil false
            }

            result.output
                .lineSequence()
                .firstOrNull { line ->
                    line.contains("Wi-Fi is")
                }
                ?.contains(
                    expectedStatus,
                    ignoreCase = true
                ) == true
        }
    }

    private fun getConnectedSsid(
        udid: String
    ): String? {
        val result = commands.execute(
            "adb",
            "-s",
            udid,
            "shell",
            "dumpsys",
            "netstats"
        )

        if (!result.isSuccessful) {
            return null
        }

        val networkLine = result.output
            .lineSequence()
            .firstOrNull { line ->
                line.contains("iface=wlan0") &&
                        line.contains("wifiNetworkKey=")
            }
            ?: return null

        return Regex("""wifiNetworkKey="([^"]+)"""")
            .find(networkLine)
            ?.groupValues
            ?.getOrNull(1)
    }

    private fun waitForWifiConnection(
        udid: String,
        timeout: Duration = 5.seconds
    ): Boolean {
        return waitUntil(timeout) {
            !getConnectedSsid(udid).isNullOrBlank()
        }
    }

    private companion object {
        val BOOT_TIMEOUT = 4.minutes
        val GONE_GRACE = 5.seconds
        val BOOT_POLL_INTERVAL = 2.seconds

        val SHUTDOWN_TIMEOUT = 30.seconds
        val SHUTDOWN_POLL_INTERVAL = 500.milliseconds
        val EMULATOR_KILL_COMMAND_TIMEOUT = 15.seconds
        val PROCESS_EXIT_TIMEOUT = 5.seconds

        val EMULATOR_LOG_DIR = File("build/emulator-logs")
        const val LOG_LINES_IN_ERROR = 10
    }

    /** State of a device in `adb devices`; ABSENT when it is not listed. */
    private enum class AdbDeviceState {
        ABSENT,
        ONLINE,
        OFFLINE,
        UNAUTHORIZED,
        UNKNOWN
    }
}
