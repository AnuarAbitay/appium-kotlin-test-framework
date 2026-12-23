package io.github.january.appium.testing

import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.InetAddress
import java.net.ServerSocket

// Devices for tests: change only what a test cares about with copy().

val androidPhone = AndroidDevice(
    id = "android-phone-1",
    platformVersion = "15",
    deviceName = "Pixel 9",
    udid = "R58M123ABC",
    serverPort = 4723,
    isEmulator = false,
    systemPort = 8200,
    chromedriverPort = 9515,
    appPackage = "com.example.app",
    appActivity = ".MainActivity"
)

val androidEmulator = androidPhone.copy(
    id = "android-emulator-1",
    deviceName = "Pixel_9",
    udid = "emulator-5554",
    isEmulator = true,
    avdPort = 5554
)

val iosSimulator = IOSDevice(
    id = "ios-simulator-1",
    platformVersion = "18.0",
    deviceName = "iPhone 16 Pro",
    udid = "AAAAAAAA-1111-2222-3333-444444444444",
    serverPort = 4724,
    isEmulator = true,
    wdaLocalPort = 8100,
    bundleId = "com.example.app"
)

val iosPhone = iosSimulator.copy(
    id = "ios-phone-1",
    udid = "00008110-000A1B2C3D4E5F6A",
    isEmulator = false
)

/** A port nothing listens on right now, for a fake Appium. */
fun freePort(): Int =
    ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }

/** Skips the test where node, which runs the fake Appium, is not installed. */
fun assumeNodeInstalled() =
    assumeTrue(CommandExecutor.execute("node", "--version").isSuccessful, "node is not installed")
