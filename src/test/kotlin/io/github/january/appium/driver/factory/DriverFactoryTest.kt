package io.github.january.appium.driver.factory

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.github.january.appium.command.CommandExecutor
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.device.platforms.AndroidEmulatorManager
import io.github.january.appium.device.platforms.FakeCommands
import io.github.january.appium.device.platforms.failed
import io.github.january.appium.driver.options.AndroidOptionsFactory
import io.github.january.appium.driver.options.IOSOptionsFactory
import io.github.january.appium.server.AppiumServerFactory
import io.github.january.appium.server.AppiumServerManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket

/**
 * Runs both factories against a fake Appium: a node script that records
 * every request and fails the first N session starts on demand.
 * Skipped where node is not installed.
 */
class DriverFactoryTest {

    @TempDir
    lateinit var dir: File

    private val servers by lazy { AppiumServerManager(AppiumServerFactory(fakeAppium().path)) }

    private val phone by lazy {
        AndroidDevice(
            id = "android-phone-1",
            platformVersion = "15",
            deviceName = "Pixel 9",
            udid = "R58M123ABC",
            serverPort = freePort(),
            isEmulator = false,
            systemPort = 8200,
            chromedriverPort = 9515,
            appPackage = "com.example.app",
            appActivity = ".MainActivity"
        )
    }

    private val iPhone by lazy {
        IOSDevice(
            id = "ios-phone-1",
            platformVersion = "18.0",
            deviceName = "iPhone 16 Pro",
            udid = "00008110-000A1B2C3D4E5F6A",
            serverPort = freePort(),
            isEmulator = false,
            wdaLocalPort = 8100,
            bundleId = "com.example.app"
        )
    }

    @AfterEach
    fun stopServers() {
        servers.stopAllServers()
    }

    private fun androidFactory(): AndroidDriverFactory {
        val apk = File(dir, "app.apk").apply { writeText("apk") }
        // A real phone never reaches the emulator manager.
        val emulators = AndroidEmulatorManager(FakeCommands { failed("not expected") })
        return AndroidDriverFactory(AndroidOptionsFactory(apk.path), servers, emulators)
    }

    private fun iosFactory(): IOSDriverFactory {
        val app = File(dir, "Device.app").apply { mkdirs() }
        return IOSDriverFactory(IOSOptionsFactory("", app.path), servers)
    }

    private fun failNextSessions(count: Int) {
        File(dir, "fail-sessions").writeText(count.toString())
    }

    private fun requests(): List<JsonNode> =
        File(dir, "requests.log").readLines().map(ObjectMapper()::readTree)

    private fun sessionRequests(): List<JsonNode> =
        requests()
            .filter { it["method"].asText() == "POST" && it["url"].asText() == "/session" }
            .map { it["capabilities"] }

    private fun settingsRequests(): List<JsonNode> =
        requests()
            .filter { it["url"].asText().endsWith("/appium/settings") }
            .map { ObjectMapper().readTree(it["body"].asText())["settings"] }

    @Test
    fun `Android session gets the speed settings`() {
        servers.startServersForDevices(listOf(phone))

        androidFactory().createDriverForDevice(phone, AppLanguage.EN).quit()

        assertEquals(0, settingsRequests().single()["waitForIdleTimeout"].asInt())
    }

    @Test
    fun `Android app is installed until a session starts, then skipped`() {
        servers.startServersForDevices(listOf(phone))
        val factory = androidFactory()
        failNextSessions(1)

        assertThrows<IllegalStateException> { factory.createDriverForDevice(phone, AppLanguage.EN) }
        factory.createDriverForDevice(phone, AppLanguage.EN).quit()
        factory.createDriverForDevice(phone, AppLanguage.EN).quit()

        val enforceInstall = sessionRequests().map { it["appium:enforceAppInstall"].asBoolean() }
        assertEquals(listOf(true, true, false), enforceInstall)
    }

