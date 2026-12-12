package dev.nkarlens.ui

/**
 * Which of the two screens owns the single 56dp app bar.
 */
internal enum class AppMode { FULL, LENS }

/**
 * Pure view-state for the shared app bar. No Android imports so the rule is
 * testable on the JVM (same seam as [MainScreenCopy] / [LensMode]).
 */
internal data class AppBarPresentation(
    val mode: AppMode,
    val showLanguageSegments: Boolean,
    val showOverflow: Boolean,
)

/**
 * Maps [UiState.lensActive] to the app-bar presentation:
 * - FULL (list): RU/EN language segments visible, overflow menu visible.
 * - LENS: the same RU/EN segments and overflow menu stay visible so settings
 *   remain reachable without leaving the camera.
 */
internal object AppBarPresentationRules {
    fun of(lensActive: Boolean): AppBarPresentation =
        if (lensActive) {
            AppBarPresentation(
                mode = AppMode.LENS,
                showLanguageSegments = true,
                showOverflow = true,
            )
        } else {
            AppBarPresentation(
                mode = AppMode.FULL,
                showLanguageSegments = true,
                showOverflow = true,
            )
        }
}
