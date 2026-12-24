package org.aals.family.chore.core.presentation

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

sealed interface UiText {
    data class DynamicString(val value: String) : UiText
    class StringResource(
        val id: org.jetbrains.compose.resources.StringResource,
        val args: Array<Any> = emptyArray()
    ) : UiText

    class PluralStringResource(
        val id: org.jetbrains.compose.resources.PluralStringResource,
        val quantity: Int,
        val args: Array<Any> = emptyArray()
    ) : UiText

    @Composable
    fun asString(): String {
        return when (this) {
            is DynamicString -> value
            is StringResource -> stringResource(id, *args.resolved())
            is PluralStringResource -> pluralStringResource(id, quantity, *args.resolved())
        }
    }
}

/** An argument may be a [UiText] itself, e.g. a translated name inside a sentence. */
@Composable
private fun Array<Any>.resolved(): Array<Any> = map { if (it is UiText) it.asString() else it }.toTypedArray()
