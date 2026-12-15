---
name: android-validation
description: Validation SSOT pattern for Android/KMP - Domain validators, DataError.Validation, ValidationMappers to UiText, and Compose UI singleLine enforcement. Use this skill whenever adding a new text input field, creating a new form, writing a validator, or handling user input errors. Trigger on phrases like "add validation", "validate input", "text field error", "ValidationMappers", or "form validation".
---

# Android & KMP Validation SSOT Pattern

This project enforces a strict, multi-layered Single Source of Truth (SSOT) validation architecture. All validation logic must reside in the `core:domain` module so it can be shared across Android, Desktop, and Server.

When adding or modifying validated fields, follow this exact workflow:

## 1. Domain Layer (The Validator)
Write validation logic in `core/src/commonMain/kotlin/.../domain/validation`.
*   Validators should be standard Kotlin `object`s or classes.
*   Functions must return `Result<Unit, DataError.Validation>`.
*   **Multi-language Support (CRITICAL):** Never use `[a-zA-Z]` for name validation. Always use Unicode categories like `\\p{L}` (letters) and `\\p{N}` (numbers) to ensure languages like Arabic are supported.

```kotlin
object ExampleValidator {
    fun validateName(name: String): Result<Unit, DataError.Validation> {
        if (name.isBlank()) return Result.Error(DataError.Validation.NAME_EMPTY)
        if (name.length > 80) return Result.Error(DataError.Validation.NAME_TOO_LONG)
        // Correct way to match letters, spaces, and hyphens across all languages
        val nameRegex = "^[\\p{L} \\-]+\$".toRegex()
        if (!name.matches(nameRegex)) return Result.Error(DataError.Validation.INVALID_NAME_FORMAT)
        return Result.Success(Unit)
    }
}
```

## 2. Error Types
Define specific validation errors in `DataError.Validation` (usually an enum or sealed interface in `core`).
```kotlin
enum class Validation : DataError {
    NAME_EMPTY,
    NAME_TOO_LONG,
    INVALID_NAME_FORMAT
}
```

## 3. Presentation Layer (Validation Mappers)
Errors must be translated to UI strings via `UiText` in `core/.../presentation/ValidationMappers.kt`.
```kotlin
fun DataError.Validation.asUiText(): UiText {
    return when (this) {
        DataError.Validation.NAME_EMPTY -> UiText.StringResource(Res.string.error_name_empty)
        // ...
    }
}
```

## 4. String Resources (Localization)
You must define the string resource in **both** English and Arabic:
*   `core/src/commonMain/composeResources/values/strings.xml`
*   `core/src/commonMain/composeResources/values-ar/strings.xml`

## 5. UI Layer (Jetpack Compose)
When implementing text inputs in Compose:
*   Pass the error down from the ViewModel state.
*   Wire `isError` and `supportingText` to display the `UiText` error message.
*   **CRITICAL UI RULE:** All `OutlinedTextField` and `TextField` components must explicitly set `singleLine = true` unless specifically designed for multiline input (like a description box).

```kotlin
OutlinedTextField(
    value = state.name,
    onValueChange = { onAction(MyAction.OnNameChanged(it)) },
    singleLine = true, // REQUIRED
    isError = state.nameError != null,
    supportingText = {
        state.nameError?.let { error ->
            Text(text = error.asString())
        }
    }
)
```

## 6. Server Layer (Ktor)
Because the `core` module is shared, backend endpoints in the `:server` module must consume the exact same validator objects to validate incoming requests, ensuring perfect client-server parity.
