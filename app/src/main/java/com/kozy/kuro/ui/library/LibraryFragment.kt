package com.kozy.kuro.ui.library

import android.content.Intent
import android.graphics.Color
import android.net.Uri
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
import com.kozy.kuro.data.RavokResolver
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.data.Updater
import com.kozy.kuro.data.isPlayable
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
        view.findViewById<View>(R.id.lib_credits).setOnClickListener { showCredits() }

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

    /** Credits and official links for KURO, the developer and the bot. */
    private fun showCredits() {
        val ctx = requireContext()
        val links = listOf(
            "Developer profile · github.com/KozyPy" to "https://github.com/KozyPy",
            "Official Telegram channel · @KuroOfflical" to "https://t.me/KuroOfflical",
            "Telegram bot · @kuroManagerBot" to "https://t.me/kuroManagerBot",
            "Instagram · @prathmesh.sys" to "https://www.instagram.com/prathmesh.sys/",
            "KURO website" to "https://kozypy.github.io/kuro-android/",
            "KURO source code · GitHub" to "https://github.com/KozyPy/kuro-android",
        )
        val version = Updater.installedVersionName(ctx)
        MaterialAlertDialogBuilder(ctx)
            .setTitle("KURO Credits · v$version")
            .setMessage("Developed by KozyPy. Thanks for using KURO!\n\nTap a link to open it:")
            .setItems(links.map { it.first }.toTypedArray()) { _, which ->
                openExternal(links[which].second)
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            Toast.makeText(requireContext(), url, Toast.LENGTH_LONG).show()
        }
    }

    private fun onDownloadAction(task: DownloadTask) {
        val ctx = requireContext()
        when (task.status) {
            DownloadManager.STATUS_QUEUED, DownloadManager.STATUS_DOWNLOADING -> {
                DownloadManager.cancel(ctx, task.id)
            }
            DownloadManager.STATUS_FAILED -> retryDownload(task)
            DownloadManager.STATUS_COMPLETED -> openLocal(task)
        }
    }

    /**
     * Retries a failed download. Stream URLs are often time-limited or tied to
     * a session, so fetch a fresh URL for the same source before falling back
     * to the stored one.
     */
    private fun retryDownload(task: DownloadTask) {
        val ctx = requireContext()
        val animeId = task.animeId
        if (animeId.isNullOrBlank()) {
            enqueueRetry(
                task, task.direct, task.referer, task.subtitles.orEmpty(), task.server, task.sourceId,
                resume = task.kind.equals("mp4", ignoreCase = true),
            )
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            var direct = task.direct
            var referer = task.referer
            var subtitles = task.subtitles.orEmpty()
            var server = task.server
            var sourceId = task.sourceId
            var resume = task.kind.equals("mp4", ignoreCase = true)
            try {
                val res = ServiceLocator.repository.stream(animeId, task.episode, task.audioKey)
                val fresh = res.sources.firstOrNull { it.id == task.sourceId }
                    ?: res.sources.firstOrNull { it.server == task.server }
                    ?: res.sources.firstOrNull { it.kind.equals(task.kind, ignoreCase = true) && it.isPlayable() }
                if (fresh != null && fresh.isPlayable()) {
                    val freshUrl = RavokResolver.resolveUrl(fresh)
                    if (freshUrl.isNotBlank()) {
                        // Only resume partial bytes when it's still the same source.
                        resume = resume && fresh.id == task.sourceId
                        direct = freshUrl
                        referer = null
                        subtitles = fresh.subtitles
                        server = fresh.server.ifBlank { fresh.id }
                        sourceId = fresh.id
                    }
                }
            } catch (_: Throwable) {
                // API unreachable: fall back to the stored URL.
            }
            val finalDirect = direct
            if (finalDirect.isNullOrBlank()) {
                Toast.makeText(ctx, "Source expired — open the episode to download again", Toast.LENGTH_SHORT)
                    .show()
                return@launch
            }
            enqueueRetry(task, finalDirect, referer, subtitles, server, sourceId, resume)
            Toast.makeText(ctx, "Retrying download", Toast.LENGTH_SHORT).show()
        }
    }

    private fun enqueueRetry(
        task: DownloadTask,
        direct: String?,
        referer: String?,
        subtitles: List<com.kozy.kuro.data.SubtitleTrack>,
        server: String?,
        sourceId: String?,
        resume: Boolean,
    ) {
        DownloadManager.enqueue(
            requireContext(),
            DownloadRequest(
                id = task.id,
                animeId = task.animeId,
                title = task.title,
                poster = task.poster,
                episode = task.episode,
                audioKey = task.audioKey,
                audioLabel = task.audioLabel,
                server = server,
                sourceId = sourceId,
                kind = task.kind,
                direct = direct,
                referer = referer,
                subtitles = subtitles,
                resume = resume,
            ),
        )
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
