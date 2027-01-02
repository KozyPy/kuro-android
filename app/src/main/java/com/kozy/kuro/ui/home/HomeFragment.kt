package com.kozy.kuro.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.viewpager2.widget.ViewPager2
import com.kozy.kuro.R
import com.kozy.kuro.data.HeroSlide
import com.kozy.kuro.data.HomeResponse
import com.kozy.kuro.data.KuroPrefs
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.ui.adapters.AnimeCardAdapter
import com.kozy.kuro.ui.adapters.ContinueAdapter
import com.kozy.kuro.ui.adapters.Top10Adapter
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.ui.main.BrowseNavigator
import com.kozy.kuro.ui.main.MainActivity
import com.kozy.kuro.ui.player.PlayerActivity
import com.kozy.kuro.util.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Home tab: hero carousel, continue watching, Top 10 and catalog rows. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val repo get() = ServiceLocator.repository

    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var shimmer: View
    private lateinit var errorView: View
    private lateinit var content: View
    private lateinit var heroCard: View
    private lateinit var heroPager: ViewPager2
    private lateinit var heroDots: LinearLayout
    private lateinit var continueSection: View
    private lateinit var continueRow: RecyclerView
    private lateinit var top10Section: View
    private lateinit var top10Row: RecyclerView
    private lateinit var rowsContainer: LinearLayout

    private var slides: List<HeroSlide> = emptyList()
    private var loading = false
    private var autoScrollJob: Job? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refresh = view.findViewById(R.id.home_refresh)
        shimmer = view.findViewById(R.id.home_shimmer)
        errorView = view.findViewById(R.id.home_error)
        content = view.findViewById(R.id.home_content)
        heroCard = view.findViewById(R.id.hero_card)
        heroPager = view.findViewById(R.id.hero_pager)
        heroDots = view.findViewById(R.id.hero_dots)
        continueSection = view.findViewById(R.id.continue_section)
        continueRow = view.findViewById(R.id.continue_row)
        top10Section = view.findViewById(R.id.top10_section)
        top10Row = view.findViewById(R.id.top10_row)
        rowsContainer = view.findViewById(R.id.rows_container)

        refresh.setColorSchemeResources(R.color.text_primary)
        refresh.setProgressBackgroundColorSchemeResource(R.color.surface2)
        refresh.setOnRefreshListener { load(force = true) }
        errorView.findViewById<View>(R.id.home_retry).setOnClickListener { load(force = true) }
        view.findViewById<View>(R.id.home_search_btn).setOnClickListener {
            (activity as? MainActivity)?.openSearch()
        }
        view.findViewById<View>(R.id.home_menu_btn).setOnClickListener {
            (activity as? MainActivity)?.openDrawer()
        }

        heroPager.adapter = HeroAdapter(emptyList(), {}, {})
        heroPager.offscreenPageLimit = 1
        heroPager.setPageTransformer { page, position ->
            page.alpha = (1f - abs(position) * 0.45f).coerceIn(0.2f, 1f)
        }
        heroPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                rebuildDots(position)
            }
        })

        val cached = repo.cachedHome()
        if (cached != null) {
            render(cached)
        } else {
            showShimmer()
            load(force = false)
        }
    }

    override fun onResume() {
        super.onResume()
        if (view != null && repo.cachedHome() != null) {
            updateContinue()
            startAutoScroll()
        }
    }

    override fun onPause() {
        super.onPause()
        autoScrollJob?.cancel()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (view == null) return
        if (hidden) {
            autoScrollJob?.cancel()
        } else {
            updateContinue()
            startAutoScroll()
        }
    }

    override fun onDestroyView() {
        autoScrollJob?.cancel()
        super.onDestroyView()
    }

    private fun load(force: Boolean) {
        if (loading) {
            refresh.isRefreshing = false
            return
        }
        loading = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val home = repo.home(force)
                if (!isAdded) return@launch
                render(home)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!isAdded) return@launch
                if (repo.cachedHome() == null) {
                    showError(e.message)
                } else {
                    refresh.isRefreshing = false
                }
            } finally {
                loading = false
            }
        }
    }

    private fun showShimmer() {
        shimmer.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        content.visibility = View.GONE
        refresh.isRefreshing = false
    }

    private fun showError(message: String?) {
        shimmer.visibility = View.GONE
        content.visibility = View.GONE
        errorView.visibility = View.VISIBLE
        refresh.isRefreshing = false
        message?.takeIf { it.isNotBlank() }?.let {
            errorView.findViewById<TextView>(R.id.home_error_text).text = it
        }
    }

    private fun render(home: HomeResponse) {
        shimmer.visibility = View.GONE
        errorView.visibility = View.GONE
        content.visibility = View.VISIBLE
        refresh.isRefreshing = false

        // ------------------------------------------------------------ hero
        slides = home.hero
        if (slides.isNotEmpty()) {
            heroCard.visibility = View.VISIBLE
            heroPager.adapter = HeroAdapter(
                slides,
                onPlay = { slide -> openForAnime(slide.id, slide.title, slide.banner, slide.episodes ?: 0) },
                onDetails = { slide -> openDetail(slide.id) },
            )
            heroPager.setCurrentItem(0, false)
            rebuildDots(0)
            startAutoScroll()
        } else {
            heroCard.visibility = View.GONE
            autoScrollJob?.cancel()
        }

        // ----------------------------------------------------------- top 10
        if (home.top10.isNotEmpty()) {
            top10Section.visibility = View.VISIBLE
            top10Row.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            top10Row.adapter = Top10Adapter(home.top10) { openDetail(it.id) }
        } else {
            top10Section.visibility = View.GONE
        }

        // ------------------------------------------------------------ rows
        rowsContainer.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        for (section in home.sections) {
            if (section.items.isEmpty()) continue
            val row = inflater.inflate(R.layout.item_home_row, rowsContainer, false)
            row.findViewById<TextView>(R.id.row_title).text = section.title
            val recycler = row.findViewById<RecyclerView>(R.id.row_recycler)
            recycler.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            recycler.adapter = AnimeCardAdapter(section.items, grid = false, widthDp = 120) { card ->
                openDetail(card.id)
            }
            row.findViewById<View>(R.id.row_see_all).setOnClickListener {
                val seeAll = section.seeAll
                (activity as? BrowseNavigator)?.openBrowse(
                    sort = seeAll?.sort?.takeIf { it.isNotBlank() } ?: "trending",
                    genres = seeAll?.genres.orEmpty(),
                )
            }
            rowsContainer.addView(row)
        }

        updateContinue()
    }

    private fun startAutoScroll() {
        autoScrollJob?.cancel()
        if (isHidden || slides.size < 2) return
        autoScrollJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(5500L)
                    if (slides.size > 1 && !heroPager.isFakeDragging) {
                        val next = (heroPager.currentItem + 1) % slides.size
                        heroPager.setCurrentItem(next, true)
                    }
                }
            }
        }
    }

    private fun rebuildDots(selected: Int) {
        heroDots.removeAllViews()
        val ctx = context ?: return
        for (i in slides.indices) {
            val active = i == selected
            val dot = View(ctx)
            val lp = LinearLayout.LayoutParams(ctx.dp(if (active) 18 else 6), ctx.dp(6))
            lp.marginStart = ctx.dp(3)
            lp.marginEnd = ctx.dp(3)
            dot.layoutParams = lp
            dot.setBackgroundResource(if (active) R.drawable.bg_color_dot else R.drawable.bg_dot_inactive)
            heroDots.addView(dot)
        }
    }

    private fun updateContinue() {
        if (!isAdded || view == null) return
        val list = KuroPrefs.get(requireContext()).progressList().filter {
            it.title.isNotBlank() && it.positionMs > 3000L && it.durationMs > 0L &&
                it.positionMs < it.durationMs - 8000L
        }
        if (list.isEmpty()) {
            continueSection.visibility = View.GONE
            return
        }
        continueSection.visibility = View.VISIBLE
        continueRow.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        continueRow.adapter = ContinueAdapter(list) { p ->
            PlayerActivity.open(
                context = requireContext(),
                animeId = p.id,
                title = p.title,
                poster = p.poster,
                episode = p.episode,
                positionMs = p.positionMs,
                audioKey = p.audioKey,
                totalEpisodes = p.totalEpisodes,
            )
        }
    }

    private fun openDetail(id: String) {
        startActivity(DetailActivity.intent(requireContext(), id))
    }

    /** Resume if there is saved progress, otherwise start from episode 1. */
    private fun openForAnime(id: String, title: String, poster: String, totalEpisodes: Int) {
        val progress = KuroPrefs.get(requireContext()).progressFor(id)
        if (progress != null && progress.positionMs > 3000L && progress.durationMs > 0L &&
            progress.positionMs < progress.durationMs - 8000L
        ) {
            PlayerActivity.open(
                context = requireContext(),
                animeId = id,
                title = progress.title.ifBlank { title },
                poster = progress.poster.ifBlank { poster },
                episode = progress.episode,
                positionMs = progress.positionMs,
                audioKey = progress.audioKey,
                totalEpisodes = progress.totalEpisodes.takeIf { it > 0 } ?: totalEpisodes,
            )
        } else {
            PlayerActivity.open(
                context = requireContext(),
                animeId = id,
                title = title,
                poster = poster,
                episode = 1,
                positionMs = 0L,
                audioKey = "sub",
                totalEpisodes = totalEpisodes,
            )
        }
    }
}
