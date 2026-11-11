package dev.nkarlens.domain

import android.graphics.Bitmap

data class UiState(
    val image: Bitmap? = null,
    val blocks: List<TranslatedBlock> = emptyList(),
    val language: Language = Language.RU,
    val status: String = "",
    val busy: Boolean = false,
    val lowConfidence: Boolean = false,
    val translationAvailable: Boolean = true,
    val ocrEngine: String? = null,
    val ocrMs: Long = 0,
    val translateMs: Long = 0,
    val error: String? = null,
)
