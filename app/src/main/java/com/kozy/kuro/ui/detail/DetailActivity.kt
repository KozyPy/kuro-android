package com.kozy.kuro.ui.detail

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.imageview.ShapeableImageView
import com.kozy.kuro.R
import com.kozy.kuro.data.AnimeCard
import com.kozy.kuro.data.AnimeDetail
import com.kozy.kuro.data.EpisodeInfo
import com.kozy.kuro.data.KuroPrefs
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.ui.adapters.AnimeCardAdapter
import com.kozy.kuro.ui.adapters.CharacterAdapter
import com.kozy.kuro.ui.adapters.EpisodeCardAdapter
import com.kozy.kuro.ui.player.PlayerActivity
import com.kozy.kuro.util.Format
import com.kozy.kuro.util.ImageLoader
import com.kozy.kuro.util.addAction
import com.kozy.kuro.util.addChoice
import com.kozy.kuro.util.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.max

/** Anime detail: hero art, stats, synopsis, episode grid, cast and related titles. */
class DetailActivity : AppCompatActivity() {

    private val repo get() = ServiceLocator.repository
    private fun prefs() = KuroPrefs.get(this)

    private lateinit var scroll: NestedScrollView
    private lateinit var topTitle: TextView
    private lateinit var cover: ImageView
    private lateinit var poster: ShapeableImageView
    private lateinit var titleView: TextView
    private lateinit var altView: TextView
    private lateinit var statsRow: LinearLayout
    private lateinit var playBtn: View
    private lateinit var playText: TextView
    private lateinit var watchlistBtn: ImageView
    private lateinit var genresGroup: ChipGroup
    private lateinit var synopsisView: TextView
    private lateinit var synopsisToggle: TextView
    private lateinit var studiosView: TextView
    private lateinit var epCount: TextView
    private lateinit var rangeGroup: ChipGroup
    private lateinit var rangeScroll: View
    private lateinit var episodesRecycler: RecyclerView
    private lateinit var episodeEyebrow: TextView
    private lateinit var episodeTitle: TextView
    private lateinit var episodeMeta: TextView
    private lateinit var episodeDesc: TextView
    private lateinit var loadingView: View
    private lateinit var errorView: View
    private lateinit var errorText: TextView

