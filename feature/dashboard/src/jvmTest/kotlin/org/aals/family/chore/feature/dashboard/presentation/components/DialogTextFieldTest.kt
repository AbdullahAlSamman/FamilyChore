package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import assertk.assertThat
import assertk.assertions.containsExactly
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class DialogTextFieldTest {

    private val sent = mutableListOf<String>()

    private fun ComposeUiTest.type(text: String) = text.forEach { onNode(hasSetTextAction()).performTextInput("$it") }

    @Test
    fun `typed letters stay while the view model's text has not come back`() = runComposeUiTest {
        setContent { DialogTextField(value = "", onValueChange = { sent += it }, label = { Text("Name") }) }

        type("Tea")

        onNode(hasSetTextAction()).assertTextContains("Tea")
        assertThat(sent).containsExactly("T", "Te", "Tea")
    }

    @Test
    fun `a new reset key shows the new value`() = runComposeUiTest {
        var value by mutableStateOf("Cinema")
        var stored by mutableStateOf(1)
        setContent { DialogTextField(value = value, onValueChange = {}, label = { Text("Name") }, resetKey = stored) }
        type("s")

        value = "Big cinema"
        stored = 2

        onNode(hasSetTextAction()).assertTextContains("Big cinema")
    }

    @Test
    fun `text over the maximum length is not taken`() = runComposeUiTest {
        setContent { DialogTextField(value = "", onValueChange = { sent += it }, label = { Text("PIN") }, maxLength = 2) }

        type("123")

        onNode(hasSetTextAction()).assertTextContains("12")
        assertThat(sent).containsExactly("1", "12")
    }
}
