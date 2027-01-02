package com.kozy.kuro.ui.browse

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.kozy.kuro.R
import com.kozy.kuro.data.AnimeCard
import com.kozy.kuro.data.Genre
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.ui.adapters.AnimeCardAdapter
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.util.addChoice
import com.kozy.kuro.util.gridSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/** Browse tab: sort chips, genre filters and an infinite 3-column poster grid. */
class BrowseFragment : Fragment(R.layout.fragment_browse) {

    private val repo get() = ServiceLocator.repository

    private var sort = "trending"
    private var selectedGenres: List<String> = emptyList()

    private val items = mutableListOf<AnimeCard>()
    private var page = 1
    private var hasNext = true
    private var loadingFirst = false
    private var loadingMore = false
    private var generation = 0

    private var genres: List<Genre> = emptyList()
    private var genresRequested = false
    private var suppress = false

    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var grid: RecyclerView
    private lateinit var loading: View
    private lateinit var empty: View
    private lateinit var error: View
    private lateinit var errorText: TextView
    private lateinit var summary: TextView
    private lateinit var sortGroup: ChipGroup
    private lateinit var genreGroup: ChipGroup
    private lateinit var adapter: AnimeCardAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refresh = view.findViewById(R.id.browse_refresh)
        grid = view.findViewById(R.id.browse_grid)
        loading = view.findViewById(R.id.browse_loading)
        empty = view.findViewById(R.id.browse_empty)
        error = view.findViewById(R.id.browse_error)
        errorText = view.findViewById(R.id.browse_error_text)
        summary = view.findViewById(R.id.browse_summary)
        sortGroup = view.findViewById(R.id.browse_sort_group)
        genreGroup = view.findViewById(R.id.browse_genre_group)

        if (savedInstanceState != null) {
            sort = savedInstanceState.getString(KEY_SORT, "trending") ?: "trending"
            selectedGenres = savedInstanceState.getStringArrayList(KEY_GENRES).orEmpty().toList()
        } else {
            sort = arguments?.getString(ARG_SORT)?.takeIf { it.isNotBlank() } ?: "trending"
            selectedGenres = arguments?.getStringArrayList(ARG_GENRES).orEmpty().filter { it.isNotBlank() }
        }

        view.findViewById<View>(R.id.browse_menu_btn).setOnClickListener {
            (activity as? com.kozy.kuro.ui.main.MainActivity)?.openDrawer()
        }
        refresh.setColorSchemeResources(R.color.text_primary)
        refresh.setProgressBackgroundColorSchemeResource(R.color.surface2)
        refresh.setOnRefreshListener { loadFirst(showOverlay = false) }
        view.findViewById<View>(R.id.browse_retry).setOnClickListener { loadFirst(showOverlay = true) }