    @Test
    fun `iPhone WDA counts as built only after a session started`() {
        servers.startServersForDevices(listOf(iPhone))
        val factory = iosFactory()
        failNextSessions(1)

        assertThrows<IllegalStateException> { factory.createDriverForDevice(iPhone, AppLanguage.EN) }
        factory.createDriverForDevice(iPhone, AppLanguage.EN).quit()
        factory.createDriverForDevice(iPhone, AppLanguage.EN).quit()

        val prebuilt = sessionRequests().map { it["appium:usePrebuiltWDA"]?.asBoolean() }
        assertEquals(listOf(null, null, true), prebuilt)
    }

    @Test
    fun `device without a running server fails before calling Appium`() {
        val error = assertThrows<IllegalStateException> {
            androidFactory().createDriverForDevice(phone, AppLanguage.EN)
        }

        assertTrue("has not been started" in error.message.orEmpty(), error.message)
        assertFalse(File(dir, "requests.log").exists())
    }

    // Remark 1: the reason from Appium must be in the message,
    // the retry log shows nothing else.
    @Test
    fun `failed Android session names the reason from Appium`() {
        servers.startServersForDevices(listOf(phone))
        failNextSessions(1)

        val error = assertThrows<IllegalStateException> {
            androidFactory().createDriverForDevice(phone, AppLanguage.EN)
        }

        assertTrue(REASON in error.message.orEmpty(), error.message)
    }

    // Remark 1, iOS.
    @Test
    fun `failed iOS session names the reason from Appium`() {
        servers.startServersForDevices(listOf(iPhone))
        failNextSessions(1)

        val error = assertThrows<IllegalStateException> {
            iosFactory().createDriverForDevice(iPhone, AppLanguage.EN)
        }

        assertTrue(REASON in error.message.orEmpty(), error.message)
    }

    // Remark 4: these change how locators work, unlike Appium Inspector.
    @Test
    fun `settings that change locators are left at Appium defaults`() {
        servers.startServersForDevices(listOf(phone))

        androidFactory().createDriverForDevice(phone, AppLanguage.EN).quit()

        val settings = settingsRequests().single()
        assertNull(settings["disableIdLocatorAutocompletion"])
        assertNull(settings["ignoreUnimportantViews"])
        assertNull(settings["waitForSelectorTimeout"])
    }

    private fun fakeAppium(): File {
        val script = File(dir, "fake-appium.js")

        script.writeText(
            """
            const fs = require('fs');
            const args = process.argv.slice(2);
            const port = Number(args[args.indexOf('--port') + 1]);
            const dir = '${dir.absolutePath}';
            let sessions = 0;
            const requested = (body) => {
              const capabilities = JSON.parse(body).capabilities;
              return Object.assign({}, capabilities.alwaysMatch, (capabilities.firstMatch || [])[0]);
            };
            require('http').createServer((request, response) => {
              let body = '';
              request.on('data', (chunk) => body += chunk);
              request.on('end', () => {
                const send = (code, value) => {
                  response.writeHead(code, { 'Content-Type': 'application/json' });
                  response.end(JSON.stringify({ value }));
                };
                if (request.url === '/status') return send(200, { ready: true });
                const entry = { method: request.method, url: request.url, body };
                if (request.method === 'POST' && request.url === '/session') entry.capabilities = requested(body);
                fs.appendFileSync(dir + '/requests.log', JSON.stringify(entry) + '\n');
                if (request.method === 'POST' && request.url === '/session') {
                  sessions++;
                  const failing = fs.existsSync(dir + '/fail-sessions') ? Number(fs.readFileSync(dir + '/fail-sessions', 'utf8')) : 0;
                  if (sessions <= failing) {
                    return send(500, { error: 'session not created', message: '$REASON', stacktrace: '' });
                  }
                  return send(200, { sessionId: 'session-' + sessions, capabilities: requested(body) });
                }
                send(200, null);
              });
            }).listen(port, '127.0.0.1');
            """.trimIndent()
        )

        return script
    }

    private fun freePort(): Int =
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }

    companion object {
        const val REASON = "Could not find a connected Android device in 20000ms"

        @JvmStatic
        @BeforeAll
        fun requireNode() {
            assumeTrue(CommandExecutor.execute("node", "--version").isSuccessful, "node is not installed")
        }
    }
}
