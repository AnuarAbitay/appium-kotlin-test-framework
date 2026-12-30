package io.github.january.appium.page

import com.fasterxml.jackson.databind.ObjectMapper
import io.appium.java_client.AppiumBy
import io.appium.java_client.android.AndroidDriver
import io.appium.java_client.android.options.UiAutomator2Options
import io.appium.java_client.pagefactory.AndroidFindBy
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.server.AppiumServerFactory
import io.github.january.appium.server.AppiumServerManager
import io.github.january.appium.session.MobileSession
import io.github.january.appium.session.MobileSessionHolder
import io.github.january.appium.testing.androidPhone
import io.github.january.appium.testing.assumeNodeInstalled
import io.github.january.appium.testing.freePort
import io.github.january.appium.testing.writeFakeAppium
import io.qameta.allure.Allure
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.openqa.selenium.TimeoutException
import org.openqa.selenium.WebDriverException
import org.openqa.selenium.WebElement
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * Pages on an Android session of a fake Appium, see [writeFakeAppium]:
 * each test tells it how elements answer. Skipped where node is not installed.
 */
class PageBaseTest {

    private class TestPage : PageBase() {
        @AndroidFindBy(id = "card")
        lateinit var card: WebElement

        fun element(id: String): WebElement = driver.findElement(AppiumBy.id(id))

        fun payStep(): String = step("Pay") { "paid" }
    }

    @BeforeEach
    fun setSession() {
        MobileSessionHolder.set(session)
    }

    @AfterEach
    fun clean() {
        MobileSessionHolder.clear()
        File(dir, "routes.json").delete()
        File(dir, "requests.log").delete()
    }

    @Test
    fun `step returns the result of its action and is in the Allure report`() {
        val result = TestPage().payStep()

        val steps = mutableListOf<String>()
        Allure.getLifecycle().updateTest { test -> test.steps.mapTo(steps) { it.name } }
        assertEquals("paid", result)
        assertEquals(listOf("Pay"), steps)
    }

    @Test
    fun `click waits for a clickable element and clicks it`() {
        routes(found("pay"), displayed("pay", true), enabled("pay"))

        TestPage().click(AppiumBy.id("pay"))

        assertEquals(1, requests().count { it.endsWith("/element/pay/click") }, requests().toString())
    }

    @Test
    fun `click tries again when the element went stale`() {
        routes(
            found("pay"), displayed("pay", true), enabled("pay"),
            Route("POST", "/element/pay/click$", STALE, status = 404, times = 1)
        )

        TestPage().click(AppiumBy.id("pay"))

        assertEquals(2, requests().count { it.endsWith("/element/pay/click") }, requests().toString())
    }

    @Test
    fun `waitForVisible gives up after its timeout`() {
        routes(found("spinner"), displayed("spinner", false))
        val started = System.nanoTime()

        assertThrows<TimeoutException> { TestPage().waitForVisible(AppiumBy.id("spinner"), 1.seconds) }

        assertTrue(System.nanoTime() - started < 3.seconds.inWholeNanoseconds)
    }

    @Test
    fun `isChecked reads checked on Android`() {
        routes(found("terms"), attribute("terms", "checked", "true"))
        val page = TestPage()

        assertTrue(page.isChecked(page.element("terms")))
    }

    @Test
    fun `scroll on Android swipes over the middle 60 percent of the screen`() {
        routes(WINDOW)

        TestPage().scroll(PageBase.Direction.DOWN)

        val gesture = scripts().single { it["script"].asText() == "mobile: scrollGesture" }["args"][0]
        assertEquals(400, gesture["top"].asInt())
        assertEquals(1200, gesture["height"].asInt())
        assertEquals("down", gesture["direction"].asText())
    }

    @Test
    fun `swipe on Android swipes over the element`() {
        routes(found("card"))
        val page = TestPage()

        page.swipe(page.element("card"), PageBase.Direction.LEFT)

        val gesture = scripts().single { it["script"].asText() == "mobile: swipeGesture" }["args"][0]
        assertEquals("card", gesture["elementId"][W3C_ELEMENT].asText())
        assertEquals("left", gesture["direction"].asText())
        assertEquals(0.8, gesture["percent"].asDouble())
    }

    // A page field is a proxy that finds its element on use, not the element itself.
    @Test
    fun `swipe works on a page field`() {
        routes(found("card"))
        val page = TestPage()

        page.swipe(page.card, PageBase.Direction.RIGHT)

        val gesture = scripts().single { it["script"].asText() == "mobile: swipeGesture" }["args"][0]
        assertEquals("card", gesture["elementId"][W3C_ELEMENT].asText())
        assertEquals("right", gesture["direction"].asText())
    }

