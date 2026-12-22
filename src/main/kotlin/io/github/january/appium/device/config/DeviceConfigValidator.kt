package io.github.january.appium.device.config

import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.DeviceConfig
import io.github.january.appium.device.data.IOSDevice

object DeviceConfigValidator {

    fun validate(config: DeviceConfig) {
        val devices = config.devices

        require(devices.isNotEmpty()) {
            "At least one device must be configured"
        }

        validateUniqueIds(devices)
        validateUniqueUdids(devices)

        devices.forEach(::validateDevice)

        validateUniquePorts(devices)
    }

    private fun validateDevice(device: Device) {
        require(device.id.isNotBlank()) {
            "Device id must not be blank"
        }

        require(device.platformVersion.isNotBlank()) {
            "platformVersion must not be blank for device '${device.id}'"
        }

        require(device.deviceName.isNotBlank()) {
            "deviceName must not be blank for device '${device.id}'"
        }

        require(device.udid.isNotBlank()) {
            "udid must not be blank for device '${device.id}'"
        }

        validatePort(
            deviceId = device.id,
            fieldName = "serverPort",
            port = device.serverPort
        )

        when (device) {
            is AndroidDevice -> validateAndroidDevice(device)
            is IOSDevice -> validateIosDevice(device)
        }
    }

    private fun validateAndroidDevice(device: AndroidDevice) {
        validatePort(
            deviceId = device.id,
            fieldName = "systemPort",
            port = device.systemPort
        )

        validatePort(
            deviceId = device.id,
            fieldName = "chromedriverPort",
            port = device.chromedriverPort
        )

        require(device.appPackage.isNotBlank()) {
            "appPackage must not be blank for Android device '${device.id}'"
        }

        require(device.appActivity.isNotBlank()) {
            "appActivity must not be blank for Android device '${device.id}'"
        }

        if (device.isEmulator) {
            validateAndroidEmulator(device)
        } else {
            require(device.avdPort == null) {
                "avdPort must not be configured for real Android device '${device.id}'"
            }
        }
    }

    private fun validateAndroidEmulator(device: AndroidDevice) {
        val avdPort = requireNotNull(device.avdPort) {
            "avdPort is required for Android emulator '${device.id}'"
        }

        validatePort(
            deviceId = device.id,
            fieldName = "avdPort",
            port = avdPort
        )

        require(avdPort < 65535) {
            "avdPort=$avdPort is invalid for Android emulator " +
                    "'${device.id}' because port ${avdPort + 1} is also required"
        }

        require(avdPort % 2 == 0) {
            "avdPort=$avdPort must be an even number " +
                    "for Android emulator '${device.id}'"
        }

        val expectedUdid = "emulator-$avdPort"

        require(device.udid == expectedUdid) {
            "Android emulator '${device.id}' has udid='${device.udid}', " +
                    "but avdPort=$avdPort requires udid='$expectedUdid'"
        }
    }

    private fun validateIosDevice(device: IOSDevice) {
        validatePort(
            deviceId = device.id,
            fieldName = "wdaLocalPort",
            port = device.wdaLocalPort
        )

        require(device.bundleId.isNotBlank()) {
            "bundleId must not be blank for iOS device '${device.id}'"
        }
    }

    private fun validateUniqueIds(devices: List<Device>) {
        val duplicates = devices
            .groupBy { device -> device.id }
            .filterValues { matchingDevices ->
                matchingDevices.size > 1
            }
            .keys

        require(duplicates.isEmpty()) {
            "Duplicate device ids: ${duplicates.joinToString()}"
        }
    }

    private fun validateUniqueUdids(devices: List<Device>) {
        val duplicates = devices
            .groupBy { device -> device.udid }
            .filterValues { matchingDevices ->
                matchingDevices.size > 1
            }
            .mapValues { (_, matchingDevices) ->
                matchingDevices.map { device -> device.id }
            }

        require(duplicates.isEmpty()) {
            duplicates.entries.joinToString(
                prefix = "Duplicate device UDIDs: "
            ) { (udid, deviceIds) ->
                "'$udid' is used by ${deviceIds.joinToString()}"
            }
        }
    }

    private fun validateUniquePorts(devices: List<Device>) {
        val portUsages = buildList {
            devices.forEach { device ->
                add(
                    PortUsage(
                        port = device.serverPort,
                        deviceId = device.id,
                        fieldName = "serverPort"
                    )
                )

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

        val collisions = portUsages
            .groupBy { usage -> usage.port }
            .filterValues { usages -> usages.size > 1 }

        require(collisions.isEmpty()) {
            collisions.entries
                .sortedBy { (port, _) -> port }
                .joinToString(
                    prefix = "Port collisions detected: "
                ) { (port, usages) ->
                    val owners = usages.joinToString { usage ->
                        "${usage.deviceId}.${usage.fieldName}"
                    }

                    "$port is used by $owners"
                }
        }
    }

    private fun validatePort(
        deviceId: String,
        fieldName: String,
        port: Int
    ) {
        require(port in 1..65535) {
            "$fieldName=$port is invalid for device '$deviceId'. " +
                    "Port must be between 1 and 65535"
        }
    }

    private data class PortUsage(
        val port: Int,
        val deviceId: String,
        val fieldName: String
    )
}