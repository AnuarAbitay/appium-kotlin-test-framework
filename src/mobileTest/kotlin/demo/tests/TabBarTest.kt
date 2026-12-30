package demo.tests

import demo.pages.TabBar
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Tab bar")
class TabBarTest {

    // Lazy: JUnit creates this class before the session starts, and a page needs the session.
    // Every test gets its own instance of the class, so its own page too.
    private val tabs by lazy { TabBar() }

    @Test
    fun `switch stays on after a visit to another tab`() {
        val forms = tabs.openForms()
        forms.toggleSwitch()
        forms.waitForSwitchHint("Click to turn the switch OFF")

        tabs.openLogin()

        assertTrue(tabs.openForms().isSwitchOn())
    }

    @Test
    fun `login form works after a visit to another tab`() {
        tabs.openForms()

        val login = tabs.openLogin()
        login.logIn("not-an-email", "12345678")

        login.waitForError("Please enter a valid email address")
    }
}