    // Remark 1: Selenium asks for CSS when the attribute is empty,
    // Appium has no CSS in a native app: the wait must go on, not break.
    @Test
    fun `waitForAttribute waits while the attribute is empty`() {
        routes(
            found("balance"),
            attribute("balance", "text", "", times = 2),
            attribute("balance", "text", "1 000"),
            NO_CSS
        )
        val page = TestPage()

        page.waitForAttribute(page.element("balance"), "text", "1 000", 5.seconds)
    }

    @Test
    fun `waitForText waits until the element shows the text`() {
        routes(
            found("total"),
            Route("GET", "/element/total/text$", "", times = 2),
            Route("GET", "/element/total/text$", "1 000")
        )
        val page = TestPage()

        page.waitForText(page.element("total"), "1 000", 5.seconds)
    }

    @Test
    fun `waitForHintContains waits while there is no hint`() {
        routes(
            found("email"),
            attribute("email", "hint", null, times = 2),
            attribute("email", "hint", "Enter a valid email"),
            NO_CSS
        )
        val page = TestPage()

        page.waitForHintContains(page.element("email"), "valid email", 5.seconds)
    }

    // Remark 2: a list re-renders after a scroll; a stale row is not a failure.
    @Test
    fun `scrollTo looks again when a found element went stale`() {
        routes(
            Route("POST", "/elements$", listOf(element("old")), times = 1),
            Route("POST", "/elements$", listOf(element("new"))),
            Route("GET", "/element/old/displayed$", STALE, status = 404),
            displayed("new", true),
            WINDOW
        )

        // Clicking the row shows which element came back, whatever its class.
        TestPage().scrollTo(AppiumBy.id("row")).click()

        assertTrue(requests().any { it.endsWith("/element/new/click") }, requests().toString())
    }

    // Remark 3: a keyboard left on screen must not be a silent surprise.
    @Test
    fun `hideKeyboard on Android reports a failure`() {
        routes(
            Route(
                "POST", "/execute/sync$", error("unknown error", "The software keyboard cannot be hidden"),
                body = "mobile: hideKeyboard", status = 500
            )
        )

        assertThrows<WebDriverException> { TestPage().hideKeyboard() }
    }

    private data class Route(
        val method: String,
        val url: String,
        val value: Any?,
        val body: String? = null,
        val status: Int? = null,
        val times: Int? = null
    )

    private fun routes(vararg routes: Route) {
        File(dir, "routes.json").writeText(mapper.writeValueAsString(routes))
    }

    private fun element(id: String) = mapOf(W3C_ELEMENT to id)

    private fun found(id: String) = Route("POST", "/element$", element(id))

    private fun displayed(id: String, value: Boolean) = Route("GET", "/element/$id/displayed$", value)

    private fun enabled(id: String) = Route("GET", "/element/$id/enabled$", true)

    private fun attribute(id: String, name: String, value: String?, times: Int? = null) =
        Route("GET", "/element/$id/attribute/$name$", value, times = times)

    /** "METHOD /url" of every request the fake Appium got, in order. */
    private fun requests(): List<String> =
        log().map { "${it["method"].asText()} ${it["url"].asText()}" }

    /** Bodies of the scripts the page ran, such as mobile: gestures. */
    private fun scripts() =
        log().filter { it["url"].asText().endsWith("/execute/sync") }
            .map { mapper.readTree(it["body"].asText()) }

    private fun log() =
        File(dir, "requests.log").takeIf(File::exists)?.readLines().orEmpty().map(mapper::readTree)

    companion object {
        private const val W3C_ELEMENT = "element-6066-11e4-a52e-4f735466cecf"

        private val mapper = ObjectMapper()

        private fun error(name: String, message: String) =
            mapOf("error" to name, "message" to message, "stacktrace" to "")

        private val STALE = error("stale element reference", "element is gone")

        // What Appium answers to a CSS request in a native app.
        private val NO_CSS = Route(
            "GET", "/css/", error("unknown method", "Method has not yet been implemented"), status = 404
        )

        private val WINDOW = Route("GET", "/window/rect$", mapOf("x" to 0, "y" to 0, "width" to 1000, "height" to 2000))

        @TempDir
        @JvmStatic
        lateinit var dir: File

        private lateinit var servers: AppiumServerManager
        private lateinit var session: MobileSession

        @JvmStatic
        @BeforeAll
        fun startSession() {
            assumeNodeInstalled()

            val phone = androidPhone.copy(id = "page-phone", serverPort = freePort())

            servers = AppiumServerManager(AppiumServerFactory(writeFakeAppium(dir).path))
            servers.startServersForDevices(listOf(phone))

            val driver = AndroidDriver(servers.getServerUrlForDevice(phone), UiAutomator2Options())
            session = MobileSession(phone, driver, AppLanguage.EN)
        }

        @JvmStatic
        @AfterAll
        fun stopServers() {
            if (::servers.isInitialized) servers.stopAllServers()
        }
    }
}
