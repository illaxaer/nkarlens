package dev.nkarlens.ui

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

class BlockAdapter(
    private val callbacks: Callbacks,
) : ListAdapter<TranslatedBlock, BlockAdapter.BlockViewHolder>(DiffCallback) {

    interface Callbacks {
        fun onSelect(id: Int)
        fun onToggle(id: Int)
        fun onEdit(block: TranslatedBlock)
        fun onCopy(block: TranslatedBlock)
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

        fun bind(block: TranslatedBlock) {
            val context = binding.root.context
            binding.blockTitle.text = context.getString(R.string.block_title_format, block.id + 1)
            binding.confidence.text = context.getString(R.string.confidence_format, block.confidence)
            binding.confidence.setTextColor(
                if (block.lowConfidence) {
                    0xFFB3261E.toInt()
                } else {
                    ContextCompat.getColor(context, R.color.nkarlens_muted)
                },
            )
            binding.translation.text = block.translation.ifBlank {
                context.getString(R.string.empty_translation)
            }

            binding.note.visibility = if (block.note.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.note.text = block.note

            val originalVisibility = if (block.isExpanded) View.VISIBLE else View.GONE
            binding.originalLabel.visibility = originalVisibility
            binding.original.visibility = originalVisibility
            binding.original.text = block.originalText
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
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TranslatedBlock>() {
        override fun areItemsTheSame(oldItem: TranslatedBlock, newItem: TranslatedBlock): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: TranslatedBlock, newItem: TranslatedBlock): Boolean =
            oldItem == newItem
    }
}