    private var animeId = ""
    private var detail: AnimeDetail? = null
    private var loading = false
    private var synopsisExpanded = false
    private var episodesAdapter: EpisodeCardAdapter? = null
    private var episodeNumbers: List<Int> = emptyList()
    private var ranges: List<Pair<String, List<Int>>> = emptyList()
    private var selectedEpisode = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)
        animeId = intent.getStringExtra(EXTRA_ID).orEmpty()
        if (animeId.isBlank()) {
            finish()
            return
        }
        bindViews()
        val prefill = intent.getStringExtra(EXTRA_TITLE)
        if (!prefill.isNullOrBlank()) titleView.text = prefill
        load(force = false)
    }

    override fun onResume() {
        super.onResume()
        if (detail != null) updatePlayState()
    }

    private fun bindViews() {
        scroll = findViewById(R.id.detail_scroll)
        topTitle = findViewById(R.id.detail_top_title)
        cover = findViewById(R.id.detail_cover)
        poster = findViewById(R.id.detail_poster)
        titleView = findViewById(R.id.detail_title)
        altView = findViewById(R.id.detail_alt)
        statsRow = findViewById(R.id.detail_stats_row)
        playBtn = findViewById(R.id.detail_play)
        playText = findViewById(R.id.detail_play_text)
        watchlistBtn = findViewById(R.id.detail_watchlist)
        genresGroup = findViewById(R.id.detail_genres)
        synopsisView = findViewById(R.id.detail_synopsis)
        synopsisToggle = findViewById(R.id.detail_synopsis_toggle)
        studiosView = findViewById(R.id.detail_studios)
        epCount = findViewById(R.id.detail_ep_count)
        rangeGroup = findViewById(R.id.detail_range_group)
        rangeScroll = findViewById(R.id.detail_range_scroll)
        episodesRecycler = findViewById(R.id.detail_episodes)
        episodeEyebrow = findViewById(R.id.detail_episode_eyebrow)
        episodeTitle = findViewById(R.id.detail_episode_title)
        episodeMeta = findViewById(R.id.detail_episode_meta)
        episodeDesc = findViewById(R.id.detail_episode_desc)
        loadingView = findViewById(R.id.detail_loading)
        errorView = findViewById(R.id.detail_error)
        errorText = findViewById(R.id.detail_error_text)

        findViewById<View>(R.id.detail_back).setOnClickListener { finish() }
        findViewById<View>(R.id.detail_retry).setOnClickListener { load(force = true) }
        findViewById<View>(R.id.detail_share).setOnClickListener { shareAnime() }
        playBtn.setOnClickListener { onPlayClicked() }
        watchlistBtn.setOnClickListener { toggleWatchlist() }
        synopsisToggle.setOnClickListener {
            synopsisExpanded = !synopsisExpanded
            synopsisView.maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4
            synopsisToggle.text = if (synopsisExpanded) "Read less" else "Read more"
        }
        scroll.setOnScrollChangeListener { _: NestedScrollView, _: Int, scrollY: Int, _: Int, _: Int ->
            topTitle.alpha = (scrollY / 240f).coerceIn(0f, 1f)
        }
    }

    private fun load(force: Boolean) {
        if (loading) return
        loading = true
        if (detail == null) {
            loadingView.visibility = View.VISIBLE
            errorView.visibility = View.GONE
        }
        lifecycleScope.launch {
            try {
                val d = repo.anime(animeId, force)
                detail = d
                render(d)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (detail == null) {
                    loadingView.visibility = View.GONE
                    errorView.visibility = View.VISIBLE
                    errorText.text = e.message ?: getString(R.string.error_network)
                }
            } finally {
                loading = false
            }
        }
    }

    private fun render(d: AnimeDetail) {
        loadingView.visibility = View.GONE
        errorView.visibility = View.GONE

        titleView.text = d.title
        val alt = listOfNotNull(d.titleEnglish, d.titleRomaji, d.titleJapanese)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(d.title, ignoreCase = true) }
            .distinct()
            .joinToString(" · ")
        altView.text = alt
        altView.visibility = if (alt.isEmpty()) View.GONE else View.VISIBLE

        if (d.cover.isNotBlank() || d.poster.isNotBlank()) {
            ImageLoader.load(cover, d.cover.ifBlank { d.poster })
        }
        if (d.poster.isNotBlank()) {
            poster.visibility = View.VISIBLE
            ImageLoader.load(poster, d.poster)
        } else {
            poster.visibility = View.GONE
        }

        // Stats chips
        statsRow.removeAllViews()
        Format.score(d.score).takeIf { it.isNotEmpty() }?.let { addStat("★ $it") }
        Format.statusLabel(d.status).takeIf { it.isNotEmpty() }?.let { addStat(it) }
        val typeYear = listOfNotNull(
            d.type?.takeIf { it.isNotBlank() },
            d.year?.let { it.toString() },
        ).joinToString(" · ")
        if (typeYear.isNotEmpty()) addStat(typeYear)
        val total = max(d.totalEpisodes, d.episodes.size)
        if (total > 0) addStat("$total EPS")

        // Genres
        genresGroup.removeAllViews()
        for (g in d.genres) {
            genresGroup.addAction(g)
        }
        genresGroup.visibility = if (d.genres.isEmpty()) View.GONE else View.VISIBLE

        // Synopsis
        val synopsis = d.synopsis.trim().ifBlank { "No synopsis available for this title yet." }
        synopsisView.text = synopsis
        synopsisExpanded = false
        synopsisView.maxLines = 4
        synopsisToggle.text = "Read more"
        synopsisToggle.visibility = if (synopsis.length > 170) View.VISIBLE else View.GONE

        // Meta line
        val meta = listOfNotNull(
            d.rating?.takeIf { it.isNotBlank() },
            d.duration?.takeIf { it.isNotBlank() }?.let { if (it.contains("min", true)) it else "$it min" },
            d.studios.filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { "Studio $it" },
        ).joinToString(" · ")
        studiosView.text = meta
        studiosView.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE

        // Episodes
        episodeNumbers = if (d.episodes.isNotEmpty()) {
            d.episodes.map { it.number }.filter { it > 0 }.distinct().sorted()
        } else {
            (1..max(d.totalEpisodes, 1)).toList()
        }
        if (episodeNumbers.isEmpty()) episodeNumbers = listOf(1)
        epCount.text = "${episodeNumbers.size} EPISODE" + if (episodeNumbers.size == 1) "" else "S"

        ranges = if (episodeNumbers.size > 48) {
            episodeNumbers.chunked(24).map { chunk -> "${chunk.first()}–${chunk.last()}" to chunk }
        } else {
            listOf("All episodes" to episodeNumbers)
        }

        val progress = prefs().progressFor(animeId)
        val focusEpisode = progress?.episode?.takeIf { episodeNumbers.contains(it) } ?: episodeNumbers.first()
        val startRange = ranges.indexOfFirst { it.second.contains(focusEpisode) }.coerceAtLeast(0)

        val epMap = if (d.episodes.isNotEmpty()) {
            d.episodes.filter { it.number > 0 }.associateBy { it.number }
        } else {
            emptyMap()
        }
        val fallbackImage = listOfNotNull(d.cover.ifBlank { d.poster })
        episodesRecycler.layoutManager = GridLayoutManager(this, 2)
        selectedEpisode = focusEpisode
        episodesAdapter = EpisodeCardAdapter(emptyList(), focusEpisode, epMap, d.title, fallbackImage.firstOrNull() ?: "") { ep ->
            selectedEpisode = ep
            episodesAdapter?.select(ep)
            showEpisodeInfo(ep)
            playEpisode(ep)
        }
        episodesRecycler.adapter = episodesAdapter

        rangeGroup.removeAllViews()
        if (ranges.size > 1) {
            rangeScroll.visibility = View.VISIBLE
            ranges.forEachIndexed { index, range ->
                rangeGroup.addChoice(range.first, checked = false, tagValue = index)
            }
            (rangeGroup.getChildAt(startRange) as? Chip)?.isChecked = true
            rangeGroup.setOnCheckedStateChangeListener { group, ids ->
                val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
                val chip = group.findViewById<Chip>(id) ?: return@setOnCheckedStateChangeListener
                val idx = (chip.tag as? Int) ?: return@setOnCheckedStateChangeListener
                if (idx in ranges.indices) {
                    val range = ranges[idx].second
                    val ep = selectedEpisode.takeIf { it in range } ?: range.firstOrNull() ?: 1
                    selectedEpisode = ep
                    episodesAdapter?.submit(range, ep)
                    showEpisodeInfo(ep)
                }
            }
        } else {
            rangeScroll.visibility = View.GONE
        }
        episodesAdapter?.submit(ranges[startRange].second, focusEpisode)
        showEpisodeInfo(focusEpisode)

        // Characters
        val charsSection = findViewById<View>(R.id.detail_characters_section)
        val charsRecycler = findViewById<RecyclerView>(R.id.detail_characters)
        if (d.characters.isNotEmpty()) {
            charsSection.visibility = View.VISIBLE
            charsRecycler.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
            charsRecycler.adapter = CharacterAdapter(d.characters.take(18))
        } else {
            charsSection.visibility = View.GONE
        }

        // Relations
        val relationsSection = findViewById<View>(R.id.detail_relations_section)
        val relationsRecycler = findViewById<RecyclerView>(R.id.detail_relations)
        if (d.relations.isNotEmpty()) {
            relationsSection.visibility = View.VISIBLE
            relationsRecycler.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
            relationsRecycler.adapter = AnimeCardAdapter(d.relations, grid = false, widthDp = 108) { card ->
                startActivity(intent(this, card.id))
            }
        } else {
            relationsSection.visibility = View.GONE
        }

        // Recommendations
        val recsSection = findViewById<View>(R.id.detail_recs_section)
        val recsRecycler = findViewById<RecyclerView>(R.id.detail_recs)
        if (d.recommendations.isNotEmpty()) {
            recsSection.visibility = View.VISIBLE
            recsRecycler.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
            recsRecycler.adapter = AnimeCardAdapter(d.recommendations, grid = false, widthDp = 108) { card ->
                startActivity(intent(this, card.id))
            }
        } else {
            recsSection.visibility = View.GONE
        }

        scroll.scrollTo(0, 0)
        updatePlayState()
    }

    private fun focusEpisodeOrResume(): Int {
        val p = prefs().progressFor(animeId)
        return p?.episode?.takeIf { p.positionMs > 3000L && episodeNumbers.contains(it) }
            ?: episodeNumbers.firstOrNull() ?: 1
    }

    private fun addStat(text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        tv.textSize = 11f
        tv.typeface = ResourcesCompat.getFont(this, R.font.geist_medium)
        tv.background = ContextCompat.getDrawable(this, R.drawable.bg_tag)
        tv.setPadding(dp(10), dp(5), dp(10), dp(5))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        lp.marginEnd = dp(6)
        lp.topMargin = dp(2)
        lp.bottomMargin = dp(2)
        tv.layoutParams = lp
        statsRow.addView(tv)
    }

    private fun updatePlayState() {
        val d = detail ?: return
        val p = prefs().progressFor(animeId)
        val resumable = p != null && p.episode > 0 && p.positionMs > 3000L && p.durationMs > 0L &&
            p.positionMs < p.durationMs - 8000L
        playText.text = when {
            resumable -> "Resume · EP ${p!!.episode}"
            d.totalEpisodes == 1 || d.type.equals("MOVIE", ignoreCase = true) -> "Watch movie"
            else -> "Watch EP ${episodeNumbers.firstOrNull() ?: 1}"
        }
        val current = if (resumable) p!!.episode else (episodeNumbers.firstOrNull() ?: 1)
        selectedEpisode = current
        episodesAdapter?.select(current)
        showEpisodeInfo(current)

        val inList = prefs().inWatchlist(animeId)
        watchlistBtn.setImageResource(if (inList) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark)
    }

    private fun showEpisodeInfo(number: Int) {
        val d = detail ?: return
        val episode = d.episodes.firstOrNull { it.number == number }
        val info = EpisodeInfo.build(episode, number, d.title, d.synopsis)
        episodeEyebrow.text = info.eyebrow
        episodeTitle.text = info.title
        episodeMeta.text = info.meta
        episodeMeta.visibility = if (info.meta.isBlank()) View.GONE else View.VISIBLE
        episodeDesc.text = info.description
    }

    private fun onPlayClicked() {
        val d = detail ?: return
        val p = prefs().progressFor(animeId)
        val resumable = p != null && p.episode > 0 && p.positionMs > 3000L && p.durationMs > 0L &&
            p.positionMs < p.durationMs - 8000L
        val ep = if (resumable) p!!.episode else (episodeNumbers.firstOrNull() ?: 1)
        playEpisode(ep)
    }

    private fun playEpisode(episode: Int) {
        val d = detail ?: return
        val p = prefs().progressFor(animeId)
        val sameEp = p != null && p.episode == episode && p.positionMs > 3000L && p.durationMs > 0L &&
            p.positionMs < p.durationMs - 8000L
        val audioKey = if (sameEp) p!!.audioKey else prefs().preferredLang(animeId) ?: "sub"
        val position = if (sameEp) p!!.positionMs else 0L
        PlayerActivity.open(
            context = this,
            animeId = animeId,
            title = d.title,
            poster = d.poster.ifBlank { d.cover },
            episode = episode,
            positionMs = position,
            audioKey = audioKey,
            totalEpisodes = max(d.totalEpisodes, episodeNumbers.size),
        )
    }

    private fun toggleWatchlist() {
        val d = detail ?: return
        val card = AnimeCard(
            id = d.id,
            title = d.title,
            image = d.poster.ifBlank { d.cover },
            type = d.type,
            year = d.year,
            episodes = d.totalEpisodes.takeIf { it > 0 },
            score = d.score,
        )
        val added = prefs().toggleWatchlist(card)
        Toast.makeText(this, if (added) "Added to watchlist" else "Removed from watchlist", Toast.LENGTH_SHORT).show()
        watchlistBtn.setImageResource(if (added) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark)
    }

    private fun shareAnime() {
        val d = detail
        val title = d?.title ?: intent.getStringExtra(EXTRA_TITLE) ?: "Anime"
        val text = "Watch $title on Kuro — https://www.anivault.co/watch?anime=$animeId"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Share anime"))
    }

    companion object {
        const val EXTRA_ID = "anime_id"
        const val EXTRA_TITLE = "anime_title"
        const val EXTRA_POSTER = "anime_poster"

        fun intent(context: Context, id: String, title: String? = null, poster: String? = null): Intent =
            Intent(context, DetailActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_POSTER, poster)
    }
}
