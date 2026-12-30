package demo.tests

import demo.pages.TabBar
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Forms tab")
class FormsTest {

    @Test
    fun `typed text is shown under the field`() {
        val forms = TabBar().openFormsStep()

        forms.typeTextStep("Mobile tests")

        forms.waitForTypedTextStep("Mobile tests")
    }

    @Test
    fun `switch turns on`() {
        val forms = TabBar().openFormsStep()
        assertFalse(forms.isSwitchOnStep())

        forms.toggleSwitchStep()

        forms.waitForSwitchHintStep("Click to turn the switch OFF")
        assertTrue(forms.isSwitchOnStep())
    }
}
