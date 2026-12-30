package io.github.january.appium.device.platforms

import io.github.january.appium.command.CommandResult
import io.github.january.appium.testing.FakeCommands
import io.github.january.appium.testing.FakeProcess
import io.github.january.appium.testing.androidEmulator
import io.github.january.appium.testing.captureWarnings
import io.github.january.appium.testing.failed
import io.github.january.appium.testing.ok
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AndroidEmulatorManagerTest {

    private val emulator = androidEmulator.copy(deviceName = "Pixel_9_API_35")

    @Test
    fun `running emulator is killed on shutdown`() {
        val adb = FakeAdb(listed = mapOf("emulator-5554" to "device"))

        AndroidEmulatorManager(adb.commands).shutdownEmulators(listOf(emulator))

        assertTrue(adb.commands.ran("emulator-5554", "emu", "kill"))
    }

    @Test
    fun `emulator missing from adb is not killed`() {
        val adb = FakeAdb(listed = emptyMap())

        AndroidEmulatorManager(adb.commands).shutdownEmulators(listOf(emulator))

        assertFalse(adb.commands.ran("emu", "kill"))
    }

    /** emulator-55540 starts with emulator-5554 but is a different device. */
    @Test
    fun `similar udid in adb devices is not mistaken for the emulator`() {
        val adb = FakeAdb(listed = mapOf("emulator-55540" to "device"))

        AndroidEmulatorManager(adb.commands).shutdownEmulators(listOf(emulator))

        assertFalse(adb.commands.ran("emulator-5554", "emu", "kill"))
    }

    @Test
    fun `emulator that comes up is booted and named`() {
        val adb = FakeAdb(listed = emptyMap())

        AndroidEmulatorManager(adb.commands).bootEmulators(listOf(emulator))

        assertTrue(adb.commands.ran("emulator", "-avd", "Pixel_9_API_35", "-ports", "5554,5555"))
        assertTrue(adb.commands.ran("device_name", "Pixel_9_API_35"))
    }

    @Test
    fun `emulator runs without a window by default and keeps its AVD memory`() {
        val adb = FakeAdb(listed = emptyMap())

        AndroidEmulatorManager(adb.commands).bootEmulators(listOf(emulator))

        assertTrue(adb.commands.ran("emulator", "-no-window"))
        assertFalse(adb.commands.ran("emulator", "-memory"))
        assertFalse(adb.commands.ran("emulator", "-cores"))
    }

    @Test
    fun `emulator window is shown when not headless`() {
        val adb = FakeAdb(listed = emptyMap())

        AndroidEmulatorManager(adb.commands, headless = false).bootEmulators(listOf(emulator))

        assertTrue(adb.commands.ran("emulator", "-avd"))
        assertFalse(adb.commands.ran("emulator", "-no-window"))
    }

    /** Remark 1: the emulator exits in a second, the framework must not wait 4 minutes. */
    @Test
    fun `emulator that dies on start fails fast with its own message`() {
        val dead = FakeProcess(
            alive = false,
            exitCode = 1,
            output = "ERROR | Unknown AVD name [Pixel_9_API_35], use -list-avds to see valid list."
        )
        val adb = FakeAdb(listed = emptyMap(), comesUp = false, emulatorProcess = { dead })

        val error = assertTimeoutPreemptively(Duration.ofSeconds(15), ThrowingSupplier {
            runCatching { AndroidEmulatorManager(adb.commands).bootEmulators(listOf(emulator)) }
                .exceptionOrNull()
        })

        val message = generateSequence(error) { it.cause }.joinToString { it.message.orEmpty() }

        assertTrue("Unknown AVD name" in message, message)
    }

    /** A just-restarted ADB server may not list a running emulator yet. */
    @Test
    fun `emulator missing from adb at shutdown is stopped through its process`() {
        val process = FakeProcess(alive = true)
        val adb = FakeAdb(listed = emptyMap(), emulatorProcess = { process })
        val manager = AndroidEmulatorManager(adb.commands)

        manager.bootEmulators(listOf(emulator))
        adb.devices.clear()
        manager.shutdownEmulators(listOf(emulator))

        assertTrue(process.destroyed)
    }

    @Test
    fun `emulator that ignores emu kill is stopped through its process`() {
        val process = FakeProcess(alive = true)
        val adb = FakeAdb(listed = emptyMap(), failing = "emu", emulatorProcess = { process })
        val manager = AndroidEmulatorManager(adb.commands)

        manager.bootEmulators(listOf(emulator))

        assertThrows<IllegalStateException> { manager.shutdownEmulators(listOf(emulator)) }
        assertTrue(process.destroyed)
    }

    // On a cold ADB server parallel adb clients all try to start it, and all but one fail.
    @Test
    fun `ADB server is started once, before adb is called for every emulator`() {
        val adb = FakeAdb(listed = mapOf("emulator-5554" to "device"))
        val second = emulator.copy(id = "android-emulator-2", udid = "emulator-5556", avdPort = 5556)

        AndroidEmulatorManager(adb.commands).shutdownEmulators(listOf(emulator, second))

        val adbCalls = adb.commands.calls.filter { it.first() == "adb" }
        assertEquals(listOf("adb", "start-server"), adbCalls.first())
        assertEquals(1, adbCalls.count { it == listOf("adb", "start-server") })
    }

    /** Remark 3: other devices on the machine must keep their ADB connection. */
    @Test
    fun `clean shutdown does not restart the ADB server`() {
        val adb = FakeAdb(listed = mapOf("emulator-5554" to "device"))

        AndroidEmulatorManager(adb.commands).shutdownEmulators(listOf(emulator))

        assertFalse(adb.commands.ran("adb", "kill-server"))
    }

    /** Remark 4: a setting that did not apply makes tests flaky, so it must be visible. */
    @Test
    fun `failed device setting is logged`() {
        val adb = FakeAdb(listed = emptyMap(), failing = "window_animation_scale")

        val warnings = captureWarnings {
            AndroidEmulatorManager(adb.commands).bootEmulators(listOf(emulator))
        }

        assertTrue(warnings.any { "window_animation_scale" in it }, warnings.toString())
    }

    /**
     * A small adb: knows which devices are listed, lists an emulator
     * once it was started (if [comesUp]), drops it after `emu kill`.
     */
    private class FakeAdb(
        listed: Map<String, String>,
        private val comesUp: Boolean = true,
        private val failing: String? = null,
        emulatorProcess: () -> FakeProcess = { FakeProcess(alive = true) }
    ) {
        val devices = ConcurrentHashMap(listed)

        val commands = FakeCommands(
            background = {
                if (comesUp) devices["emulator-5554"] = "device"
                emulatorProcess()
            },
            respond = ::answer
        )

        private fun answer(command: List<String>): CommandResult {
            val udid = command.getOrNull(command.indexOf("-s") + 1)

            return when {
                failing != null && failing in command -> failed()
                command == listOf("adb", "devices") -> ok(
                    "List of devices attached\n" +
                            devices.entries.joinToString("\n") { (id, state) -> "$id\t$state" }
                )
                "emu" in command -> ok().also { devices.remove(udid) }
                "get-state" in command -> if (devices[udid] == "device") ok("device") else failed()
                "sys.boot_completed" in command -> ok("1")
                "pm" in command -> ok("package:/system/framework/framework-res.apk")
                "svc" in command -> failed()
                else -> ok()
            }
        }
    }

    @Test
    fun `emulator gone from ADB fails fast instead of waiting the timeout`() {
        val manager = AndroidEmulatorManager(FakeCommands { ok("List of devices attached\n") })

        val error = assertTimeoutPreemptively(Duration.ofSeconds(15), ThrowingSupplier {
            assertThrows<IllegalStateException> {
                manager.waitForAvdReady("emulator-5554", 2.minutes)
            }
        })

        assertTrue("gone from ADB" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `emulator that reappears after an ADB restart is waited for`() {
        val listings = AtomicInteger()

        val commands = FakeCommands { command ->
            val visible = listings.get() >= 2

            when {
                command == listOf("adb", "devices") -> {
                    listings.incrementAndGet()
                    ok("List of devices attached\n" + if (visible) "emulator-5554\tdevice" else "")
                }
                "get-state" in command -> if (visible) ok("device") else failed()
                "sys.boot_completed" in command -> ok("1")
                "pm" in command -> ok("package:/system/framework/framework-res.apk")
                else -> ok()
            }
        }

        AndroidEmulatorManager(commands).waitForAvdReady("emulator-5554", 30.seconds)
    }
}
