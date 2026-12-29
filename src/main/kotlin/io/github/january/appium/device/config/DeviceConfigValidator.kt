package io.github.january.appium.device.config

import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.device.data.IOSDevice

object DeviceConfigValidator {

    /**
     * Checks every device and reports all problems in one error,
     * so a hand-edited devices.yml is fixed in one pass.
     */
    fun validate(config: DeviceConfig) {
        val devices = config.devices

        require(devices.isNotEmpty()) {
            "At least one device must be configured"
        }

        val problems = buildList {
            devices.forEach { device -> checkDevice(device) }
            checkUniqueUdids(devices)
            checkUniquePorts(devices)
        }

        require(problems.isEmpty()) {
            "Invalid device configuration, ${problems.size} problem(s):" +
                    problems.joinToString(separator = "") { problem -> "\n  - $problem" }
        }
    }

    private fun MutableList<String>.checkDevice(device: Device) {
        expect(device.id.isNotBlank()) {
            "Device id must not be blank"
        }

        expect(device.platformVersion.isNotBlank()) {
            "platformVersion must not be blank for device '${device.id}'"
        }

        expect(device.deviceName.isNotBlank()) {
            "deviceName must not be blank for device '${device.id}'"
        }

        expect(device.udid.isNotBlank()) {
            "udid must not be blank for device '${device.id}'"
        }

        checkPort(device.id, "serverPort", device.serverPort)

        when (device) {
            is AndroidDevice -> checkAndroidDevice(device)
            is IOSDevice -> checkIosDevice(device)
        }
    }

    private fun MutableList<String>.checkAndroidDevice(device: AndroidDevice) {
        checkPort(device.id, "systemPort", device.systemPort)
        checkPort(device.id, "chromedriverPort", device.chromedriverPort)

        expect(device.appPackage.isNotBlank()) {
            "appPackage must not be blank for Android device '${device.id}'"
        }

        expect(device.appActivity.isNotBlank()) {
            "appActivity must not be blank for Android device '${device.id}'"
        }

        if (device.isEmulator) {
            checkAndroidEmulator(device)
        } else {
            expect(device.avdPort == null) {
                "avdPort must not be configured for real Android device '${device.id}'"
            }
        }
    }

    /** Checks that depend on avdPort run only when it is set. */
    private fun MutableList<String>.checkAndroidEmulator(device: AndroidDevice) {
        val avdPort = device.avdPort

        if (avdPort == null) {
            add("avdPort is required for Android emulator '${device.id}'")
            return
        }

        // A restarted ADB server finds emulators at once only on these ports;
        // others drop out of ADB for seconds and fail a running test.
        expect(avdPort in AVD_PORTS) {
            "avdPort=$avdPort must be between ${AVD_PORTS.first} and ${AVD_PORTS.last} " +
                    "for Android emulator '${device.id}': ADB finds emulators only there"
        }

        expect(avdPort % 2 == 0) {
            "avdPort=$avdPort must be an even number " +
                    "for Android emulator '${device.id}'"
        }

        val expectedUdid = "emulator-$avdPort"

        expect(device.udid == expectedUdid) {
            "Android emulator '${device.id}' has udid='${device.udid}', " +
                    "but avdPort=$avdPort requires udid='$expectedUdid'"
        }
    }

    private fun MutableList<String>.checkIosDevice(device: IOSDevice) {
        checkPort(device.id, "wdaLocalPort", device.wdaLocalPort)

        expect(device.bundleId.isNotBlank()) {
            "bundleId must not be blank for iOS device '${device.id}'"
        }
    }

    private fun MutableList<String>.checkUniqueUdids(devices: List<Device>) {
        devices
            .groupBy { device -> device.udid }
            .filterValues { matchingDevices -> matchingDevices.size > 1 }
            .forEach { (udid, matchingDevices) ->
                add(
                    "Duplicate device UDIDs: '$udid' is used by " +
                            matchingDevices.joinToString { device -> device.id }
                )
            }
    }

    private fun MutableList<String>.checkUniquePorts(devices: List<Device>) {
        val portUsages = buildList {
            devices.forEach { device ->
                add(PortUsage(device.serverPort, device.id, "serverPort"))

                when (device) {
                    is AndroidDevice -> {
                        add(PortUsage(device.systemPort, device.id, "systemPort"))
                        add(PortUsage(device.chromedriverPort, device.id, "chromedriverPort"))

                        device.avdPort?.let { port ->
                            add(PortUsage(port, device.id, "avdPort"))
                            add(PortUsage(port + 1, device.id, "adbPort"))
                        }
                    }

                    is IOSDevice -> {
                        add(PortUsage(device.wdaLocalPort, device.id, "wdaLocalPort"))
                    }
                }
            }
        }

        portUsages
            .groupBy { usage -> usage.port }
            .filterValues { usages -> usages.size > 1 }
            .toSortedMap()
            .forEach { (port, usages) ->
                val owners = usages.joinToString { usage ->
                    "${usage.deviceId}.${usage.fieldName}"
                }

                add("Port collision: $port is used by $owners")
            }
    }

    private fun MutableList<String>.checkPort(
        deviceId: String,
        fieldName: String,
        port: Int
    ) {
        expect(port in 1..65535) {
            "$fieldName=$port is invalid for device '$deviceId'. " +
                    "Port must be between 1 and 65535"
        }
    }

    private inline fun MutableList<String>.expect(
        condition: Boolean,
        problem: () -> String
    ) {
        if (!condition) {
            add(problem())
        }
    }

    private val AVD_PORTS = 5554..5584

    private data class PortUsage(
        val port: Int,
        val deviceId: String,
        val fieldName: String
    )
}
