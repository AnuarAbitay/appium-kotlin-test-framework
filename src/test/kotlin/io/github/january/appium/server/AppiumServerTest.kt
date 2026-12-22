package io.github.january.appium.server

import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.device.data.IOSDevice
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Path
import java.time.Duration

/**
 * Runs the factory and manager against a fake Appium: a small node script
 * that answers GET /status and writes the arguments it got to a file.
 * Skipped where node is not installed.
 */
class AppiumServerTest {

    @TempDir
    lateinit var dir: Path

    private val started = mutableListOf<Process>()

    @Test
    fun `server starts, answers status and stops`() {
        val device = device("ios-1", freePort())
        val manager = AppiumServerManager(AppiumServerFactory(fakeAppium().path))

        manager.startServersForDevices(listOf(device))
        manager.waitForServerReady(device)
        manager.stopAllServers()

        assertFalse(isListening(device.serverPort))
    }

    @Test
    fun `failed start stops the servers already started`() {
        val good = device("ios-1", freePort())
        val bad = device("ios-2", freePort())
        listen(bad.serverPort, scriptName = "other-service.js")
        val manager = AppiumServerManager(AppiumServerFactory(fakeAppium().path))

        runCatching { manager.startServersForDevices(listOf(good, bad)) }

        assertFalse(manager.isServerRunningForDevice(good))
        assertFalse(isListening(good.serverPort))
    }

    /** Remark 1: a port taken on 127.0.0.1 must be reported before Appium is started. */
    @Test
    fun `busy port is reported and Appium is not started`() {
        val port = freePort()
        listen(port, scriptName = "other-service.js")
        val factory = AppiumServerFactory(fakeAppium().path)

        val error = startWithin(factory, device("ios-1", port))

        assertTrue("already in use" in error?.message.orEmpty(), error?.message)
        assertFalse(argumentsFile(port).exists(), "Appium was started on a busy port")
    }

    /** Remark 2: an Appium the framework did not start, e.g. for Appium Inspector, must survive. */
    @Test
    fun `foreign Appium on the port is left running`() {
        val port = freePort()
        val inspectorAppium = listen(port, scriptName = "appium-inspector-server.js")
        val factory = AppiumServerFactory(fakeAppium().path)

        val error = startWithin(factory, device("ios-1", port))

        assertTrue(inspectorAppium.isAlive, "a foreign Appium was killed")
        assertTrue("already in use" in error?.message.orEmpty(), error?.message)
    }

    /** Remark 3: the full Appium log of each server is kept in a file. */
    @Test
    fun `full Appium log goes to a file per device`() {
        val device = device("ios-1", freePort())
        val manager = AppiumServerManager(AppiumServerFactory(fakeAppium().path))

        manager.startServersForDevices(listOf(device))
        manager.stopAllServers()

        val arguments = argumentsFile(device.serverPort).readLines()

        assertTrue(arguments.contains("error:debug"), arguments.toString())
        assertTrue(arguments.any { it.endsWith("appium-logs/ios-1.log") }, arguments.toString())
    }

    @org.junit.jupiter.api.AfterEach
    fun stopListeners() {
        started.forEach(Process::destroyForcibly)
    }

    private fun startWithin(factory: AppiumServerFactory, device: IOSDevice): Throwable? =
        assertTimeoutPreemptively(Duration.ofSeconds(20), ThrowingSupplier {
            runCatching { factory.createAndStartServer(device).also(factory::stopServerInstance) }
                .exceptionOrNull()
        })

    /** Fake Appium: answers 200 on every path. */
    private fun fakeAppium(): File {
        val script = dir.resolve("fake-appium.js").toFile()

        script.writeText(
            """
            const args = process.argv.slice(2);
            const port = Number(args[args.indexOf('--port') + 1]);
            require('fs').writeFileSync('${dir.toAbsolutePath()}/' + port + '.args', args.join('\n'));
            require('http')
              .createServer((request, response) => { response.writeHead(200); response.end('{"value":{"ready":true}}'); })
              .listen(port, '127.0.0.1');
            """.trimIndent()
        )

        return script
    }

    private fun argumentsFile(port: Int) = dir.resolve("$port.args").toFile()

    /** Another program listening on 127.0.0.1:[port], started as `node <scriptName>`. */
    private fun listen(port: Int, scriptName: String): Process {
        val script = dir.resolve(scriptName).toFile()
        script.writeText("require('net').createServer().listen($port, '127.0.0.1');")

        val process = ProcessBuilder("node", script.absolutePath).start()
        started += process

        repeat(50) {
            if (isListening(port)) return process
            Thread.sleep(100)
        }

        error("test listener did not start on $port")
    }

    private fun isListening(port: Int): Boolean =
        runCatching { Socket(InetAddress.getLoopbackAddress(), port).close() }.isSuccess

    private fun freePort(): Int =
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }

    private fun device(id: String, port: Int) = IOSDevice(
        id = id,
        platformVersion = "18.0",
        deviceName = "iPhone 16 Pro",
        udid = "UDID-$id",
        serverPort = port,
        isEmulator = true,
        wdaLocalPort = port + 1000,
        bundleId = "com.example.app"
    )

    companion object {
        @JvmStatic
        @BeforeAll
        fun requireNode() {
            assumeTrue(CommandExecutor.execute("node", "--version").isSuccessful, "node is not installed")
        }
    }
}
