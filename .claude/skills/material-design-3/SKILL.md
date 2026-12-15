---
name: material-design-3
description: Material Design 3 (M3) guidelines, theming principles, and component selection rules. Use this skill when designing or implementing UI, choosing which Compose Material 3 components to use, or applying color, typography, and elevation tokens.
---

# Material Design 3 (M3) Guidelines & Component Selection

This skill dictates how to apply Material Design 3 principles, theming, and components in Android and Jetpack Compose applications. Always use the `androidx.compose.material3.*` package.

## 1. Theming & Tokens

### Color Roles
M3 relies on a dynamic, tonal color system. Never hardcode colors; always use `MaterialTheme.colorScheme`.
*   **Primary**: For the most prominent components (e.g., FABs, primary buttons, active states).
*   **Secondary**: For less prominent components (e.g., filter chips, tonal buttons).
*   **Tertiary**: For contrasting accents that balance primary and secondary colors.
*   **Error**: For destructive actions or error states.
*   **Surface Containers**: Use the modern M3 surface roles for containment areas (Cards, Sheets, Dialogs):
    *   `surface`: Default background.
    *   `surfaceContainerLowest` to `surfaceContainerHighest`: Determines visual hierarchy. Higher containers have more emphasis (usually slightly lighter in dark mode, darker in light mode).
*   **On-[Color]**: Always use the corresponding `on[Color]` for text and icons placed on top of a color (e.g., `onPrimary` on top of `primary`).

### Typography
Always map text to the `MaterialTheme.typography` scale:
*   **Display** (L/M/S): Largest text on the screen, short prominent text.
*   **Headline** (L/M/S): Short, high-emphasis text on smaller screens.
*   **Title** (L/M/S): Medium-emphasis text, medium length (e.g., app bar titles, dialog titles).
*   **Body** (L/M/S): Long passages of text, main content.
*   **Label** (L/M/S): Small, utilitarian text (e.g., button text, overlines, captions).

### Elevation
M3 uses both **Shadow Elevation** and **Tonal Elevation**.
*   **Tonal Elevation**: Shifts the background color of a surface towards the primary color. Used heavily in M3 for components like Navigation Bars, App Bars, and standard Cards.
*   **Shadow Elevation**: Adds a traditional drop shadow. Use sparingly, primarily for components that float above the UI (like FABs, Dialogs, or sticky headers).

---

## 2. Component Selection Guide

When deciding *which* component to use, follow these rules:

### Buttons & Actions
*   **Floating Action Button (FAB)**: Use for the *single most important* action on a screen (e.g., "Compose Email").
*   **Extended FAB**: Use for the primary action when it benefits from a text label. Often collapses to a standard FAB on scroll.
*   **Filled Button**: Use for high-emphasis actions (e.g., "Save", "Confirm"). Max one per screen layout section.
*   **Filled Tonal Button**: Use for medium-to-high emphasis actions. Good alternative to Filled buttons when a lighter visual weight is needed.
*   **Outlined Button**: Use for medium-emphasis actions (e.g., "Cancel", "Secondary Step").
*   **Text Button**: Use for low-emphasis actions (e.g., "Learn More", dialog actions).
*   **Icon Button**: Use for supplementary actions, often inside App Bars, List Items, or Cards.

### Navigation
*   **Navigation Bar** (Bottom Navigation): Use on mobile (compact widths) for 3-5 top-level destinations.
*   **Navigation Rail**: Use on tablets, foldables, and landscape phones (medium/expanded widths) for 3-7 top-level destinations.
*   **Navigation Drawer**: Use when you have 5+ top-level destinations, or on desktop/expanded window sizes as a permanent fixture.
*   *Note*: Always implement adaptive navigation that switches between these based on Window Size Classes.

### Containment (Cards & Sheets)
*   **Elevated Card**: Uses tonal/shadow elevation. Best for standard grouped content that needs to stand out from the background.
*   **Filled Card**: Uses `surfaceVariant` or container colors. Best for flat UI designs where boundaries are defined by color rather than shadow.
*   **Outlined Card**: Uses a stroke/outline. Best when you want clear boundaries without adding visual weight or elevation.
*   **Bottom Sheets**: Use for supplemental content, menus, or flows that require user interaction without leaving the current context.

### Selection & Input
*   **Switch**: Use for instant on/off toggles that take effect immediately.
*   **Checkbox**: Use for selecting multiple options from a list.
*   **Radio Button**: Use for selecting exactly one option from a list.
*   **Text Field (Filled)**: Use as the default input. Provides a strong visual container.
*   **Text Field (Outlined)**: Use when inputs appear in dense UI (like a long form) to reduce visual heaviness.

### Chips
*   **Assist Chip**: Triggers an action related to the primary content (e.g., "Add to calendar").
*   **Filter Chip**: Filters content in a collection (e.g., selecting categories).
*   **Input Chip**: Represents a discrete piece of information entered by the user (e.g., tags, email contacts).
*   **Suggestion Chip**: Provides dynamically generated suggestions for user input.

### App Bars
*   **Center-Aligned Top App Bar**: Use for main screens without complex navigation hierarchy.
*   **Small Top App Bar**: Default for standard screens with a back button and a few actions.
*   **Medium / Large Top App Bar**: Use when the page title is highly important. Should collapse to a Small Top App Bar upon vertical scrolling.

### Communication & Feedback
*   **Snackbar**: Brief, temporary feedback about an operation. Should not interrupt the user.
*   **Basic Dialog**: Interrupts the user with urgent information, decisions, or errors. Always provide a clear dismiss/cancel action.
*   **Full-Screen Dialog**: Best for complex tasks or forms that require the user's full attention but aren't permanent screens.

---

## 3. Implementation Directives for the Agent
1.  **Imports**: Only use `androidx.compose.material3.*`. Do not mix with `androidx.compose.material.*` (M2).
2.  **Scaffolding**: Always wrap screens in a `Scaffold` to properly place TopAppBars, FABs, and Navigation.
3.  **Hardcoded Values**: REJECT hardcoded dp values for paddings if standard M3 tokens can be used. REJECT hardcoded colors (e.g., `Color.Red`); use `MaterialTheme.colorScheme.error`.
4.  **Icons**: Prefer `androidx.compose.material.icons` or downloaded Material Symbols.
