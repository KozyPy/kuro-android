package com.kozy.kuro.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.kozy.kuro.R
import com.kozy.kuro.data.HeroSlide
import com.kozy.kuro.util.Format
import com.kozy.kuro.util.ImageLoader

/** Full-bleed hero card for the home ViewPager2. */
class HeroAdapter(
    private val slides: List<HeroSlide>,
    private val onPlay: (HeroSlide) -> Unit,
    private val onDetails: (HeroSlide) -> Unit,
) : RecyclerView.Adapter<HeroAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.hero_image)
        val type: TextView = view.findViewById(R.id.hero_type)
        val score: TextView = view.findViewById(R.id.hero_score)
        val eps: TextView = view.findViewById(R.id.hero_eps)
        val title: TextView = view.findViewById(R.id.hero_title)
        val genres: TextView = view.findViewById(R.id.hero_genres)
        val desc: TextView = view.findViewById(R.id.hero_desc)
        val play: View = view.findViewById(R.id.hero_play)
        val details: View = view.findViewById(R.id.hero_details)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_hero, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = slides.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val slide = slides[position]
        ImageLoader.load(holder.image, slide.mobileBanner?.takeIf { it.isNotBlank() } ?: slide.banner)

        val type = slide.type.orEmpty().let { if (it.isBlank()) "" else it.uppercase() }
        holder.type.visibility = if (type.isEmpty()) View.GONE else View.VISIBLE
        holder.type.text = type

        val score = Format.score(slide.score)
        holder.score.visibility = if (score.isEmpty()) View.GONE else View.VISIBLE
        holder.score.text = "★ $score"

        val eps = slide.episodes ?: 0
        holder.eps.visibility = if (eps > 0) View.VISIBLE else View.GONE
        holder.eps.text = if (eps == 1) "MOVIE" else "$eps EPS"

        holder.title.text = slide.title
        holder.genres.text = slide.genres.take(3).joinToString("  ·  ")
        holder.genres.visibility = if (slide.genres.isEmpty()) View.GONE else View.VISIBLE
        holder.desc.text = slide.description
        holder.desc.visibility = if (slide.description.isBlank()) View.GONE else View.VISIBLE

        holder.play.setOnClickListener { onPlay(slide) }
        holder.details.setOnClickListener { onDetails(slide) }
        holder.itemView.setOnClickListener { onDetails(slide) }
    }
}
