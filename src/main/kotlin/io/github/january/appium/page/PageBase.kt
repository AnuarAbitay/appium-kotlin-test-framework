package io.github.january.appium.page

import io.appium.java_client.AppiumBy
import io.appium.java_client.AppiumDriver
import io.appium.java_client.HidesKeyboard
import io.appium.java_client.pagefactory.AppiumFieldDecorator
import io.appium.java_client.remote.SupportsContextSwitching
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.Device
import io.github.january.appium.session.MobileSessionHolder
import org.openqa.selenium.By
import org.openqa.selenium.NoSuchElementException
import org.openqa.selenium.StaleElementReferenceException
import org.openqa.selenium.WebElement
import org.openqa.selenium.remote.RemoteWebElement
import org.openqa.selenium.support.PageFactory
import org.openqa.selenium.support.ui.ExpectedCondition
import org.openqa.selenium.support.ui.ExpectedConditions
import org.openqa.selenium.support.ui.WebDriverWait
import java.time.Duration

/**
 * Base class for Page Objects.
 *
 * Works with the driver of the current test thread, so pages can be
 * created anywhere inside a test without passing the driver around.
 * Fields annotated with `@AndroidFindBy` / `@iOSXCUITFindBy` are
 * initialized by [AppiumFieldDecorator].
 */
abstract class PageBase {

    protected val driver: AppiumDriver
        get() = MobileSessionHolder.get().driver

    protected val device: Device
        get() = MobileSessionHolder.get().device

    /** Language the app runs in, e.g. to pick a localized text for OCR. */
    protected val appLanguage: AppLanguage
        get() = MobileSessionHolder.get().appLanguage

    init {
        PageFactory.initElements(AppiumFieldDecorator(driver), this)
    }

