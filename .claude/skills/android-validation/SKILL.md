---
name: android-validation
description: Validation SSOT pattern for FamilyChore (Android/KMP + Ktor server) - domain validators that return a nullable typed error, ValidationMappers to UiText, form wiring, and the same checks on the server. Use this skill whenever adding a new text input field, creating a new form, writing a validator, or handling user input errors. Trigger on phrases like "add validation", "validate input", "validator", "text field error", "validation error", "ValidationMappers", or "form validation".
---

# Android & KMP Validation SSOT Pattern

Validation rules live once, in `core:domain/validation`, and are shared by the apps and the server. The table in `CLAUDE.md` "Validation" lists the rule of every field.

`RewardValidator` is a complete example to copy from; the snippets below are shortened from it and its form and route.

## Checklist for a new field
1. Row in the `CLAUDE.md` validation table.
2. Validator and error type in `core:domain/validation`, with unit tests.
3. `toUiText()` mapper and its strings in English and Arabic.
4. Check in the ViewModel on every change **and** on submit.
5. The same validator on the server.

## 1. Validator
Location: `core/src/commonMain/kotlin/org/aals/family/chore/core/domain/validation`.
*   A validator is an `object` with one function per field.
*   A function returns a **nullable error: `null` means valid**. Do not return `Result` or `EmptyResult`, and do not throw.
*   Limits are named constants, so the server and the tests can use them.
*   A number field gets an overload for the text as typed, next to the `Int` one.
*   A single-value validator can implement `Validator<T, E : Error>` (`fun validate(input: T): E?`), as `IdValidator` does.

```kotlin
object RewardValidator {
    const val TITLE_MAX_LENGTH = 80

    fun validateTitle(title: String): RewardValidationError.TitleError? {
        val trimmed = title.trim()
        return when {
            trimmed.isEmpty() -> RewardValidationError.TitleError.EMPTY
            trimmed.length > TITLE_MAX_LENGTH -> RewardValidationError.TitleError.TOO_LONG
            !trimmed.all { it.isLetterOrMark() || it.isDigit() || it.isWhitespace() } -> RewardValidationError.TitleError.INVALID_CHARACTERS
            trimmed.none { it.isLetter() } -> RewardValidationError.TitleError.INVALID_CHARACTERS
            else -> null
        }
    }
}
```

**All languages (CRITICAL):** check letters with `isLetterOrMark()` (`Letters.kt`). Never use `[a-zA-Z]`, and not `\p{L}` or `isLetter()` alone either: Arabic vowel marks are separate characters that both refuse. `isLetter()` is right only for "at least one letter".

## 2. Error type
One `sealed interface` per validator, in the validator's file, inheriting `core.domain.util.Error`, with one enum per field. Validation errors are not part of `DataError`.

```kotlin
sealed interface RewardValidationError : Error {
    enum class TitleError : RewardValidationError { EMPTY, TOO_LONG, INVALID_CHARACTERS }
    enum class DescriptionError : RewardValidationError { TOO_LONG }
}
```

## 3. Mapper to UiText
One `toUiText()` per field enum in `core/.../core/presentation/ValidationMappers.kt`, with a `when` over all values and no `else`.

```kotlin
fun RewardValidationError.TitleError.toUiText(): UiText {
    return when (this) {
        RewardValidationError.TitleError.EMPTY -> UiText.StringResource(Res.string.reward_title_empty_error)
        RewardValidationError.TitleError.TOO_LONG -> UiText.StringResource(Res.string.reward_title_too_long_error)
        RewardValidationError.TitleError.INVALID_CHARACTERS -> UiText.StringResource(Res.string.reward_title_invalid_error)
    }
}
```

A missing mapper still compiles: the call falls back to `Error.toUiText()`, which shows the generic `error_unknown`.

## 4. Strings
Add each string in **both** languages:
*   `core/src/commonMain/composeResources/values/strings.xml`
*   `core/src/commonMain/composeResources/values-ar/strings.xml`

## 5. ViewModel and form
The state holds one `UiText?` per field. Set it on every change, and check all fields again on submit, because an untouched field has no error yet.

```kotlin
// On change
it.copy(title = action.title, titleError = RewardValidator.validateTitle(action.title)?.toUiText())

// On submit: check every field, stop if one has an error, and save the trimmed values
val form = open.copy(
    titleError = RewardValidator.validateTitle(open.title)?.toUiText(),
    descriptionError = RewardValidator.validateDescription(open.description)?.toUiText()
)
```

**CRITICAL UI RULE:** every `OutlinedTextField` and `TextField` (and wrappers such as `DialogTextField`) sets `singleLine = true`, unless it is meant for several lines, like a description.

```kotlin
OutlinedTextField(
    value = form.title,
    onValueChange = { onAction(RewardAction.OnTitleChange(it)) },
    singleLine = true, // REQUIRED
    isError = form.titleError != null,
    supportingText = { form.titleError?.let { Text(it.asString()) } }
)
```

## 6. Server
Routes call the same validators and collect one error per field, so the answer names every wrong field. A failure is logged and answered with 400 and an `ErrorResponse`.

```kotlin
private fun validateReward(values: RewardValuesDto): List<ValidationErrorDto> = listOfNotNull(
    RewardValidator.validateTitle(values.title)?.let { ValidationErrorDto("title", it.name, "Invalid title") },
    RewardValidator.validateDescription(values.description)?.let { ValidationErrorDto("description", it.name, "Invalid description") }
)

// In the route, before anything is stored
val errors = validateIdFields(mapOf("id" to request.id)) + validateReward(request.values)
if (errors.isNotEmpty()) return@post call.respondInvalid(familyId, errors)

// Logs the field and error code, never the value
private suspend fun ApplicationCall.respondInvalid(familyId: String, errors: List<ValidationErrorDto>) {
    Logger.w { "Rejected reward data for family $familyId: ${errors.joinToString { "${it.field}=${it.errorCode}" }}" }
    respond(HttpStatusCode.BadRequest, ErrorResponse("Validation failed", validationErrors = errors))
}
```

In the client, `SafeCall` turns this 400 into `DataError.Network.VALIDATION_ERROR`.

## 7. Tests
Add cases to `core/src/commonTest/.../core/domain/validation/<Name>ValidatorTest.kt`: a valid value (`isNull()`), each error, the limits, and Arabic text with vowel marks for letter fields.
