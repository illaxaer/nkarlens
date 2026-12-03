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
    val showLensLanguage: Boolean,
    val showOverflow: Boolean,
)

/**
 * Maps [UiState.lensActive] to the app-bar presentation:
 * - FULL (list): RU/EN language segments visible, lens-language pill hidden,
 *   overflow menu visible.
 * - LENS: language segments hidden, lens-language pill visible, overflow hidden.
 */
internal object AppBarPresentationRules {
    fun of(lensActive: Boolean): AppBarPresentation =
        if (lensActive) {
            AppBarPresentation(
                mode = AppMode.LENS,
                showLanguageSegments = false,
                showLensLanguage = true,
                showOverflow = false,
            )
        } else {
            AppBarPresentation(
                mode = AppMode.FULL,
                showLanguageSegments = true,
                showLensLanguage = false,
                showOverflow = true,
            )
        }
}