    fun waitForVisible(
        locator: By,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitUntil(
        ExpectedConditions.visibilityOfElementLocated(locator),
        timeout
    )

    fun waitForVisible(
        element: WebElement,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitUntil(
        ExpectedConditions.visibilityOf(element),
        timeout
    )

    fun waitForInvisible(
        locator: By,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitUntil(
            ExpectedConditions.invisibilityOfElementLocated(locator),
            timeout
        )
    }

    fun waitForInvisible(
        element: WebElement,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitUntil(
            ExpectedConditions.invisibilityOf(element),
            timeout
        )
    }

    fun waitForClickable(
        locator: By,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitUntil(
        ExpectedConditions.elementToBeClickable(locator),
        timeout
    )

    fun waitForClickable(
        element: WebElement,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitUntil(
        ExpectedConditions.elementToBeClickable(element),
        timeout
    )

    fun click(locator: By) {
        retryOnStale { waitForClickable(locator).click() }
    }

    fun click(element: WebElement) {
        retryOnStale { waitForClickable(element).click() }
    }

    fun type(element: WebElement, text: String) {
        retryOnStale {
            waitForVisible(element).apply {
                clear()
                sendKeys(text)
            }
        }
    }

    fun attribute(element: WebElement, name: String): String {
        return waitForVisible(element).getAttribute(name)
            ?: error("Attribute '$name' is missing on element $element")
    }

    fun waitForAttribute(
        element: WebElement,
        name: String,
        expected: String,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitUntil(
            ExpectedConditions.attributeToBe(element, name, expected),
            timeout
        )
    }

    fun waitForAttributeContains(
        element: WebElement,
        name: String,
        expected: String,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitUntil(
            ExpectedConditions.attributeContains(element, name, expected),
            timeout
        )
    }

    /**
     * Android: placeholder of an empty input field. Apps often change
     * it after validation ("Enter a valid email"), so tests wait for it.
     */
    fun waitForHint(
        element: WebElement,
        expected: String,
        timeout: Duration = DEFAULT_TIMEOUT
    ) = waitForAttribute(element, ANDROID_HINT, expected, timeout)

    fun waitForHintContains(
        element: WebElement,
        expected: String,
        timeout: Duration = DEFAULT_TIMEOUT
    ) = waitForAttributeContains(element, ANDROID_HINT, expected, timeout)

    /** Android `checked` / iOS `value` of a switch or checkbox. */
    fun isChecked(element: WebElement): Boolean {
        val value = if (device.isAndroid) {
            element.getAttribute("checked")
        } else {
            element.getAttribute("value")
        }

        return value == "1" || value.equals("true", ignoreCase = true)
    }

    fun hideKeyboard() {
        val hidden = runCatching {
            (driver as HidesKeyboard).hideKeyboard()
        }.isSuccess

        // XCUITest often cannot hide the keyboard itself:
        // fall back to the keyboard's own dismiss button.
        if (!hidden && device.isIos) {
            driver.findElements(IOS_KEYBOARD_DISMISS_BUTTON)
                .firstOrNull()
                ?.click()
        }
    }

    /**
     * Scrolls the screen until [locator] is displayed.
     * [direction] is where the content moves into view from:
     * DOWN reveals content below the current screen.
     */
    fun scrollTo(
        locator: By,
        direction: Direction = Direction.DOWN,
        maxScrolls: Int = 5
    ): WebElement {
        repeat(maxScrolls + 1) { attempt ->
            driver.findElements(locator)
                .firstOrNull(WebElement::isDisplayed)
                ?.let { return it }

            if (attempt < maxScrolls) {
                scroll(direction)
            }
        }

        throw NoSuchElementException(
            "Element $locator is not visible after $maxScrolls scrolls"
        )
    }

    fun scroll(direction: Direction = Direction.DOWN) {
        if (device.isAndroid) {
            val size = driver.manage().window().size
            // Middle 60% of the screen: avoids status and navigation bars.
            val height = size.height * 6 / 10

            driver.executeScript(
                "mobile: scrollGesture",
                mapOf(
                    "left" to 0,
                    "top" to (size.height - height) / 2,
                    "width" to size.width,
                    "height" to height,
                    "direction" to direction.value,
                    "percent" to SCROLL_PERCENT
                )
            )
        } else {
            driver.executeScript(
                "mobile: scroll",
                mapOf("direction" to direction.value)
            )
        }
    }

    /** Swipes a finger across [element] in [direction], e.g. to reveal row actions. */
    fun swipe(
        element: WebElement,
        direction: Direction = Direction.LEFT
    ) {
        val elementId = (element as RemoteWebElement).id

        if (device.isAndroid) {
            driver.executeScript(
                "mobile: swipeGesture",
                mapOf(
                    "elementId" to elementId,
                    "direction" to direction.value,
                    "percent" to SWIPE_PERCENT
                )
            )
        } else {
            driver.executeScript(
                "mobile: swipe",
                mapOf(
                    "elementId" to elementId,
                    "direction" to direction.value
                )
            )
        }
    }

    // until() throws TimeoutException on failure, so null never comes back.
    /**
     * Taps text found on a screenshot by the Appium OCR plugin.
     * For what the accessibility tree does not show: text drawn on
     * a canvas, inside images, in games or custom-rendered views.
     * Needs OCR_ENABLED=true and `appium plugin install ocr`.
     */
    fun tapByOcrText(
        text: String,
        timeout: Duration = OCR_TIMEOUT
    ) {
        inOcrContext {
            findOcrLine(text, timeout).click()
        }
    }

    fun waitForOcrText(
        text: String,
        timeout: Duration = OCR_TIMEOUT
    ) {
        inOcrContext {
            findOcrLine(text, timeout)
        }
    }

    /**
     * In the OCR context the page source is recognized screen text:
     * `<lines><item>text</item>...</lines>`, and found items can be
     * tapped. Always switch back: native locators fail inside OCR.
     */
    private fun <T> inOcrContext(action: () -> T): T {
        val contexts = driver as SupportsContextSwitching

        check(OCR_CONTEXT in contexts.contextHandles) {
            "OCR context is not available. Set OCR_ENABLED=true " +
                    "and install the plugin: appium plugin install ocr"
        }

        contexts.context(OCR_CONTEXT)

        try {
            return action()
        } finally {
            contexts.context(NATIVE_CONTEXT)
        }
    }

    private fun findOcrLine(
        text: String,
        timeout: Duration
    ): WebElement {
        val locator = By.xpath(
            "//lines/item[contains(text(), ${xpathLiteral(text)})]"
        )

        // Each lookup recognizes a fresh screenshot (cache is off),
        // so polling waits for the text to appear.
        return checkNotNull(
            WebDriverWait(driver, timeout)
                .pollingEvery(OCR_POLL_INTERVAL)
                .ignoring(NoSuchElementException::class.java)
                .until { it.findElement(locator) }
        )
    }

    // XPath 1.0 has no escaping: a text with ' must be quoted with ".
    private fun xpathLiteral(text: String): String {
        return if ('\'' in text) "\"$text\"" else "'$text'"
    }

    private fun <T : Any> waitUntil(
        condition: ExpectedCondition<out T?>,
        timeout: Duration
    ): T {
        return checkNotNull(
            WebDriverWait(driver, timeout)
                .ignoring(StaleElementReferenceException::class.java)
                .until(condition)
        )
    }

    // ponytail: fixed 3 attempts, make it a parameter if a screen needs more
    private fun retryOnStale(action: () -> Unit) {
        repeat(STALE_ATTEMPTS - 1) {
            try {
                return action()
            } catch (_: StaleElementReferenceException) {
                // Element was re-rendered between lookup and action: retry.
            }
        }

        action()
    }

    enum class Direction(val value: String) {
        UP("up"),
        DOWN("down"),
        LEFT("left"),
        RIGHT("right")
    }

    private companion object {
        val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(15)

        val OCR_TIMEOUT: Duration = Duration.ofSeconds(10)
        val OCR_POLL_INTERVAL: Duration = Duration.ofMillis(500)
        const val OCR_CONTEXT = "OCR"
        const val NATIVE_CONTEXT = "NATIVE_APP"

        const val ANDROID_HINT = "hint"

        const val STALE_ATTEMPTS = 3
        const val SCROLL_PERCENT = 0.75
        const val SWIPE_PERCENT = 0.8

        val IOS_KEYBOARD_DISMISS_BUTTON: By = AppiumBy.iOSClassChain(
            "**/XCUIElementTypeKeyboard/**/XCUIElementTypeButton" +
                    "[`name IN {'Done', 'done', 'Return', 'return', 'Готово'}`]"
        )
    }
}
