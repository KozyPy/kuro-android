package com.kozy.kuro.ui.search

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.imageview.ShapeableImageView
import com.kozy.kuro.R
import com.kozy.kuro.data.AnimeCard
import com.kozy.kuro.data.Genre
import com.kozy.kuro.data.KuroPrefs
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.ui.adapters.AnimeCardAdapter
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.ui.main.BrowseNavigator
import com.kozy.kuro.util.Format
import com.kozy.kuro.util.ImageLoader
import com.kozy.kuro.util.addAction
import com.kozy.kuro.util.dp
import com.kozy.kuro.util.gridSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Search tab: debounced suggestions, full results grid, recent searches and genre shortcuts. */
class SearchFragment : Fragment(R.layout.fragment_search) {

    private val repo get() = ServiceLocator.repository
    private fun prefs() = KuroPrefs.get(requireContext())

    private lateinit var input: EditText
    private lateinit var clear: ImageView
    private lateinit var landing: View
    private lateinit var recentSection: View
    private lateinit var recentGroup: ChipGroup
    private lateinit var genreGroup: ChipGroup
    private lateinit var suggestions: View
    private lateinit var suggestionsContainer: LinearLayout
    private lateinit var resultsWrap: View
    private lateinit var resultsTitle: TextView
    private lateinit var resultsGrid: RecyclerView
    private lateinit var loading: View
    private lateinit var noResults: View
    private lateinit var noResultsHint: TextView

    private val results = mutableListOf<AnimeCard>()
    private var resultsAdapter: AnimeCardAdapter? = null
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var activeQuery = ""
    private var genresLoaded = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        input = view.findViewById(R.id.search_input)
        clear = view.findViewById(R.id.search_clear)
        landing = view.findViewById(R.id.search_landing)
        recentSection = view.findViewById(R.id.search_recent_section)
        recentGroup = view.findViewById(R.id.search_recent_group)
        genreGroup = view.findViewById(R.id.search_genre_group)
        suggestions = view.findViewById(R.id.search_suggestions)
        suggestionsContainer = view.findViewById(R.id.search_suggestions_container)
        resultsWrap = view.findViewById(R.id.search_results_wrap)
        resultsTitle = view.findViewById(R.id.search_results_title)
        resultsGrid = view.findViewById(R.id.search_results_grid)
        loading = view.findViewById(R.id.search_loading)
        noResults = view.findViewById(R.id.search_no_results)
        noResultsHint = view.findViewById(R.id.search_no_results_hint)

        resultsAdapter = AnimeCardAdapter(results, grid = true) { card ->
            startActivity(DetailActivity.intent(requireContext(), card.id))
        }
        resultsGrid.layoutManager = GridLayoutManager(requireContext(), 3)
        resultsGrid.gridSpacing(16)
        resultsGrid.adapter = resultsAdapter

