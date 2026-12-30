package com.kozy.kuro.ui.library

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kozy.kuro.R
import com.kozy.kuro.data.DownloadManager
import com.kozy.kuro.data.DownloadRequest
import com.kozy.kuro.data.DownloadTask
import com.kozy.kuro.data.KuroPrefs
import com.kozy.kuro.data.Updater
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.ui.main.BrowseNavigator
import com.kozy.kuro.ui.player.PlayerActivity
import com.kozy.kuro.ui.update.UpdatePrompt
import com.kozy.kuro.util.gridSpacing
import kotlinx.coroutines.launch
import java.io.File

/** Library tab: saved watchlist (grid) + offline downloads with progress. */
class LibraryFragment : Fragment(R.layout.fragment_library) {

    private lateinit var tabWatchlist: TextView
    private lateinit var tabDownloads: TextView
    private lateinit var watchlistGrid: RecyclerView
    private lateinit var watchlistEmpty: View
    private lateinit var downloadsList: RecyclerView
    private lateinit var downloadsEmpty: View
    private lateinit var downloadsAdapter: DownloadsAdapter

    private var showingWatchlist = true
    private var watchlistItems: List<com.kozy.kuro.data.AnimeCard> = emptyList()
    private var downloadsAreEmpty = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tabWatchlist = view.findViewById(R.id.lib_tab_watchlist)
        tabDownloads = view.findViewById(R.id.lib_tab_downloads)
        watchlistGrid = view.findViewById(R.id.lib_watchlist_grid)
        watchlistEmpty = view.findViewById(R.id.lib_watchlist_empty)
        downloadsList = view.findViewById(R.id.lib_downloads_list)
        downloadsEmpty = view.findViewById(R.id.lib_downloads_empty)

        watchlistGrid.layoutManager = GridLayoutManager(requireContext(), 3)
        watchlistGrid.gridSpacing(16)
        downloadsList.layoutManager = LinearLayoutManager(requireContext())

        downloadsAdapter = DownloadsAdapter(
            onClick = { task -> if (task.status == DownloadManager.STATUS_COMPLETED) openLocal(task) },
            onAction = { task -> onDownloadAction(task) },
            onDelete = { task -> confirmDelete(task) },
        )
        downloadsList.adapter = downloadsAdapter

        tabWatchlist.setOnClickListener { switchTab(true) }
        tabDownloads.setOnClickListener { switchTab(false) }
        view.findViewById<View>(R.id.lib_explore_btn).setOnClickListener {
            (activity as? BrowseNavigator)?.openBrowse("trending", emptyList())
        }
        view.findViewById<TextView>(R.id.lib_update_label).text =
            "v${Updater.installedVersionName(requireContext())} · Update"
        view.findViewById<View>(R.id.lib_check_update).setOnClickListener {
            (activity as? AppCompatActivity)?.let { UpdatePrompt.checkManually(it) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                DownloadManager.tasks.collect { list ->
                    downloadsAreEmpty = list.isEmpty()
                    downloadsAdapter.submit(list)
                    if (view != null) applyTabVisibility()
                }
            }
        }
        switchTab(true)
    }

    override fun onResume() {
        super.onResume()
        if (view != null && showingWatchlist) refreshWatchlist()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null && showingWatchlist) refreshWatchlist()
    }

    private fun switchTab(watchlist: Boolean) {
        showingWatchlist = watchlist
        val activeText = ContextCompat.getColor(requireContext(), R.color.bg)
        val idleText = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        if (watchlist) {
            tabWatchlist.setBackgroundResource(R.drawable.bg_pill_white)
            tabWatchlist.setTextColor(activeText)
            tabDownloads.setBackgroundColor(Color.TRANSPARENT)
            tabDownloads.setTextColor(idleText)
            refreshWatchlist()
        } else {
            tabDownloads.setBackgroundResource(R.drawable.bg_pill_white)
            tabDownloads.setTextColor(activeText)
            tabWatchlist.setBackgroundColor(Color.TRANSPARENT)
            tabWatchlist.setTextColor(idleText)
            applyTabVisibility()
        }
    }

    private fun refreshWatchlist() {
        val list = KuroPrefs.get(requireContext()).watchlist()
        watchlistItems = list
        watchlistGrid.adapter = com.kozy.kuro.ui.adapters.AnimeCardAdapter(list, grid = true) { card ->
            startActivity(DetailActivity.intent(requireContext(), card.id))
        }
        applyTabVisibility()
    }

    private fun applyTabVisibility() {
        if (showingWatchlist) {
            watchlistGrid.visibility = if (watchlistItems.isEmpty()) View.GONE else View.VISIBLE
            watchlistEmpty.visibility = if (watchlistItems.isEmpty()) View.VISIBLE else View.GONE
            downloadsList.visibility = View.GONE
            downloadsEmpty.visibility = View.GONE
        } else {
            watchlistGrid.visibility = View.GONE
            watchlistEmpty.visibility = View.GONE
            downloadsList.visibility = if (downloadsAreEmpty) View.GONE else View.VISIBLE
            downloadsEmpty.visibility = if (downloadsAreEmpty) View.VISIBLE else View.GONE
        }
    }

    private fun onDownloadAction(task: DownloadTask) {
        val ctx = requireContext()
        when (task.status) {
            DownloadManager.STATUS_QUEUED, DownloadManager.STATUS_DOWNLOADING -> {
                DownloadManager.cancel(ctx, task.id)
            }
            DownloadManager.STATUS_FAILED -> {
                val direct = task.direct
                if (direct.isNullOrBlank()) {
                    Toast.makeText(ctx, "Source expired — open the episode to download again", Toast.LENGTH_SHORT)
                        .show()
                    return
                }
                DownloadManager.enqueue(
                    ctx,
                    DownloadRequest(
                        id = task.id,
                        animeId = task.animeId,
                        title = task.title,
                        poster = task.poster,
                        episode = task.episode,
                        audioKey = task.audioKey,
                        audioLabel = task.audioLabel,
                        server = task.server,
                        sourceId = task.sourceId,
                        kind = task.kind,
                        direct = direct,
                        referer = task.referer,
                        subtitles = task.subtitles.orEmpty(),
                    ),
                )
            }
            DownloadManager.STATUS_COMPLETED -> openLocal(task)
        }
    }

    private fun openLocal(task: DownloadTask) {
        val path = task.file ?: return
        if (!File(path).exists()) {
            Toast.makeText(requireContext(), "File missing — delete it and download again", Toast.LENGTH_SHORT).show()
            return
        }
        PlayerActivity.openLocal(
            context = requireContext(),
            animeId = task.animeId ?: "offline",
            title = task.title ?: "Offline",
            poster = task.poster ?: "",
            episode = task.episode,
            audioKey = task.audioKey,
            totalEpisodes = 1,
            localFile = path,
            subtitles = task.localSubtitles.orEmpty(),
        )
    }

    private fun confirmDelete(task: DownloadTask) {
        val ctx = requireContext()
        val name = "${task.title?.takeIf { it.isNotBlank() } ?: "Episode"} · EP ${task.episode}"
        val fromGallery = if (task.galleryUri != null) " and from your gallery" else ""
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Delete download?")
            .setMessage("“$name” will be removed from Kuro$fromGallery.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> DownloadManager.delete(ctx, task.id) }
            .show()
    }
}
