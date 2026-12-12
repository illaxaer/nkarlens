package dev.nkarlens.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import dev.nkarlens.R
import dev.nkarlens.databinding.ItemBlockBinding
import dev.nkarlens.domain.BlockStrategy
import dev.nkarlens.domain.TranslatedBlock
import dev.nkarlens.text.TransliterationTarget

/**
 * Final review I2: позиционный номер едет В элементе списка — DiffUtil
 * видит смену номера (contents differ) и перерисовывает карточку после
 * вставок/удалений выше, а нетронутый блок с тем же экземпляром и тем же
 * номером не перебиндовывается и не «мигает».
 */
data class NumberedBlock(val number: Int, val block: TranslatedBlock)

class BlockAdapter(
    private val callbacks: Callbacks,
    private val showCorrectedOriginal: () -> Boolean = { false },
) : ListAdapter<NumberedBlock, BlockAdapter.BlockViewHolder>(DiffCallback) {

    interface Callbacks {
        fun onSelect(id: Int)
        fun onToggle(id: Int)
        fun onAccurate(block: TranslatedBlock)
        fun onSpeak(block: TranslatedBlock)
        fun onMore(block: TranslatedBlock, anchor: View)
        fun onRetry(block: TranslatedBlock)
    }

    // v1.4: ids currently being retranslated after an edit commit — their cards
    // show «переводится…» instead of the (still empty) translation text.
    var translatingIds: Set<Int> = emptySet()
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    // The button state depends on this id, not on block contents; force a rebind
    // when it changes so DiffUtil cannot leave a stale enabled/disabled button.
    var accurateBlockId: Int? = null
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    // The speaking state depends on this id, not on block contents, so only the
    // two affected cards need a rebind when speech moves between blocks.
    private var speakingBlockId: Int? = null

    // Cards toggled to show the readable transliteration instead of translation.
    var transliteratedIds: Set<Int> = emptySet()
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    // Target script chosen by the RU/EN selector: RU uses Cyrillic, EN uses
    // readable Latin without diacritics.
    var translationTarget: TransliterationTarget = TransliterationTarget.LATIN_READABLE
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    fun setSpeakingBlock(id: Int?) {
        if (speakingBlockId == id) return
        val previous = speakingBlockId
        speakingBlockId = id
        notifyBlockChanged(previous)
        notifyBlockChanged(id)
    }

    private fun notifyBlockChanged(id: Int?) {
        if (id == null) return
        val position = currentList.indexOfFirst { it.block.id == id }
        if (position >= 0) notifyItemChanged(position)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BlockViewHolder {
        val binding = ItemBlockBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return BlockViewHolder(binding)
    }

    override fun onBindViewHolder(holder: BlockViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class BlockViewHolder(
        private val binding: ItemBlockBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: NumberedBlock) {
            val block = item.block
            val context = binding.root.context
            binding.blockNumber.text = item.number.toString()

            val badge = ConfidenceBadge.text(block.confidence)
            if (badge == null) {
                binding.confidencePill.visibility = View.GONE
                binding.confidencePill.contentDescription = null
            } else {
                binding.confidencePill.visibility = View.VISIBLE
                binding.confidencePill.text = badge
                binding.confidencePill.contentDescription = context.getString(
                    R.string.low_confidence_badge_desc,
                    block.confidence,
                )
            }

            val translating = block.id in translatingIds
            binding.translation.text = when {
                translating && block.translation.isBlank() ->
                    context.getString(R.string.block_translating)
                block.translation.isBlank() ->
                    context.getString(R.string.empty_translation)
                else -> blockDisplayText(
                    block,
                    transliterated = block.id in transliteratedIds,
                    target = translationTarget,
                )
            }
            // v1.4 device battery: статус в курсиве и приглушённом цвете,
            // чтобы он не читался как готовый перевод.
            binding.translation.setTypeface(
                null,
                if (translating) Typeface.ITALIC else Typeface.NORMAL,
            )
            binding.translation.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (translating) R.color.nkarlens_muted else R.color.nkarlens_text,
                ),
            )

            binding.correctionBadge.visibility =
                if (block.correctionCount > 0) View.VISIBLE else View.GONE

            val localizedNote = BlockNoteText.resId(block.note)
                ?.let(context::getString)
                ?: block.note
            binding.note.visibility = if (localizedNote.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.note.text = localizedNote

            val originalVisibility = if (block.isExpanded) View.VISIBLE else View.GONE
            val corrected = block.correctedText
            val showingCorrected = block.isExpanded && showCorrectedOriginal() && corrected != null
            binding.originalLabel.visibility = originalVisibility
            binding.original.visibility = originalVisibility
            binding.originalLabel.text = context.getString(
                if (showingCorrected) R.string.corrected_original else R.string.original,
            )
            binding.original.text = if (showingCorrected) corrected else block.originalText
            binding.toggleOriginal.text = context.getString(
                if (block.isExpanded) R.string.hide_original else R.string.original,
            )

            binding.blockRetry.visibility =
                if (block.strategy == BlockStrategy.NO_TRANSLATION) View.VISIBLE else View.GONE
            binding.blockRetry.setOnClickListener { callbacks.onRetry(block) }

            val speaking = block.id == speakingBlockId
            binding.speakBlock.setImageResource(
                if (speaking) R.drawable.ic_stop else R.drawable.ic_speaker,
            )
            binding.speakBlock.contentDescription = context.getString(
                if (speaking) R.string.stop_speaking_desc else R.string.speak_block_desc,
            )
            binding.speakBlock.setOnClickListener { callbacks.onSpeak(block) }
            binding.moreBlock.setOnClickListener { callbacks.onMore(block, binding.moreBlock) }

            binding.cardRoot.setBackgroundResource(
                if (block.isSelected) R.drawable.bg_card_selected else R.drawable.bg_card,
            )
            binding.cardRoot.setOnClickListener { callbacks.onSelect(block.id) }
            binding.toggleOriginal.setOnClickListener { callbacks.onToggle(block.id) }

            val accurateState = accurateButtonState(block, translatingIds, accurateBlockId)
            binding.accurateBlock.visibility =
                if (accurateState == AccurateButtonState.HIDDEN) View.GONE else View.VISIBLE
            binding.accurateBlock.isEnabled = accurateState == AccurateButtonState.ENABLED
            binding.accurateBlock.text = context.getString(
                if (translating) R.string.block_translating else R.string.accurate_translate,
            )
            binding.accurateBlock.setOnClickListener { callbacks.onAccurate(block) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<NumberedBlock>() {
        override fun areItemsTheSame(oldItem: NumberedBlock, newItem: NumberedBlock): Boolean =
            oldItem.block.id == newItem.block.id

        override fun areContentsTheSame(oldItem: NumberedBlock, newItem: NumberedBlock): Boolean =
            oldItem == newItem
    }
}
