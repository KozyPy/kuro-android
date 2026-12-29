package com.kozy.kuro.util

import android.content.Context
import android.view.View
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.kozy.kuro.data.AnimeCard

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

/** Adds a Kuro-styled choice chip to this group and returns it. */
fun ChipGroup.addChoice(
    label: String,
    checked: Boolean = false,
    tagValue: Any? = null,
): Chip {
    val chip = Chip(context, null, com.google.android.material.R.attr.chipStyle)
    chip.id = View.generateViewId()
    chip.text = label
    chip.isCheckable = true
    chip.isChecked = checked
    chip.tag = tagValue
    addView(chip)
    return chip
}

/** Adds a non-checkable, tappable chip (used for genres and recent searches). */
fun ChipGroup.addAction(label: String, tagValue: Any? = null): Chip {
    val chip = Chip(context, null, com.google.android.material.R.attr.chipStyle)
    chip.id = View.generateViewId()
    chip.text = label
    chip.isCheckable = false
    chip.isClickable = true
    chip.tag = tagValue
    addView(chip)
    return chip
}

/** Adds even horizontal gutters between columns of a grid RecyclerView. */
fun androidx.recyclerview.widget.RecyclerView.gridSpacing(horizontalDp: Int) {
    val gap = context.dp(horizontalDp)
    addItemDecoration(object : androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
        override fun getItemOffsets(
            outRect: android.graphics.Rect,
            view: View,
            parent: androidx.recyclerview.widget.RecyclerView,
            state: androidx.recyclerview.widget.RecyclerView.State,
        ) {
            val position = parent.getChildAdapterPosition(view)
            if (position == androidx.recyclerview.widget.RecyclerView.NO_POSITION) return
            val span = (parent.layoutManager as? androidx.recyclerview.widget.GridLayoutManager)?.spanCount ?: 1
            val column = position % span
            outRect.left = if (column == 0) 0 else gap / 2
            outRect.right = if (column == span - 1) 0 else gap / 2
        }
    })
}

fun AnimeCard.toDetailIntent(context: Context): android.content.Intent =
    android.content.Intent(context, com.kozy.kuro.ui.detail.DetailActivity::class.java)
        .putExtra(com.kozy.kuro.ui.detail.DetailActivity.EXTRA_ID, id)
        .putExtra(com.kozy.kuro.ui.detail.DetailActivity.EXTRA_TITLE, title)
        .putExtra(com.kozy.kuro.ui.detail.DetailActivity.EXTRA_POSTER, image)
