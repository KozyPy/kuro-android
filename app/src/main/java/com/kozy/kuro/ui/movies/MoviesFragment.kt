package com.kozy.kuro.ui.movies

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.kozy.kuro.R
import com.kozy.kuro.data.AnimeCard
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.ui.adapters.AnimeCardAdapter
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.ui.main.MainActivity
import com.kozy.kuro.util.gridSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Movies tab: movie and series catalog (MovieBox, with AniList fallback). */
class MoviesFragment : Fragment(R.layout.fragment_movies) {

    private val repo get() = ServiceLocator.repository

    private var type = TYPE_MOVIE
    private val items = mutableListOf<AnimeCard>()
    private var page = 1
    private var hasNext = true
    private var loadingFirst = false
    private var loadingMore = false
    private var generation = 0

    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var grid: RecyclerView
    private lateinit var loading: View
    private lateinit var empty: View
    private lateinit var error: View
    private lateinit var errorText: TextView
    private lateinit var tabMovies: TextView
    private lateinit var tabSeries: TextView
    private lateinit var adapter: AnimeCardAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refresh = view.findViewById(R.id.movies_refresh)
        grid = view.findViewById(R.id.movies_grid)
        loading = view.findViewById(R.id.movies_loading)
        empty = view.findViewById(R.id.movies_empty)
        error = view.findViewById(R.id.movies_error)
        errorText = view.findViewById(R.id.movies_error_text)
        tabMovies = view.findViewById(R.id.movies_tab_movies)
        tabSeries = view.findViewById(R.id.movies_tab_series)

        if (savedInstanceState != null) {
            type = savedInstanceState.getString(KEY_TYPE, TYPE_MOVIE) ?: TYPE_MOVIE
        }

        view.findViewById<View>(R.id.movies_menu_btn).setOnClickListener {
            (activity as? MainActivity)?.openDrawer()
        }

        refresh.setColorSchemeResources(R.color.text_primary)
        refresh.setProgressBackgroundColorSchemeResource(R.color.surface2)
        refresh.setOnRefreshListener { loadFirst(showOverlay = false) }
        view.findViewById<View>(R.id.movies_retry).setOnClickListener { loadFirst(showOverlay = true) }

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

        tabMovies.setOnClickListener { selectType(TYPE_MOVIE) }
        tabSeries.setOnClickListener { selectType(TYPE_SERIES) }
        renderTabs()
        loadFirst(showOverlay = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TYPE, type)
    }

    private fun selectType(next: String) {
        if (next == type) return
        type = next
        renderTabs()
        grid.scrollToPosition(0)
        loadFirst(showOverlay = true)
    }

    private fun renderTabs() {
        val activeText = ContextCompat.getColor(requireContext(), R.color.bg)
        val idleText = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val moviesActive = type == TYPE_MOVIE
        if (moviesActive) {
            tabMovies.setBackgroundResource(R.drawable.bg_pill_white)
            tabMovies.setTextColor(activeText)
            tabSeries.setBackgroundColor(Color.TRANSPARENT)
            tabSeries.setTextColor(idleText)
        } else {
            tabSeries.setBackgroundResource(R.drawable.bg_pill_white)
            tabSeries.setTextColor(activeText)
            tabMovies.setBackgroundColor(Color.TRANSPARENT)
            tabMovies.setTextColor(idleText)
        }
    }

    private fun loadFirst(showOverlay: Boolean) {
        generation++
        val gen = generation
        page = 1
        hasNext = true
        loadingFirst = true
        loadingMore = false
        items.clear()
        adapter.notifyDataSetChanged()
        loading.visibility = if (showOverlay) View.VISIBLE else View.GONE
        error.visibility = View.GONE
        empty.visibility = View.GONE
        if (showOverlay) {
            refresh.isRefreshing = false
            refresh.visibility = View.INVISIBLE
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = repo.movies(type, 1)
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
            return
        }
        error.visibility = View.GONE
        refresh.visibility = View.VISIBLE
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadMore() {
        if (loadingFirst || loadingMore || !hasNext) return
        loadingMore = true
        val gen = generation
        val next = page + 1
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = repo.movies(type, next)
                if (gen == generation) {
                    page = res.page.coerceAtLeast(next)
                    hasNext = res.hasNext
                    if (res.items.isNotEmpty()) {
                        val start = items.size
                        items.addAll(res.items)
                        adapter.notifyItemRangeInserted(start, res.items.size)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep the already loaded pages; scrolling again retries.
            } finally {
                if (gen == generation) loadingMore = false
            }
        }
    }

    companion object {
        private const val TYPE_MOVIE = "MOVIE"
        private const val TYPE_SERIES = "TV"
        private const val KEY_TYPE = "movies_type"
    }
}
