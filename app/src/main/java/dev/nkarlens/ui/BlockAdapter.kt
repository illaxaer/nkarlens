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
import dev.nkarlens.domain.TranslatedBlock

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
        fun onEdit(block: TranslatedBlock)
        fun onCopy(block: TranslatedBlock)
        fun onAccurate(block: TranslatedBlock)
    }

    // v1.4: ids currently being retranslated after an edit commit — their cards
    // show «переводится…» instead of the (still empty) translation text.
    var translatingIds: Set<Int> = emptySet()

    // The button state depends on this id, not on block contents; force a rebind
    // when it changes so DiffUtil cannot leave a stale enabled/disabled button.
    var accurateBlockId: Int? = null
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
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
            binding.blockTitle.text = context.getString(R.string.block_title_format, item.number)
            binding.confidence.text = context.getString(R.string.confidence_format, block.confidence)
            binding.confidence.setTextColor(
                if (block.lowConfidence) {
                    0xFFB3261E.toInt()
                } else {
                    ContextCompat.getColor(context, R.color.nkarlens_muted)
                },
            )
            val translating = block.id in translatingIds
            binding.translation.text = if (translating && block.translation.isBlank()) {
                context.getString(R.string.block_translating)
            } else {
                block.translation.ifBlank {
                    context.getString(R.string.empty_translation)
                }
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

            binding.note.visibility = if (block.note.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.note.text = block.note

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

            binding.cardRoot.setBackgroundResource(
                if (block.isSelected) R.drawable.bg_card_selected else R.drawable.bg_card,
            )
            binding.cardRoot.setOnClickListener { callbacks.onSelect(block.id) }
            binding.toggleOriginal.setOnClickListener { callbacks.onToggle(block.id) }
            binding.editBlock.setOnClickListener { callbacks.onEdit(block) }
            binding.copyBlock.setOnClickListener { callbacks.onCopy(block) }

            when (accurateButtonState(block, translatingIds, accurateBlockId)) {
                AccurateButtonState.HIDDEN -> binding.accurateBlock.visibility = View.GONE
                AccurateButtonState.DISABLED -> {
                    binding.accurateBlock.visibility = View.VISIBLE
                    binding.accurateBlock.isEnabled = false
                    binding.accurateBlock.text = context.getString(R.string.block_translating)
                }
                AccurateButtonState.ENABLED -> {
                    binding.accurateBlock.visibility = View.VISIBLE
                    binding.accurateBlock.isEnabled = true
                    binding.accurateBlock.text = context.getString(R.string.accurate_translate)
                }
            }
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
