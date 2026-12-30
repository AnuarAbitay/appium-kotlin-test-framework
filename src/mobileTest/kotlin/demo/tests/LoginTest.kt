package demo.tests

import demo.pages.TabBar
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@DisplayName("Login tab")
class LoginTest {

    // Every row is a test of its own: a fresh session with a clean app.
    @ParameterizedTest
    @CsvSource(
        "not-an-email,     12345678, Please enter a valid email address",
        "user@example.com, 1234,     Please enter at least 8 characters"
    )
    fun `wrong input is reported under its field`(email: String, password: String, error: String) {
        val login = TabBar().openLoginStep()

        login.logInStep(email, password)

        login.waitForErrorStep(error)
    }
}
