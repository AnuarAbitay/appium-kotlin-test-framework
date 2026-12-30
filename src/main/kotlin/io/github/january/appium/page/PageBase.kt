package io.github.january.appium.page

import io.appium.java_client.AppiumBy
import io.appium.java_client.AppiumDriver
import io.appium.java_client.HidesKeyboard
import io.appium.java_client.pagefactory.AppiumFieldDecorator
import io.github.january.appium.config.AppLanguage
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.Device
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.session.MobileSessionHolder
import io.qameta.allure.Allure
import org.openqa.selenium.By
import org.openqa.selenium.NoSuchElementException
import org.openqa.selenium.StaleElementReferenceException
import org.openqa.selenium.WebElement
import io.appium.java_client.support.PageFactory
import org.openqa.selenium.support.ui.ExpectedCondition
import org.openqa.selenium.support.ui.ExpectedConditions
import org.openqa.selenium.support.ui.WebDriverWait
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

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

    /** Language the app runs in, e.g. to pick a localized expected text. */
    protected val appLanguage: AppLanguage
        get() = MobileSessionHolder.get().appLanguage

    init {
        PageFactory.initElements(AppiumFieldDecorator(driver), this)
    }

    /** Runs [action] as a step named [name] in the Allure report. */
    protected fun <T> step(name: String, action: () -> T): T =
        Allure.step(name, Allure.ThrowableRunnable { action() })

    fun waitForVisible(
        locator: By,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitFor(
        ExpectedConditions.visibilityOfElementLocated(locator),
        timeout
    )

    fun waitForVisible(
        element: WebElement,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitFor(
        ExpectedConditions.visibilityOf(element),
        timeout
    )

    fun waitForInvisible(
        locator: By,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitFor(
            ExpectedConditions.invisibilityOfElementLocated(locator),
            timeout
        )
    }

    fun waitForInvisible(
        element: WebElement,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitFor(
            ExpectedConditions.invisibilityOf(element),
            timeout
        )
    }

    fun waitForClickable(
        locator: By,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitFor(
        ExpectedConditions.elementToBeClickable(locator),
        timeout
    )

    fun waitForClickable(
        element: WebElement,
        timeout: Duration = DEFAULT_TIMEOUT
    ): WebElement = waitFor(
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

    /** Waits until the text [element] shows is exactly [expected]. */
    fun waitForText(
        element: WebElement,
        expected: String,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitFor(
            ExpectedCondition { element.text == expected },
            timeout
        )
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
        // Not ExpectedConditions.attributeToBe: on an empty attribute it asks
        // for CSS, which a native app does not have, and the wait breaks.
        waitFor(
            ExpectedCondition { element.getAttribute(name).orEmpty() == expected },
            timeout
        )
    }

    fun waitForAttributeContains(
        element: WebElement,
        name: String,
        expected: String,
        timeout: Duration = DEFAULT_TIMEOUT
    ) {
        waitFor(
            ExpectedCondition { expected in element.getAttribute(name).orEmpty() },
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
        val value = when (device) {
            is AndroidDevice -> element.getAttribute("checked")
            is IOSDevice -> element.getAttribute("value")
        }

        return value == "1" || value.equals("true", ignoreCase = true)
    }

    /** Fails if the keyboard stays on screen, so the next click is not blamed. */
    fun hideKeyboard() {
        when (device) {
            // Appium fails only when the keyboard is shown and cannot be hidden.
            is AndroidDevice -> (driver as HidesKeyboard).hideKeyboard()

            is IOSDevice -> {
                if (driver.findElements(IOS_KEYBOARD).isEmpty()) {
                    return
                }

                // XCUITest often cannot hide the keyboard itself:
                // fall back to the keyboard's own dismiss button.
                if (runCatching { (driver as HidesKeyboard).hideKeyboard() }.isFailure) {
                    driver.findElements(IOS_KEYBOARD_DISMISS_BUTTON)
                        .firstOrNull()
                        ?.click()
                        ?: error("Cannot hide the iOS keyboard: no Done or Return button on it")
                }
            }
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
                // A row re-rendered since the lookup is stale: treat it as not visible.
                .firstOrNull {
                    try {
                        it.isDisplayed
                    } catch (_: StaleElementReferenceException) {
                        false
                    }
                }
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
        when (device) {
            is AndroidDevice -> {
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
            }

            is IOSDevice -> driver.executeScript(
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
        // The element itself, not its id: Selenium sends it as an element
        // reference, which both drivers accept as elementId. No cast needed,
        // so a page field (a proxy) works as well as a found element.
        when (device) {
            is AndroidDevice -> driver.executeScript(
                "mobile: swipeGesture",
                mapOf(
                    "elementId" to element,
                    "direction" to direction.value,
                    "percent" to SWIPE_PERCENT
                )
            )

            is IOSDevice -> driver.executeScript(
                "mobile: swipe",
                mapOf(
                    "elementId" to element,
                    "direction" to direction.value
                )
            )
        }
    }

    private fun <T : Any> waitFor(
        condition: ExpectedCondition<out T?>,
        timeout: Duration
    ): T {
        return checkNotNull(
            WebDriverWait(driver, timeout.toJavaDuration())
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
        val DEFAULT_TIMEOUT: Duration = 15.seconds

        const val ANDROID_HINT = "hint"

        const val STALE_ATTEMPTS = 3
        const val SCROLL_PERCENT = 0.75
        const val SWIPE_PERCENT = 0.8

        val IOS_KEYBOARD: By = AppiumBy.className("XCUIElementTypeKeyboard")

        val IOS_KEYBOARD_DISMISS_BUTTON: By = AppiumBy.iOSClassChain(
            "**/XCUIElementTypeKeyboard/**/XCUIElementTypeButton" +
                    "[`name IN {'Done', 'done', 'Return', 'return', 'Готово'}`]"
        )
    }
}
