package com.kozy.kuro.util

import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.kozy.kuro.R

/** Tiny Glide wrapper with a dark placeholder so posters never flash white. */
object ImageLoader {
    fun load(view: ImageView, url: String?) {
        if (url.isNullOrBlank()) {
            view.setImageDrawable(null)
            return
        }
        Glide.with(view)
            .load(url)
            .placeholder(R.drawable.ph_banner)
            .error(R.drawable.ph_banner)
            .centerCrop()
            .transition(DrawableTransitionOptions.withCrossFade(160))
            .into(view)
    }
}
