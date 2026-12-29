package demo.pages

import io.appium.java_client.AppiumBy
import io.appium.java_client.pagefactory.AndroidFindBy
import io.appium.java_client.pagefactory.iOSXCUITFindBy
import io.github.january.appium.device.data.AndroidDevice
import io.github.january.appium.device.data.IOSDevice
import io.github.january.appium.page.PageBase
import org.openqa.selenium.By
import org.openqa.selenium.WebElement

/** The Login tab. */
class LoginPage : PageBase() {

    @AndroidFindBy(accessibility = "input-email")
    @iOSXCUITFindBy(accessibility = "input-email")
    private lateinit var email: WebElement

    @AndroidFindBy(accessibility = "input-password")
    @iOSXCUITFindBy(accessibility = "input-password")
    private lateinit var password: WebElement

    @AndroidFindBy(accessibility = "button-LOGIN")
    @iOSXCUITFindBy(accessibility = "button-LOGIN")
    private lateinit var logInButton: WebElement

    fun logIn(user: String, secret: String) {
        type(email, user)
        type(password, secret)
        hideKeyboard()
        click(logInButton)
    }

    /** A validation message under a field. It has no test id: found by its text. */
    fun waitForError(message: String) {
        waitForVisible(text(message))
    }

    private fun text(value: String): By = when (device) {
        is AndroidDevice -> By.xpath("//*[@text=\"$value\"]")
        is IOSDevice -> AppiumBy.accessibilityId(value)
    }
}
