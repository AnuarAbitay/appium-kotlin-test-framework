package demo.pages

import io.appium.java_client.pagefactory.AndroidFindBy
import io.appium.java_client.pagefactory.iOSXCUITFindBy
import io.github.january.appium.page.PageBase
import org.openqa.selenium.WebElement

/**
 * The Forms tab. The app gives every element one test id for both platforms:
 * content-desc on Android, accessibility identifier on iOS.
 */
class FormsPage : PageBase() {

    @AndroidFindBy(accessibility = "text-input")
    @iOSXCUITFindBy(accessibility = "text-input")
    private lateinit var input: WebElement

    @AndroidFindBy(accessibility = "input-text-result")
    @iOSXCUITFindBy(accessibility = "input-text-result")
    private lateinit var typedText: WebElement

    @AndroidFindBy(accessibility = "switch")
    @iOSXCUITFindBy(accessibility = "switch")
    private lateinit var switch: WebElement

    @AndroidFindBy(accessibility = "switch-text")
    @iOSXCUITFindBy(accessibility = "switch-text")
    private lateinit var switchHint: WebElement

    fun typeText(text: String) {
        type(input, text)
    }

    /** The app repeats the typed text under the field. */
    fun waitForTypedText(expected: String) {
        waitForText(typedText, expected)
    }

    fun toggleSwitch() {
        click(switch)
    }

    fun isSwitchOn(): Boolean = isChecked(waitForVisible(switch))

    fun waitForSwitchHint(expected: String) {
        waitForText(switchHint, expected)
    }
}