        adapter = AnimeCardAdapter(items, grid = true) { card ->
            startActivity(DetailActivity.intent(requireContext(), card.id))
        }
        grid.layoutManager = GridLayoutManager(requireContext(), 3)
        grid.gridSpacing(16)
        grid.adapter = adapter
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = grid.layoutManager as? LinearLayoutManager ?: return
                if (lm.findLastVisibleItemPosition() >= items.size - 6) loadMore()
            }
        })

        buildSortChips()
        ensureGenres()
        loadFirst(showOverlay = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SORT, sort)
        outState.putStringArrayList(KEY_GENRES, ArrayList(selectedGenres))
    }

    /** Called by MainActivity when "See all" or a genre shortcut is tapped. */
    fun applyFilter(newSort: String, newGenres: List<String>) {
        sort = newSort.takeIf { it.isNotBlank() } ?: "trending"
        selectedGenres = newGenres.filter { it.isNotBlank() }
        if (view == null) return
        syncChips()
        ensureGenres()
        loadFirst(showOverlay = true)
    }

    // ------------------------------------------------------------- chips

    private fun buildSortChips() {
        suppress = true
        sortGroup.removeAllViews()
        for ((value, label) in SORTS) {
            sortGroup.addChoice(label, checked = value == sort, tagValue = value)
        }
        suppress = false
        sortGroup.setOnCheckedStateChangeListener { group, checkedIds ->
            if (suppress) return@setOnCheckedStateChangeListener
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val value = group.findViewById<Chip>(id)?.tag as? String ?: return@setOnCheckedStateChangeListener
            if (value != sort) {
                sort = value
                loadFirst(showOverlay = true)
            }
        }
    }

    private fun buildGenreChips() {
        suppress = true
        genreGroup.removeAllViews()
        for (genre in genres) {
            genreGroup.addChoice(
                label = genre.name,
                checked = selectedGenres.contains(genre.id),
                tagValue = genre.id,
            )
        }
        suppress = false
        genreGroup.setOnCheckedStateChangeListener { group, _ ->
            if (suppress) return@setOnCheckedStateChangeListener
            val picked = mutableListOf<String>()
            for (i in 0 until group.childCount) {
                val chip = group.getChildAt(i) as? Chip ?: continue
                if (chip.isChecked) (chip.tag as? String)?.let { picked.add(it) }
            }
            selectedGenres = picked
            loadFirst(showOverlay = true)
        }
    }

    private fun syncChips() {
        suppress = true
        for (i in 0 until sortGroup.childCount) {
            val chip = sortGroup.getChildAt(i) as? Chip ?: continue
            chip.isChecked = chip.tag == sort
        }
        for (i in 0 until genreGroup.childCount) {
            val chip = genreGroup.getChildAt(i) as? Chip ?: continue
            chip.isChecked = selectedGenres.contains(chip.tag as? String)
        }
        suppress = false
    }

    private fun ensureGenres() {
        if (genres.isNotEmpty() || genresRequested) return
        val cached = repo.cachedHome()
        if (cached != null && cached.genres.isNotEmpty()) {
            genres = cached.genres
            buildGenreChips()
            return
        }
        genresRequested = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val home = repo.home()
                if (!isAdded) return@launch
                genres = home.genres
                buildGenreChips()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                genresRequested = false
            }
        }
    }

    // -------------------------------------------------------------- data

    private fun loadFirst(showOverlay: Boolean) {
        generation++
        val gen = generation
        page = 1
        hasNext = true
        loadingFirst = true
        loadingMore = false
        items.clear()
        adapter.notifyDataSetChanged()
        summary.text = "LOADING…"
        loading.visibility = if (showOverlay) View.VISIBLE else View.GONE
        error.visibility = View.GONE
        empty.visibility = View.GONE
        if (showOverlay) {
            refresh.isRefreshing = false
            refresh.visibility = View.INVISIBLE
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = repo.browse(sort, selectedGenres, 1, SEED)
                if (gen != generation) return@launch
                loadingFirst = false
                items.addAll(res.items)
                page = res.page.coerceAtLeast(1)
                hasNext = res.hasNext
                adapter.notifyDataSetChanged()
                finishState(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen != generation) return@launch
                loadingFirst = false
                finishState(e.message ?: "Network error")
            }
        }
    }

    private fun finishState(errorMessage: String?) {
        loading.visibility = View.GONE
        refresh.isRefreshing = false
        if (errorMessage != null && items.isEmpty()) {
            error.visibility = View.VISIBLE
            empty.visibility = View.GONE
            refresh.visibility = View.INVISIBLE
            errorText.text = errorMessage
            summary.text = ""
            return
        }
        error.visibility = View.GONE
        refresh.visibility = View.VISIBLE
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        updateSummary()
    }

    private fun loadMore() {
        if (loadingFirst || loadingMore || !hasNext) return
        loadingMore = true
        val gen = generation
        val next = page + 1
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = repo.browse(sort, selectedGenres, next, SEED)
                if (gen == generation) {
                    val start = items.size
                    items.addAll(res.items)
                    if (res.items.isNotEmpty()) adapter.notifyItemRangeInserted(start, res.items.size)
                    page = res.page.coerceAtLeast(next)
                    hasNext = res.hasNext
                    updateSummary()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Silent: the user can pull to refresh or scroll again.
            } finally {
                if (gen == generation) loadingMore = false
            }
        }
    }

    private fun updateSummary() {
        val sortLabel = SORTS.firstOrNull { it.first == sort }?.second?.uppercase(Locale.US) ?: sort.uppercase(Locale.US)
        val filters = if (selectedGenres.isEmpty()) "" else " · ${selectedGenres.size} GENRE FILTER" + if (selectedGenres.size > 1) "S" else ""
        summary.text = "$sortLabel · ${items.size} TITLES$filters"
    }

    companion object {
        const val ARG_SORT = "arg_sort"
        const val ARG_GENRES = "arg_genres"
        private const val KEY_SORT = "key_sort"
        private const val KEY_GENRES = "key_genres"
        private const val SEED = "kurov1"
        private val SORTS = listOf("trending" to "Trending", "popular" to "Most popular")

        fun newInstance(sort: String, genres: List<String>): BrowseFragment = BrowseFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_SORT, sort)
                putStringArrayList(ARG_GENRES, ArrayList(genres))
            }
        }
    }
}
