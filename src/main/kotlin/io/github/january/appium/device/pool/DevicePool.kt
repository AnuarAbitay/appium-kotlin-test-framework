package io.github.january.appium.device.pool

import io.github.january.appium.device.data.Device
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration

class DevicePool {

    private val availableDevices = LinkedBlockingQueue<Device>()

    private val registeredDevices = ConcurrentHashMap<String, Device>()

    private val acquiredDeviceIds = ConcurrentHashMap.newKeySet<String>()

    private val initialized = AtomicBoolean(false)

    fun initialize(devices: Collection<Device>) {
        require(devices.isNotEmpty()) {
            "DevicePool cannot be initialized with an empty device list"
        }

        check(initialized.compareAndSet(false, true)) {
            "DevicePool has already been initialized"
        }

        devices.forEach { device ->
            registeredDevices[device.id] = device
            availableDevices.add(device)
        }
    }

    fun acquire(timeout: Duration): Device {
        check(initialized.get()) {
            "DevicePool has not been initialized"
        }

        require(!timeout.isNegative()) {
            "Device acquire timeout must not be negative"
        }

        val device = availableDevices.poll(
            timeout.inWholeMilliseconds,
            TimeUnit.MILLISECONDS
        ) ?: error(
            "No free device after $timeout: all ${registeredDevices.size} device(s) are busy " +
                    "(${acquiredDeviceIds.sorted().joinToString()}). " +
                    "Either tests run in more threads than there are devices, " +
                    "or a test holds its device longer than DEVICE_WAIT_TIMEOUT."
        )

        check(acquiredDeviceIds.add(device.id)) {
            "Device '${device.id}' has already been acquired"
        }

        return device
    }

    fun release(device: Device) {
        check(initialized.get()) {
            "DevicePool has not been initialized"
        }

        val registeredDevice = registeredDevices[device.id]
            ?: error(
                "Device '${device.id}' is not registered in DevicePool"
            )

        check(registeredDevice == device) {
            "Device '${device.id}' does not match the registered configuration"
        }

        check(acquiredDeviceIds.remove(device.id)) {
            "Device '${device.id}' was not acquired or has already been released"
        }

        check(availableDevices.offer(device)) {
            "Failed to return device '${device.id}' to DevicePool"
        }
    }

    fun clear() {
        availableDevices.clear()
        registeredDevices.clear()
        acquiredDeviceIds.clear()
        initialized.set(false)
    }
}