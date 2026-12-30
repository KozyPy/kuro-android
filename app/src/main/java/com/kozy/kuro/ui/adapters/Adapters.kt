package com.kozy.kuro.ui.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.kozy.kuro.R
import com.kozy.kuro.data.AnimeCard
import com.kozy.kuro.data.AudioMode
import com.kozy.kuro.data.Character
import com.kozy.kuro.data.Episode
import com.kozy.kuro.data.EpisodeInfo
import com.kozy.kuro.data.HeroSlide
import com.kozy.kuro.data.PrefsStore
import com.kozy.kuro.data.Top10Item
import com.kozy.kuro.util.Format
import com.kozy.kuro.util.ImageLoader
import com.kozy.kuro.util.dp

/** Poster card used in horizontal rows and 3-column grids. */
class AnimeCardAdapter(
    private val items: List<AnimeCard>,
    private val grid: Boolean = false,
    private val widthDp: Int = 120,
    private val onClick: (AnimeCard) -> Unit,
) : RecyclerView.Adapter<AnimeCardAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ShapeableImageView = view.findViewById(R.id.card_image)
        val score: TextView = view.findViewById(R.id.card_score)
        val title: TextView = view.findViewById(R.id.card_title)
        val meta: TextView = view.findViewById(R.id.card_meta)
        val audioRow: LinearLayout = view.findViewById(R.id.card_audio_row)
        val badgeSub: TextView = view.findViewById(R.id.card_badge_sub)
        val badgeDub: TextView = view.findViewById(R.id.card_badge_dub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_anime_card, parent, false)
        val ctx = parent.context
        val lp = view.layoutParams
        if (grid) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            (lp as? ViewGroup.MarginLayoutParams)?.bottomMargin = ctx.dp(18)
        } else {
            lp.width = ctx.dp(widthDp)
            (lp as? ViewGroup.MarginLayoutParams)?.marginEnd = ctx.dp(if (widthDp < 112) 10 else 12)
        }
        view.layoutParams = lp
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val card = items[position]
        ImageLoader.load(holder.image, card.image)

        val score = Format.score(card.score)
        holder.score.visibility = if (score.isEmpty()) View.GONE else View.VISIBLE
        holder.score.text = score

        holder.title.text = card.title
        val meta = Format.meta(card.type, card.year, card.episodes)
        holder.meta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE
        holder.meta.text = meta

        val audio = card.audio.orEmpty().map { it.lowercase() }
        val hasDub = audio.contains("dub")
        val hasSub = audio.isEmpty() || audio.contains("sub") || !hasDub
        holder.badgeSub.visibility = if (hasSub) View.VISIBLE else View.GONE
        holder.badgeDub.visibility = if (hasDub) View.VISIBLE else View.GONE
        holder.audioRow.visibility = if (hasSub || hasDub) View.VISIBLE else View.GONE

        holder.itemView.setOnClickListener { onClick(card) }
    }
}

/** Ranking strip item for the home "Top 10 this week" row. */
class Top10Adapter(
    private val items: List<Top10Item>,
    private val onClick: (Top10Item) -> Unit,
) : RecyclerView.Adapter<Top10Adapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val rank: TextView = view.findViewById(R.id.top_rank)
        val image: ShapeableImageView = view.findViewById(R.id.top_image)
        val title: TextView = view.findViewById(R.id.top_title)
        val meta: TextView = view.findViewById(R.id.top_meta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_top10, parent, false)
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd = parent.context.dp(14)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.rank.text = String.format("%02d", item.rank)
        ImageLoader.load(holder.image, item.image)
        holder.title.text = item.title
        val score = Format.score(item.score)
        val meta = listOfNotNull(
            item.type?.takeIf { it.isNotBlank() },
            score.takeIf { it.isNotEmpty() }?.let { "★ $it" },
        ).joinToString(" · ")
        holder.meta.text = meta
        holder.itemView.setOnClickListener { onClick(item) }
    }
}

