package dev.nkarlens.domain

/**
 * Monotonic startup progress for a live Lens session.
 *
 * The stage exists only before the first overlay blocks appear; once blocks
 * arrive the overlay itself is the feedback.
 */
enum class LensStage {
    STARTING,
    SEARCHING,
    TEXT_FOUND,
    ARMENIAN_FOUND,
}
