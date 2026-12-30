package demo.pages

import io.appium.java_client.pagefactory.AndroidFindBy
import io.appium.java_client.pagefactory.iOSXCUITFindBy
import io.github.january.appium.page.PageBase
import org.openqa.selenium.WebElement

/** Bottom tab bar of the demo app: it is on every screen, the app opens on Home. */
class TabBar : PageBase() {

    @AndroidFindBy(accessibility = "Forms")
    @iOSXCUITFindBy(accessibility = "Forms")
    private lateinit var forms: WebElement

    @AndroidFindBy(accessibility = "Login")
    @iOSXCUITFindBy(accessibility = "Login")
    private lateinit var login: WebElement

    fun openFormsStep(): FormsPage = step("Open the Forms tab") {
        click(forms)

        FormsPage()
    }

    fun openLoginStep(): LoginPage = step("Open the Login tab") {
        click(login)

        LoginPage()
    }
}