/** "Continue watching" card. */
class ContinueAdapter(
    private val items: List<PrefsStore.Progress>,
    private val onClick: (PrefsStore.Progress) -> Unit,
) : RecyclerView.Adapter<ContinueAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ShapeableImageView = view.findViewById(R.id.cont_image)
        val episode: TextView = view.findViewById(R.id.cont_episode)
        val title: TextView = view.findViewById(R.id.cont_title)
        val meta: TextView = view.findViewById(R.id.cont_meta)
        val progress: LinearProgressIndicator = view.findViewById(R.id.cont_progress)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_continue, parent, false)
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd = parent.context.dp(12)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        ImageLoader.load(holder.image, p.poster)
        holder.episode.text = "EP ${p.episode}"
        holder.title.text = p.title
        val pct = if (p.durationMs > 0) ((p.positionMs * 100) / p.durationMs).toInt().coerceIn(0, 100) else 0
        holder.meta.text = "${AudioMode.label(p.audioKey)} · ${pct}% watched"
        holder.progress.progress = pct
        holder.itemView.setOnClickListener { onClick(p) }
    }
}

/** Numbered episode cell used in the detail grid and the player's episodes sheet. */
class EpisodeCellAdapter(
    private var numbers: List<Int>,
    private var selected: Int,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<EpisodeCellAdapter.VH>() {

    class VH(val text: TextView) : RecyclerView.ViewHolder(text)

    fun submit(newNumbers: List<Int>, newSelected: Int) {
        numbers = newNumbers
        selected = newSelected
        notifyDataSetChanged()
    }

    fun select(number: Int) {
        if (selected == number) return
        selected = number
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val tv = LayoutInflater.from(parent.context).inflate(R.layout.item_episode_cell, parent, false) as TextView
        return VH(tv)
    }

    override fun getItemCount(): Int = numbers.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val number = numbers[position]
        holder.text.text = number.toString()
        holder.text.isSelected = number == selected
        holder.text.setOnClickListener { onClick(number) }
    }
}

/** Two-column episode cards: thumbnail, episode label, meta and description text. */
class EpisodeCardAdapter(
    private var numbers: List<Int>,
    private var selected: Int,
    private val episodes: Map<Int, Episode>,
    private val animeTitle: String,
    private val fallbackImage: String,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<EpisodeCardAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ShapeableImageView = view.findViewById(R.id.ep_card_image)
        val badge: TextView = view.findViewById(R.id.ep_card_badge)
        val title: TextView = view.findViewById(R.id.ep_card_title)
        val meta: TextView = view.findViewById(R.id.ep_card_meta)
        val desc: TextView = view.findViewById(R.id.ep_card_desc)
    }

    fun submit(newNumbers: List<Int>, newSelected: Int) {
        numbers = newNumbers
        selected = newSelected
        notifyDataSetChanged()
    }

    fun select(number: Int) {
        if (selected == number) return
        selected = number
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_episode_card, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = numbers.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val number = numbers[position]
        val episode = episodes[number] ?: Episode(number = number)
        val info = EpisodeInfo.build(episode, number, animeTitle, "")
        holder.badge.text = "EP $number"
        holder.title.text = info.title
        holder.meta.text = info.meta
        holder.meta.visibility = if (info.meta.isBlank()) View.GONE else View.VISIBLE
        holder.desc.text = info.description
        val thumb = episode.thumbnail?.takeIf { it.isNotBlank() } ?: fallbackImage
        ImageLoader.load(holder.image, thumb)
        holder.itemView.isSelected = number == selected
        holder.itemView.setOnClickListener { onClick(number) }
    }
}

/** Circular character card. */
class CharacterAdapter(
    private val items: List<Character>,
) : RecyclerView.Adapter<CharacterAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ShapeableImageView = view.findViewById(R.id.char_image)
        val name: TextView = view.findViewById(R.id.char_name)
        val role: TextView = view.findViewById(R.id.char_role)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_character, parent, false)
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd = parent.context.dp(10)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val c = items[position]
        ImageLoader.load(holder.image, c.image)
        val bits = c.name.split(", ")
        holder.name.text = if (bits.size == 2) "${bits[1]} ${bits[0]}" else c.name
        holder.role.text = c.role.orEmpty().lowercase().replaceFirstChar { it.uppercase() }
    }
}

/** One row in the player's download sheet (bound manually by PlayerActivity). */
class DownloadSourceRow(val root: View) {
    val icon: ImageView = root.findViewById(R.id.src_icon)
    val title: TextView = root.findViewById(R.id.src_title)
    val meta: TextView = root.findViewById(R.id.src_meta)
    val badge: TextView = root.findViewById(R.id.src_badge)
    val action: ImageView = root.findViewById(R.id.src_action)
}

/** Small circular spinner row helper for "loading more" (unused placeholder kept minimal). */
class SimpleProgressVH(view: View) : RecyclerView.ViewHolder(view) {
    val spinner: ProgressBar? = null
}