        view.findViewById<View>(R.id.search_clear_recent).setOnClickListener {
            prefs().clearRecentSearches()
            populateRecents()
        }
        view.findViewById<View>(R.id.search_back).setOnClickListener {
            hideKeyboard()
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        clear.setOnClickListener {
            if (input.text.isNullOrEmpty()) hideKeyboard() else input.setText("")
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                onQueryChanged(s?.toString().orEmpty())
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO
            ) {
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) performSearch(q)
                true
            } else {
                false
            }
        }

        showLanding()
        ensureGenres()
    }

    override fun onResume() {
        super.onResume()
        if (view != null && input.text.isNullOrBlank()) {
            populateRecents()
            ensureGenres()
        }
    }

    override fun onDestroyView() {
        suggestionJob?.cancel()
        searchJob?.cancel()
        suggestionJob = null
        searchJob = null
        super.onDestroyView()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden && view != null) hideKeyboard()
    }

    // ---------------------------------------------------------- text flow

    private fun onQueryChanged(raw: String) {
        if (view == null) return
        val q = raw.trim()
        // Cancel any in-flight suggestion/search request before changing state.
        suggestionJob?.cancel()
        suggestionJob = null
        searchJob?.cancel()
        searchJob = null
        activeQuery = q
        clear.visibility = if (raw.isEmpty()) View.GONE else View.VISIBLE
        if (q.length < 2) {
            showLanding()
            return
        }
        landing.visibility = View.GONE
        resultsWrap.visibility = View.GONE
        loading.visibility = View.GONE
        noResults.visibility = View.GONE
        suggestions.visibility = View.VISIBLE
        renderSuggestionLoading(q)
        suggestionJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(260L)
            val list = try {
                repo.suggest(q)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            if (activeQuery != q || view == null) return@launch
            renderSuggestions(q, list.take(8))
        }
    }

    private fun buildSearchAllRow(ctx: Context, query: String): TextView =
        TextView(ctx).apply {
            text = "Search all results for “$query”  →"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            textSize = 14f
            typeface = ResourcesCompat.getFont(ctx, R.font.geist_semibold)
            setPadding(0, ctx.dp(10), 0, ctx.dp(10))
            isClickable = true
            setOnClickListener { performSearch(query) }
        }

    private fun renderSuggestionLoading(query: String) {
        if (view == null) return
        val ctx = requireContext()
        suggestionsContainer.removeAllViews()
        suggestionsContainer.addView(buildSearchAllRow(ctx, query))
        val loadingRow = TextView(ctx).apply {
            text = "Searching suggestions…"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            textSize = 13f
            setPadding(0, ctx.dp(8), 0, ctx.dp(8))
        }
        suggestionsContainer.addView(loadingRow)
    }

    private fun renderSuggestions(query: String, list: List<AnimeCard>) {
        if (!isAdded || view == null) return
        val ctx = requireContext()
        suggestionsContainer.removeAllViews()
        suggestionsContainer.addView(buildSearchAllRow(ctx, query))
        if (list.isEmpty()) {
            val hint = TextView(ctx)
            hint.text = "No quick matches. Tap above to search for “$query”."
            hint.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            hint.textSize = 13f
            hint.setPadding(0, ctx.dp(10), 0, ctx.dp(10))
            hint.setOnClickListener { performSearch(query) }
            suggestionsContainer.addView(hint)
            return
        }
        val inflater = LayoutInflater.from(ctx)
        for (card in list) {
            val row = inflater.inflate(R.layout.item_search_suggestion, suggestionsContainer, false)
            ImageLoader.load(row.findViewById<ShapeableImageView>(R.id.sug_image), card.image)
            row.findViewById<TextView>(R.id.sug_title).text = card.title
            val meta = listOfNotNull(
                Format.meta(card.type, card.year, card.episodes).takeIf { it.isNotBlank() },
                Format.score(card.score).takeIf { it.isNotEmpty() }?.let { "★ $it" },
            ).joinToString(" · ")
            row.findViewById<TextView>(R.id.sug_meta).text = meta
            row.setOnClickListener {
                hideKeyboard()
                prefs().addRecentSearch(query)
                startActivity(DetailActivity.intent(ctx, card.id))
            }
            suggestionsContainer.addView(row)
        }
    }

    private fun performSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty() || view == null) return
        suggestionJob?.cancel()
        suggestionJob = null
        searchJob?.cancel()
        hideKeyboard()
        val store = KuroPrefs.get(requireContext())
        store.addRecentSearch(q)
        activeQuery = q
        landing.visibility = View.GONE
        suggestions.visibility = View.GONE
        resultsWrap.visibility = View.VISIBLE
        noResults.visibility = View.GONE
        loading.visibility = View.VISIBLE
        resultsTitle.text = "SEARCHING FOR “${q.uppercase(Locale.US)}”"
        results.clear()
        resultsAdapter?.notifyDataSetChanged()
        resultsGrid.scrollToPosition(0)
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val list = repo.search(q)
                if (activeQuery != q || view == null) return@launch
                loading.visibility = View.GONE
                results.clear()
                results.addAll(list)
                resultsAdapter?.notifyDataSetChanged()
                resultsGrid.scrollToPosition(0)
                if (list.isEmpty()) {
                    noResults.visibility = View.VISIBLE
                    noResultsHint.text = "Nothing matched “$q”. Try a shorter title or a different spelling."
                    resultsTitle.text = "NO RESULTS FOR “${q.uppercase(Locale.US)}”"
                } else {
                    noResults.visibility = View.GONE
                    resultsTitle.text = "RESULTS FOR “${q.uppercase(Locale.US)}” · ${list.size}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (activeQuery != q || view == null) return@launch
                loading.visibility = View.GONE
                results.clear()
                resultsAdapter?.notifyDataSetChanged()
                noResults.visibility = View.VISIBLE
                noResultsHint.text = "Search failed — ${e.message ?: "check your connection"}."
                resultsTitle.text = "SEARCH FAILED"
            }
        }
    }

    // ----------------------------------------------------------- landing

    private fun showLanding() {
        if (view == null) return
        landing.visibility = View.VISIBLE
        suggestions.visibility = View.GONE
        suggestionsContainer.removeAllViews()
        resultsWrap.visibility = View.GONE
        loading.visibility = View.GONE
        noResults.visibility = View.GONE
        resultsTitle.text = ""
        if (results.isNotEmpty()) {
            results.clear()
            resultsAdapter?.notifyDataSetChanged()
        }
        populateRecents()
    }

    private fun populateRecents() {
        val terms = prefs().recentSearches()
        recentSection.visibility = if (terms.isEmpty()) View.GONE else View.VISIBLE
        recentGroup.removeAllViews()
        for (term in terms) {
            val chip = recentGroup.addAction(term, term)
            chip.setOnClickListener {
                input.setText(term)
                input.setSelection(term.length)
                performSearch(term)
            }
        }
    }

    private fun ensureGenres() {
        if (genresLoaded) return
        val cached = repo.cachedHome()
        if (cached != null && cached.genres.isNotEmpty()) {
            genresLoaded = true
            buildGenreChips(cached.genres)
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val home = repo.home()
                if (!isAdded) return@launch
                genresLoaded = true
                buildGenreChips(home.genres)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    private fun buildGenreChips(list: List<Genre>) {
        if (view == null) return
        genreGroup.removeAllViews()
        for (genre in list) {
            val chip = genreGroup.addAction(genre.name, genre.id)
            chip.setOnClickListener {
                (activity as? BrowseNavigator)?.openBrowse("trending", listOf(genre.id))
            }
        }
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
    }
}
