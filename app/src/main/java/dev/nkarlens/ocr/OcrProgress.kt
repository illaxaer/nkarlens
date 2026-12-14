package dev.nkarlens.ocr

/** Progress events emitted while [OcrEngine] runs a recognition pass. */
sealed interface OcrProgress {
    /** Detection finished with [boxes] merged boxes after [detMs] milliseconds. */
    data class Detected(val boxes: Int, val detMs: Long) : OcrProgress

    /** A line was recognized with [text]; emitted once per non-empty line. */
    data class LineRecognized(val text: String) : OcrProgress
}
