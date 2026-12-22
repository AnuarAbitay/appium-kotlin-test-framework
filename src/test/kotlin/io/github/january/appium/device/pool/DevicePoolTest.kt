package io.github.january.appium.device.pool

import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class DevicePoolTest {

    private val first = device("ios-1", "UDID-1", 4724, 8100)
    private val second = device("ios-2", "UDID-2", 4725, 8101)

    @Test
    fun `acquired device is not given out again until released`() {
        val pool = pool(first)

        assertSame(first, pool.acquire(LONG))
        assertThrows<IllegalStateException> { pool.acquire(SHORT) }

        pool.release(first)

        assertSame(first, pool.acquire(SHORT))
    }

    @Test
    fun `waiting test gets the device as soon as another test releases it`() {
        val pool = pool(first)
        pool.acquire(LONG)

        thread {
            Thread.sleep(200)
            pool.release(first)
        }

        assertSame(first, pool.acquire(LONG))
    }

    @Test
    fun `parallel tests never share a device`() {
        val pool = pool(first, second)
        val inUse = Collections.synchronizedSet(mutableSetOf<String>())
        val clashes = Collections.synchronizedList(mutableListOf<String>())
        val executor = Executors.newFixedThreadPool(6)

        repeat(300) {
            executor.submit {
                val device = pool.acquire(10.seconds)

                if (!inUse.add(device.id)) {
                    clashes += device.id
                }

                Thread.yield()
                inUse.remove(device.id)
                pool.release(device)
            }
        }

        executor.shutdown()
        assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(emptyList<String>(), clashes)
    }

    @Test
    fun `releasing twice is rejected`() {
        val pool = pool(first)
        pool.release(pool.acquire(LONG))

        val error = assertThrows<IllegalStateException> { pool.release(first) }

        assertTrue("already been released" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `releasing an unknown device is rejected`() {
        val pool = pool(first)

        val error = assertThrows<IllegalStateException> { pool.release(second) }

        assertTrue("not registered" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `releasing a device with a changed configuration is rejected`() {
        val pool = pool(first)
        pool.acquire(LONG)

        assertThrows<IllegalStateException> { pool.release(first.copy(serverPort = 5000)) }
    }

    @Test
    fun `pool must be filled once before use`() {
        val pool = DevicePool()

        assertThrows<IllegalStateException> { pool.acquire(SHORT) }
        assertThrows<IllegalArgumentException> { pool.initialize(emptyList()) }

        pool.initialize(listOf(first))

        assertThrows<IllegalStateException> { pool.initialize(listOf(second)) }
    }

    @Test
    fun `cleared pool can be filled again`() {
        val pool = pool(first)
        pool.acquire(LONG)

        pool.clear()
        pool.initialize(listOf(second))

        assertSame(second, pool.acquire(SHORT))
    }

    /** The error has to explain why the test failed: which devices are busy. */
    @Test
    fun `timeout error names the busy devices in plain words`() {
        val pool = pool(first)
        pool.acquire(LONG)

        val error = assertThrows<IllegalStateException> { pool.acquire(SHORT) }

        val message = error.message.orEmpty()

        assertTrue("ios-1" in message, message)
        assertFalse("PT0" in message, message)
    }

    private fun pool(vararg devices: IOSDevice) =
        DevicePool().apply { initialize(devices.toList()) }

    private fun device(id: String, udid: String, serverPort: Int, wdaLocalPort: Int) = IOSDevice(
        id = id,
        platformVersion = "18.0",
        deviceName = "iPhone 16 Pro",
        udid = udid,
        serverPort = serverPort,
        isEmulator = true,
        wdaLocalPort = wdaLocalPort,
        bundleId = "com.example.app"
    )

    private companion object {
        val SHORT = 100.milliseconds
        val LONG = 5.seconds
    }
}
