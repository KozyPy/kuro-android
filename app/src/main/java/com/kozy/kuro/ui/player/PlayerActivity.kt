package com.kozy.kuro.ui.player

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.kozy.kuro.R
import com.kozy.kuro.data.AudioMode
import com.kozy.kuro.data.AudioTab
import com.kozy.kuro.data.DownloadManager
import com.kozy.kuro.data.DownloadRequest
import com.kozy.kuro.data.DownloadTask
import com.kozy.kuro.data.EpisodeInfo
import com.kozy.kuro.data.KuroPrefs
import com.kozy.kuro.data.LocalSubtitle
import com.kozy.kuro.data.PrefsStore
import com.kozy.kuro.data.RavokResolver
import com.kozy.kuro.data.ServiceLocator
import com.kozy.kuro.data.SkipRange
import com.kozy.kuro.data.StreamResponse
import com.kozy.kuro.data.StreamSource
import com.kozy.kuro.data.isPlayable
import com.kozy.kuro.ui.adapters.DownloadSourceRow
import com.kozy.kuro.ui.adapters.EpisodeCellAdapter
import com.kozy.kuro.util.Format
import com.kozy.kuro.util.addChoice
import com.kozy.kuro.util.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** Custom ExoPlayer screen: gestures, skip intro/outro, source fallback, audio/server/CC/download sheets. */
class PlayerActivity : AppCompatActivity() {

    private val repo get() = ServiceLocator.repository
    private lateinit var prefs: PrefsStore

    private lateinit var playerView: PlayerView
    private lateinit var playerTouch: View
    private lateinit var seekLeft: View
    private lateinit var seekRight: View
    private lateinit var buffering: View
    private lateinit var btnCenterPlay: ImageView
    private lateinit var topScrim: View
    private lateinit var topBar: View
    private lateinit var bottomScrim: View
    private lateinit var bottomBar: View
    private lateinit var watermark: View
    private lateinit var btnBack: ImageView
    private lateinit var btnRotate: ImageView
    private lateinit var btnDownload: ImageView
    private lateinit var btnEpisodes: ImageView
    private lateinit var btnSettings: ImageView
    private lateinit var txtTitle: TextView
    private lateinit var txtSubtitle: TextView
    private lateinit var skipPill: View
    private lateinit var txtSkip: TextView
    private lateinit var nextUpCard: View
    private lateinit var txtNextUpTitle: TextView
    private lateinit var txtNextCountdown: TextView
    private lateinit var btnNextCancel: View
    private lateinit var btnNextPlay: View
    private lateinit var txtPosition: TextView
    private lateinit var txtDuration: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlayPause: ImageView
    private lateinit var btnPrev: ImageView
    private lateinit var btnNext: ImageView
    private lateinit var btnSeekBack: ImageView
    private lateinit var btnSeekFwd: ImageView
    private lateinit var btnPip: ImageView
    private lateinit var btnLanguage: View
    private lateinit var txtLanguage: TextView
    private lateinit var btnServers: View
    private lateinit var txtServer: TextView
    private lateinit var btnCc: ImageView
    private lateinit var btnQuality: View
    private lateinit var txtQuality: TextView
    private lateinit var btnSpeed: View
    private lateinit var txtSpeed: TextView
    private lateinit var loadingOverlay: View
    private lateinit var txtLoading: TextView
    private lateinit var errorOverlay: View
    private lateinit var txtError: TextView
    private lateinit var btnRetry: View
    private lateinit var btnChangeServer: View

    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null

    private var animeId = ""
    private var animeTitle = "Anime"
    private var posterUrl = ""
    private var currentEp = 1
    private var totalEpisodes = 1
    private var currentAudioKey: String = AudioMode.SUB
    private var initialPositionMs = 0L
    private var localFile: String? = null
    private var localSubtitles: List<LocalSubtitle> = emptyList()
    private val isLocal: Boolean get() = !localFile.isNullOrBlank()

    private var currentStream: StreamResponse? = null
    private var currentSource: StreamSource? = null
    private var detail: com.kozy.kuro.data.AnimeDetail? = null
    private var streamJob: Job? = null
    private var detailJob: Job? = null
    private var playJob: Job? = null
    private var nextCountdownJob: Job? = null
    private var streamToken = 0
    private var episodeNumbers: List<Int> = emptyList()
    private val failedSourceIds = mutableSetOf<String>()

    private var seekOnReadyMs = 0L
    private var seekApplied = false
    private var controlsVisible = true
    private var userSeeking = false
    private var playbackEnded = false
    private var resumeOnStart = false
    private var lastTextSelectionKey = ""
    private var desiredAudioLanguage = ""
    private var lastAudioSelectionKey = ""
    private var activeSkipRange: SkipRange? = null
    private var qualityCap: Int? = null
    private var pendingDownloadRequest: DownloadRequest? = null
    private var inPip = false
    private var nextUpHiddenForPip = false
    private var pipReceiverRegistered = false
    private lateinit var gestures: GestureDetector
    private val handler = Handler(Looper.getMainLooper())

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_PIP_TOGGLE) {
                togglePlayPause()
                updatePipParams()
            }
        }
    }

    private val hideControlsRunnable = Runnable {
        if (player?.isPlaying == true && nextUpCard.visibility != View.VISIBLE) {
            controlsVisible = false
            updateControls()
        }
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val req = pendingDownloadRequest
        pendingDownloadRequest = null
        if (req != null) {
            if (granted) {
                DownloadManager.enqueue(this, req)
                Toast.makeText(this, "Download started · EP ${req.episode}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Storage permission is needed to save MP4 to the gallery", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val exo = player ?: return
            val stateName = when (playbackState) {
                Player.STATE_IDLE -> "IDLE"
                Player.STATE_BUFFERING -> "BUFFERING"
                Player.STATE_READY -> "READY"
                Player.STATE_ENDED -> "ENDED"
                else -> "UNKNOWN"
            }
            android.util.Log.d("KuroPlayer", "Playback state changed: $stateName")
            testPlaybackState = playbackState
            
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (loadingOverlay.visibility != View.VISIBLE && errorOverlay.visibility != View.VISIBLE) {
                        buffering.visibility = View.VISIBLE
                    }
                }
                Player.STATE_READY -> {
                    android.util.Log.d("KuroPlayer", "Player is READY - starting playback")
                    buffering.visibility = View.GONE
                    loadingOverlay.visibility = View.GONE
                    errorOverlay.visibility = View.GONE
                    playbackEnded = false
                    if (!seekApplied) {
                        seekApplied = true
                        if (seekOnReadyMs > 0L) {
                            android.util.Log.d("KuroPlayer", "Seeking to resume position: ${seekOnReadyMs}ms")
                            exo.seekTo(seekOnReadyMs)
                        }
                    }
                    applyAudioSelection(false)
                    applyTextSelection(false)
                    updatePlayPauseUi()
                    updateProgressUi()
                    updateControls()
                    scheduleHide()
                }
                Player.STATE_ENDED -> {
                    buffering.visibility = View.GONE
                    onPlaybackEnded()
                }
                Player.STATE_IDLE -> {
                    android.util.Log.w("KuroPlayer", "Player is IDLE - may need to prepare()")
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val exo = player ?: return
            android.util.Log.d("KuroPlayer", "IsPlaying changed: $isPlaying")
            if (!isPlaying && exo.playbackState != Player.STATE_ENDED) {
                controlsVisible = true
                handler.removeCallbacks(hideControlsRunnable)
            }
            updatePlayPauseUi()
            updateControls()
            if (isPlaying) scheduleHide()
        }

        override fun onTracksChanged(tracks: Tracks) {
            applyAudioSelection(false)
            applyTextSelection(false)
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            updatePipParams()
        }

        override fun onPlayerError(error: PlaybackException) {
            android.util.Log.e("KuroPlayer", "Player error: ${error.errorCode}, ${error.message}", error)
            testLastError = error.message?.takeIf { it.isNotBlank() } ?: "PlaybackException(${error.errorCode})"
            Toast.makeText(
                this@PlayerActivity,
                "Playback error: ${error.message?.takeIf { it.isNotBlank() } ?: "Unknown error"}",
                Toast.LENGTH_LONG,
            ).show()
            onPlaybackError(error)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = KuroPrefs.get(this)
        animeId = intent.getStringExtra(EXTRA_ID).orEmpty()
        animeTitle = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "Anime"
        posterUrl = intent.getStringExtra(EXTRA_POSTER).orEmpty()
        currentEp = max(1, intent.getIntExtra(EXTRA_EPISODE, 1))
        totalEpisodes = max(1, intent.getIntExtra(EXTRA_TOTAL_EPISODES, 1))
        currentAudioKey = intent.getStringExtra(EXTRA_AUDIO_KEY)?.takeIf { it.isNotBlank() } ?: AudioMode.SUB
        initialPositionMs = intent.getLongExtra(EXTRA_POSITION_MS, 0L).coerceAtLeast(0L)
        localFile = intent.getStringExtra(EXTRA_LOCAL_FILE)?.takeIf { it.isNotBlank() }
        localSubtitles = readLocalSubtitles(intent)
        seekOnReadyMs = initialPositionMs
        episodeNumbers = (1..totalEpisodes).toList()

        setContentView(R.layout.activity_player)
        bindViews()
        setupPlayer()
        setupUi()
        setupGestures()
        registerPipReceiver()
        observeTicks()
        applyOrientation()
        updateHeader()
        updateSpeedUi()
        updateQualityUi()
        applyCcTint()
        updateControls()

        if (isLocal) {
            bindOfflineUi()
            playLocalFile()
        } else {
            loadStream(currentEp, currentAudioKey, prefs.preferredSource(animeId), resumeAt = initialPositionMs)
            loadDetail()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!inPip) applyImmersive()
    }

    override fun onStart() {
        super.onStart()
        if (resumeOnStart) {
            resumeOnStart = false
            player?.play()
        }
    }

    override fun onStop() {
        super.onStop()
        val pipActive = inPip ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode)
        if (pipActive) {
            // Keep video playing when the activity is visible in the PiP window.
            saveProgress()
            return
        }
        resumeOnStart = player?.isPlaying == true
        player?.pause()
        saveProgress()
    }

    override fun onDestroy() {
        streamJob?.cancel()
        detailJob?.cancel()
        playJob?.cancel()
        nextCountdownJob?.cancel()
        if (pipReceiverRegistered) {
            try {
                unregisterReceiver(pipReceiver)
            } catch (_: Throwable) {
            }
            pipReceiverRegistered = false
        }
        handler.removeCallbacksAndMessages(null)
        saveProgress()
        playerView.player = null
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !inPip) applyImmersive()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !isFinishing && !inPip && player?.isPlaying == true &&
            loadingOverlay.visibility != View.VISIBLE &&
            errorOverlay.visibility != View.VISIBLE
        ) {
            enterPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (inPip) {
            handler.removeCallbacks(hideControlsRunnable)
            controlsVisible = false
            if (nextUpCard.visibility == View.VISIBLE) {
                nextUpHiddenForPip = true
                nextUpCard.visibility = View.GONE
            }
            updateControls()
            playerTouch.visibility = View.GONE
        } else {
            playerTouch.visibility = View.VISIBLE
            if (nextUpHiddenForPip) {
                nextUpHiddenForPip = false
                if (playbackEnded) nextUpCard.visibility = View.VISIBLE
            }
            controlsVisible = true
            updateControls()
            applyImmersive()
            scheduleHide()
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.player_view)
        playerTouch = findViewById(R.id.player_touch)
        seekLeft = findViewById(R.id.seek_left_indicator)
        seekRight = findViewById(R.id.seek_right_indicator)
        buffering = findViewById(R.id.player_buffering)
        btnCenterPlay = findViewById(R.id.btn_center_play)
        topScrim = findViewById(R.id.player_top_scrim)
        topBar = findViewById(R.id.player_top_bar)
        bottomScrim = findViewById(R.id.player_bottom_scrim)
        bottomBar = findViewById(R.id.player_bottom_bar)
        watermark = findViewById(R.id.player_watermark)
        btnBack = findViewById(R.id.btn_back)
        btnRotate = findViewById(R.id.btn_rotate)
        btnDownload = findViewById(R.id.btn_download)
        btnEpisodes = findViewById(R.id.btn_episodes)
        btnSettings = findViewById(R.id.btn_settings)
        txtTitle = findViewById(R.id.txt_player_title)
        txtSubtitle = findViewById(R.id.txt_player_subtitle)
        skipPill = findViewById(R.id.btn_skip_intro)
        txtSkip = findViewById(R.id.txt_skip)
        nextUpCard = findViewById(R.id.next_up_card)
        txtNextUpTitle = findViewById(R.id.txt_next_up_title)
        txtNextCountdown = findViewById(R.id.txt_next_countdown)
        btnNextCancel = findViewById(R.id.btn_next_cancel)
        btnNextPlay = findViewById(R.id.btn_next_play)
        txtPosition = findViewById(R.id.txt_player_position)
        txtDuration = findViewById(R.id.txt_player_duration)
        seekBar = findViewById(R.id.seek_player)
        btnPlayPause = findViewById(R.id.btn_play_pause)
        btnPrev = findViewById(R.id.btn_prev_episode)
        btnNext = findViewById(R.id.btn_next_episode)
        btnSeekBack = findViewById(R.id.btn_seek_back)
        btnSeekFwd = findViewById(R.id.btn_seek_fwd)
        btnPip = findViewById(R.id.btn_pip)
        btnLanguage = findViewById(R.id.btn_language)
        txtLanguage = findViewById(R.id.txt_btn_language)
        btnServers = findViewById(R.id.btn_servers)
        txtServer = findViewById(R.id.txt_btn_server)
        btnCc = findViewById(R.id.btn_cc)
        btnQuality = findViewById(R.id.btn_quality)
        txtQuality = findViewById(R.id.txt_btn_quality)
        btnSpeed = findViewById(R.id.btn_speed)
        txtSpeed = findViewById(R.id.txt_btn_speed)
        loadingOverlay = findViewById(R.id.player_loading)
        txtLoading = findViewById(R.id.txt_player_loading)
        errorOverlay = findViewById(R.id.player_error)
        txtError = findViewById(R.id.txt_player_error)
        btnRetry = findViewById(R.id.btn_retry)
        btnChangeServer = findViewById(R.id.btn_change_server)
    }

    private fun setupPlayer() {
        testPlaybackState = Player.STATE_IDLE
        testLastError = null
        val selector = DefaultTrackSelector(this)
        trackSelector = selector
        val exo = ExoPlayer.Builder(this).setTrackSelector(selector).build()
        exo.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        exo.addListener(playerListener)
        exo.setPlaybackSpeed(prefs.speed)
        exo.playWhenReady = true
        player = exo
        playerView.player = exo
        applyQualityCap()
        android.util.Log.d("KuroPlayer", "Player initialized and attached to PlayerView")
    }

    private fun setupUi() {
        btnBack.setOnClickListener { finish() }
        btnRotate.setOnClickListener {
            prefs.landscape = !prefs.landscape
            applyOrientation()
            scheduleHide()
        }
        btnDownload.setOnClickListener { showDownloadSheet() }
        btnEpisodes.setOnClickListener { showEpisodesSheet() }
        btnSettings.setOnClickListener { showSettingsSheet() }
        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnCenterPlay.setOnClickListener { togglePlayPause() }
        btnSeekBack.setOnClickListener { seekBy(-10_000L, null) }
        btnSeekFwd.setOnClickListener { seekBy(10_000L, null) }
        btnPip.setOnClickListener { enterPipMode() }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            btnPip.visibility = View.GONE
        }
        btnPrev.setOnClickListener { prevEpisodeNumber()?.let { playEpisode(it) } }
        btnNext.setOnClickListener { nextEpisodeNumber()?.let { playEpisode(it) } }
        btnLanguage.setOnClickListener { showAudioSheet() }
        btnServers.setOnClickListener { showAudioSheet() }
        btnCc.setOnClickListener { toggleCc() }
        btnQuality.setOnClickListener { showQualityDialog() }
        btnSpeed.setOnClickListener { showSpeedDialog() }
        skipPill.setOnClickListener {
            val range = activeSkipRange ?: return@setOnClickListener
            player?.seekTo((range.end * 1000.0).toLong())
            skipPill.visibility = View.GONE
            activeSkipRange = null
            scheduleHide()
        }
        btnNextPlay.setOnClickListener {
            val next = nextEpisodeNumber()
            cancelNextCountdown()
            if (next != null) playEpisode(next)
        }
        btnNextCancel.setOnClickListener { cancelNextCountdown() }
        btnRetry.setOnClickListener { retryPlayback() }
        btnChangeServer.setOnClickListener {
            errorOverlay.visibility = View.GONE
            showAudioSheet()
        }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                userSeeking = true
                val dur = player?.duration?.takeIf { it > 0 && it != C.TIME_UNSET } ?: return
                txtPosition.text = Format.time(dur * progress / 1000L)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                userSeeking = true
                handler.removeCallbacks(hideControlsRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val dur = player?.duration?.takeIf { it > 0 && it != C.TIME_UNSET }
                if (dur != null && seekBar != null) {
                    player?.seekTo(dur * seekBar.progress / 1000L)
                    if (player?.playbackState == Player.STATE_ENDED) player?.playWhenReady = true
                }
                userSeeking = false
                updateProgressUi()
                scheduleHide()
            }
        })
    }

    private fun setupGestures() {
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                toggleControls()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val half = playerTouch.width / 2
                if (e.x < half) {
                    seekBy(-10_000L, seekLeft)
                } else {
                    seekBy(10_000L, seekRight)
                }
                return true
            }
        })
        playerTouch.setOnTouchListener { _, event ->
            gestures.onTouchEvent(event)
            true
        }
    }

    private fun observeTicks() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    updateProgressUi()
                    delay(500L)
                }
            }
        }
    }

    private fun applyImmersive() {
        if (inPip) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    // ------------------------------------------------------- picture-in-picture

    private fun registerPipReceiver() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || pipReceiverRegistered) return
        ContextCompat.registerReceiver(
            this,
            pipReceiver,
            IntentFilter(ACTION_PIP_TOGGLE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        pipReceiverRegistered = true
    }

    private fun buildPipParams(): PictureInPictureParams {
        val size = player?.videoSize
        val ratio = if (size != null && size.width > 0 && size.height > 0) {
            val value = size.width.toFloat() / size.height.toFloat()
            when {
                value < 0.42f -> Rational(42, 100)
                value > 2.39f -> Rational(239, 100)
                else -> Rational(size.width, size.height)
            }
        } else {
            Rational(16, 9)
        }
        val playing = player?.isPlaying == true
        val label = if (playing) "Pause" else "Play"
        val toggleIntent = Intent(ACTION_PIP_TOGGLE).setPackage(packageName)
        val pending = PendingIntent.getBroadcast(
            this,
            0,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val action = RemoteAction(
            Icon.createWithResource(this, if (playing) R.drawable.ic_pause else R.drawable.ic_play),
            label,
            label,
            pending,
        )
        return PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .setActions(listOf(action))
            .build()
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isFinishing || isDestroyed) return
        try {
            setPictureInPictureParams(buildPipParams())
        } catch (_: Throwable) {
            // PiP is optional; never break playback if the device rejects params.
        }
    }

    private fun enterPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(this, "Pop-up play needs Android 8.0 or newer", Toast.LENGTH_SHORT).show()
            return
        }
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            Toast.makeText(this, "Pop-up play isn't supported on this device", Toast.LENGTH_SHORT).show()
            return
        }
        if (player == null) return
        if (loadingOverlay.visibility == View.VISIBLE || errorOverlay.visibility == View.VISIBLE) {
            Toast.makeText(this, "Wait for the video to load first", Toast.LENGTH_SHORT).show()
            return
        }
        if (isInPictureInPictureMode) return
        handler.removeCallbacks(hideControlsRunnable)
        val entered = try {
            enterPictureInPictureMode(buildPipParams())
        } catch (_: Throwable) {
            false
        }
        if (!entered) {
            Toast.makeText(this, "Couldn't open pop-up play", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyOrientation() {
        requestedOrientation = if (prefs.landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    // ------------------------------------------------------------ streaming

    private fun loadStream(episode: Int, audioKey: String, preferredSource: String?, resumeAt: Long) {
        if (isLocal) return
        streamToken++
        val token = streamToken
        streamJob?.cancel()
        playJob?.cancel()
        cancelNextCountdown()
        currentAudioKey = audioKey
        currentEp = episode
        currentStream = null
        currentSource = null
        playbackEnded = false
        failedSourceIds.clear()
        seekOnReadyMs = resumeAt.coerceAtLeast(0L)
        seekApplied = false
        prefs.setPreferredLang(animeId, audioKey)
        showLoading("Finding the best stream…")
        updateHeader()
        updateNavButtons()
        streamJob = lifecycleScope.launch {
            try {
                android.util.Log.d("KuroPlayer", "Loading stream: id=$animeId, ep=$episode, audio=$audioKey")
                val res = repo.stream(animeId, episode, audioKey)
                if (token != streamToken) return@launch
                android.util.Log.d("KuroPlayer", "Stream loaded: ${res.sources.size} sources")
                if (res.sources.isEmpty()) {
                    android.util.Log.w("KuroPlayer", "No sources found!")
                    Toast.makeText(this@PlayerActivity, "No sources found for this episode", Toast.LENGTH_LONG).show()
                    if (!AudioMode.isSub(audioKey)) {
                        Toast.makeText(
                            this@PlayerActivity,
                            "${AudioMode.label(audioKey)} isn't available — switched to SUB",
                            Toast.LENGTH_LONG,
                        ).show()
                        loadStream(episode, AudioMode.SUB, null, resumeAt)
                    } else {
                        showError("No playable sources found for this episode yet.")
                    }
                    return@launch
                }
                currentStream = res
                val source = res.sources.firstOrNull { it.id == preferredSource && it.isPlayable() }
                    ?: res.sources.firstOrNull { it.isPlayable() }
                if (source == null) {
                    android.util.Log.w("KuroPlayer", "No playable source found!")
                    Toast.makeText(this@PlayerActivity, "No playable source found", Toast.LENGTH_LONG).show()
                    showError("No playable source found for this episode.")
                    return@launch
                }
                android.util.Log.d("KuroPlayer", "Playing source: ${source.server} (${source.kind})")
                playSource(source, resumeAt = seekOnReadyMs, isFallback = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (token != streamToken) return@launch
                android.util.Log.e("KuroPlayer", "Stream load error", e)
                showError(e.message?.takeIf { it.isNotBlank() } ?: "Could not load this episode.")
            }
        }
    }

    private fun loadDetail() {
        if (isLocal || animeId.isBlank()) return
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            try {
                val d = repo.anime(animeId)
                detail = d
                if (d.title.isNotBlank()) animeTitle = d.title
                if (d.poster.isNotBlank()) posterUrl = d.poster
                val fromDetail = if (d.episodes.isNotEmpty()) {
                    d.episodes.map { it.number }.filter { it > 0 }.distinct().sorted()
                } else {
                    (1..max(d.totalEpisodes, currentEp)).toList()
                }
                episodeNumbers = (fromDetail + currentEp).distinct().sorted()
                totalEpisodes = max(max(d.totalEpisodes, episodeNumbers.size), currentEp)
                updateHeader()
                updateNavButtons()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal: the player keeps working with the passed-in metadata.
            }
        }
    }

    private fun playLocalFile() {
        val path = localFile ?: return
        val file = File(path)
        if (!file.exists()) {
            showError("This downloaded file is missing from storage.")
            return
        }
        val exo = player ?: return
        playJob?.cancel()
        currentSource = null
        loadingOverlay.visibility = View.GONE
        errorOverlay.visibility = View.GONE
        playerView.visibility = View.VISIBLE
        seekOnReadyMs = 0L
        seekApplied = false
        lastTextSelectionKey = ""
        desiredAudioLanguage = ""
        lastAudioSelectionKey = ""
        clearAudioOverride()
        val builder = MediaItem.Builder().setUri(Uri.fromFile(file))
        val subs = localSubtitles
            .filter { it.path.isNotBlank() && File(it.path).exists() }
            .map { sub ->
                val isVtt = sub.path.endsWith(".vtt", ignoreCase = true)
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(sub.path)))
                    .setMimeType(if (isVtt) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(sub.lang.ifBlank { "en" }.lowercase(Locale.US))
                    .setLabel(sub.label.ifBlank { "Subtitles" })
                    .build()
            }
        if (subs.isNotEmpty()) builder.setSubtitleConfigurations(subs)
        exo.setMediaItem(builder.build())
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun bindOfflineUi() {
        btnDownload.visibility = View.GONE
        btnEpisodes.visibility = View.GONE
        btnLanguage.visibility = View.GONE
        btnServers.visibility = View.GONE
        btnPrev.visibility = View.GONE
        btnNext.visibility = View.GONE
        // Offline downloads keep their subtitles inside Kuro, so leave CC available when present.
        btnCc.visibility = if (localSubtitles.any { it.path.isNotBlank() && File(it.path).exists() }) {
            View.VISIBLE
        } else {
            View.GONE
        }
        btnQuality.visibility = View.GONE
    }

    private fun playSource(source: StreamSource, resumeAt: Long, isFallback: Boolean) {
        val exo = player ?: run {
            android.util.Log.e("KuroPlayer", "playSource called but player is null!")
            Toast.makeText(this, "Player error - please restart", Toast.LENGTH_LONG).show()
            return
        }
        android.util.Log.d("KuroPlayer", "playSource: ${source.server} (${source.kind}), resumeAt=$resumeAt, isFallback=$isFallback")

        currentSource = source
        seekOnReadyMs = resumeAt.coerceAtLeast(0L)
        seekApplied = false
        lastTextSelectionKey = ""
        desiredAudioLanguage = source.language?.takeIf { it.isNotBlank() }
            ?: AudioMode.languageOfKey(currentAudioKey)
        lastAudioSelectionKey = ""
        applyPreferredAudioLanguage(desiredAudioLanguage)
        activeSkipRange = null
        skipPill.visibility = View.GONE
        cancelNextCountdown()
        playbackEnded = false
        playerView.visibility = View.VISIBLE
        errorOverlay.visibility = View.GONE
        if (source.resolver == "ravok") {
            showLoading("Connecting stream…")
        } else {
            loadingOverlay.visibility = View.GONE
            buffering.visibility = View.VISIBLE
        }

        // Show toast to confirm playback is starting
        if (!isFallback) {
            Toast.makeText(this, "Playing from ${source.server.ifBlank { source.id }}", Toast.LENGTH_SHORT).show()
        }

        playJob?.cancel()
        playJob = lifecycleScope.launch {
            val playableUrl = try {
                RavokResolver.resolveUrl(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (currentSource !== source) return@launch
                android.util.Log.e("KuroPlayer", "Could not resolve source ${source.id}", e)
                handleSourceFailure(source, e.message)
                return@launch
            }
            if (currentSource !== source) return@launch
            if (playableUrl.isBlank()) {
                handleSourceFailure(source, "This source has no playable URL.")
                return@launch
            }
            android.util.Log.d("KuroPlayer", "Resolved ${source.id} URL: $playableUrl")

            val subs = source.subtitles.filter { it.url.isNotBlank() }.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                    .setMimeType(
                        if (sub.url.contains(".srt", ignoreCase = true)) MimeTypes.APPLICATION_SUBRIP
                        else MimeTypes.TEXT_VTT,
                    )
                    .setLanguage(sub.lang.ifBlank { "en" }.lowercase(Locale.US))
                    .setLabel(sub.label.ifBlank { sub.lang.ifBlank { "Subtitles" } })
                    .setSelectionFlags(if (sub.default) C.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            }

            val builder = MediaItem.Builder()
                .setUri(playableUrl)
                .setMediaId("${animeId}_${currentEp}_${source.id}")
            if (subs.isNotEmpty()) builder.setSubtitleConfigurations(subs)

            val mediaItem = builder.build()
            android.util.Log.d("KuroPlayer", "Media item created: ${mediaItem.mediaId}")

            loadingOverlay.visibility = View.GONE
            buffering.visibility = View.VISIBLE
            val referer = source.referer?.trim().orEmpty()
            if (referer.isNotEmpty()) {
                // Some CDNs (MovieBox) reject media requests without the site Referer.
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setDefaultRequestProperties(
                        mapOf(
                            "Referer" to referer,
                            "User-Agent" to "KuroAndroid/1.0",
                        ),
                    )
                    .setAllowCrossProtocolRedirects(true)
                val mediaSource = DefaultMediaSourceFactory(httpFactory).createMediaSource(mediaItem)
                exo.setMediaSource(mediaSource)
            } else {
                exo.setMediaItem(mediaItem)
            }
            applyQualityCap()
            exo.setPlaybackSpeed(prefs.speed)
            exo.prepare()
            exo.playWhenReady = true

            android.util.Log.d("KuroPlayer", "Media item set, prepare() and playWhenReady=true called")
            android.util.Log.d("KuroPlayer", "Player state after setup: playbackState=${exo.playbackState}, playWhenReady=${exo.playWhenReady}")

            updateHeader()
            if (isFallback) {
                Toast.makeText(this@PlayerActivity, "Switched to ${source.server.ifBlank { source.id }}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Called when a source cannot be resolved (e.g. the playback server is down). */
    private fun handleSourceFailure(source: StreamSource, message: String?) {
        buffering.visibility = View.GONE
        if (loadingOverlay.visibility == View.VISIBLE) loadingOverlay.visibility = View.GONE
        failedSourceIds.add(source.id)
        val keepPos = seekOnReadyMs
        val next = currentStream?.sources?.firstOrNull {
            it.isPlayable() && it.id != source.id && it.id !in failedSourceIds
        }
        if (next != null) {
            Toast.makeText(
                this,
                "${source.server.ifBlank { source.id }} failed — trying ${next.server.ifBlank { next.id }}",
                Toast.LENGTH_SHORT,
            ).show()
            playSource(next, resumeAt = keepPos, isFallback = true)
        } else {
            val name = source.server.ifBlank { source.id }
            showError(message?.takeIf { it.isNotBlank() } ?: "$name couldn't play this episode. Try another server or audio language.")
        }
    }

    private fun onPlaybackError(error: PlaybackException) {
        buffering.visibility = View.GONE
        if (loadingOverlay.visibility == View.VISIBLE) loadingOverlay.visibility = View.GONE
        if (isLocal) {
            showError("Couldn't play this downloaded file.")
            return
        }
        val exo = player
        val failedId = currentSource?.id
        if (failedId != null) failedSourceIds.add(failedId)
        val keepPos = exo?.currentPosition?.takeIf { it > 0L } ?: seekOnReadyMs
        seekOnReadyMs = keepPos
        val next = currentStream?.sources?.firstOrNull {
            it.isPlayable() && it.id != failedId && it.id !in failedSourceIds
        }
        if (next != null) {
            Toast.makeText(
                this,
                "${currentSource?.server ?: "This server"} failed — trying ${next.server.ifBlank { next.id }}",
                Toast.LENGTH_SHORT,
            ).show()
            playSource(next, resumeAt = keepPos, isFallback = true)
        } else {
            val serverName = currentSource?.server?.takeIf { it.isNotBlank() } ?: currentSource?.id ?: "This server"
            showError(
                "$serverName couldn't play this episode. " +
                    "Try another server or audio language.",
            )
        }
    }

    private fun retryPlayback() {
        errorOverlay.visibility = View.GONE
        if (isLocal) {
            playLocalFile()
            return
        }
        failedSourceIds.clear()
        val source = currentSource ?: currentStream?.sources?.firstOrNull { it.isPlayable() }
        if (source != null) {
            playSource(source, resumeAt = seekOnReadyMs, isFallback = false)
        } else {
            loadStream(currentEp, currentAudioKey, prefs.preferredSource(animeId), resumeAt = seekOnReadyMs)
        }
    }

    private fun showLoading(message: String) {
        buffering.visibility = View.GONE
        errorOverlay.visibility = View.GONE
        loadingOverlay.visibility = View.VISIBLE
        txtLoading.text = message
    }

    private fun showError(message: String) {
        testLastError = message
        buffering.visibility = View.GONE
        loadingOverlay.visibility = View.GONE
        errorOverlay.visibility = View.VISIBLE
        txtError.text = message
        cancelNextCountdown()
        controlsVisible = true
        updateControls()
    }

    // ------------------------------------------------------------ episodes

    private fun nextEpisodeNumber(): Int? {
        if (isLocal) return null
        return episodeNumbers.firstOrNull { it > currentEp }
    }

    private fun prevEpisodeNumber(): Int? {
        if (isLocal) return null
        return episodeNumbers.lastOrNull { it < currentEp }
    }

    private fun playEpisode(episode: Int) {
        if (isLocal || episode == currentEp) return
        saveProgress()
        cancelNextCountdown()
        nextUpHiddenForPip = false
        nextUpCard.visibility = View.GONE
        loadStream(episode, currentAudioKey, null, resumeAt = 0L)
        updateHeader()
    }

    private fun updateNavButtons() {
        if (isLocal) {
            btnPrev.alpha = 0.3f
            btnNext.alpha = 0.3f
            return
        }
        btnPrev.alpha = if (prevEpisodeNumber() != null) 1f else 0.3f
        btnNext.alpha = if (nextEpisodeNumber() != null) 1f else 0.3f
    }

    private fun onPlaybackEnded() {
        playbackEnded = true
        if (!isLocal) prefs.removeProgress(animeId)
        controlsVisible = true
        updatePlayPauseUi()
        updateControls()
        handler.removeCallbacks(hideControlsRunnable)
        val next = nextEpisodeNumber()
        if (next != null) showNextUp(next)
    }

    private fun showNextUp(nextEpisode: Int) {
        cancelNextCountdown()
        nextUpHiddenForPip = false
        nextUpCard.visibility = View.VISIBLE
        txtNextUpTitle.text = "Episode $nextEpisode"
        if (inPip) {
            nextUpHiddenForPip = true
            nextUpCard.visibility = View.GONE
        }
        if (!prefs.autoNext) {
            txtNextCountdown.text = "Auto-play is off — start it whenever you're ready"
            return
        }
        val total = 5
        txtNextCountdown.text = "Starting in $total seconds"
        nextCountdownJob = lifecycleScope.launch {
            try {
                for (remaining in total downTo 1) {
                    txtNextCountdown.text = "Starting in $remaining second" + if (remaining == 1) "" else "s"
                    delay(1000L)
                }
                nextUpCard.visibility = View.GONE
                nextCountdownJob = null
                if (!isFinishing && !isDestroyed) playEpisode(nextEpisode)
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun cancelNextCountdown() {
        nextCountdownJob?.cancel()
        nextCountdownJob = null
        if (::nextUpCard.isInitialized) nextUpCard.visibility = View.GONE
    }

    // ------------------------------------------------------------ controls

    private fun togglePlayPause() {
        val exo = player ?: return
        when {
            exo.playbackState == Player.STATE_ENDED -> {
                cancelNextCountdown()
                exo.seekTo(0L)
                exo.playWhenReady = true
            }
            exo.isPlaying -> exo.pause()
            else -> {
                if (exo.playbackState == Player.STATE_IDLE) retryPlayback()
                exo.playWhenReady = true
            }
        }
        controlsVisible = true
        updateControls()
    }

    private fun toggleControls() {
        if (inPip) return
        controlsVisible = !controlsVisible
        updateControls()
        if (controlsVisible) scheduleHide() else handler.removeCallbacks(hideControlsRunnable)
    }

    private fun updateControls() {
        val showChrome = controlsVisible && !inPip
        val vis = if (showChrome) View.VISIBLE else View.GONE
        topScrim.visibility = vis
        topBar.visibility = vis
        bottomScrim.visibility = vis
        bottomBar.visibility = vis
        // ExoPlayer-style center play/pause stays visible whenever the controls are shown.
        btnCenterPlay.visibility = vis
        watermark.visibility = if (inPip) View.GONE else View.VISIBLE
        if (inPip) skipPill.visibility = View.GONE
        watermark.animate()
            .translationY(if (showChrome) -dp(82).toFloat() else 0f)
            .setDuration(200L)
            .start()
    }

    private fun updatePlayPauseUi() {
        val exo = player
        val playing = exo?.isPlaying == true
        val ended = exo?.playbackState == Player.STATE_ENDED
        btnPlayPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        btnCenterPlay.setImageResource(
            when {
                playing -> R.drawable.ic_pause
                ended -> R.drawable.ic_refresh
                else -> R.drawable.ic_play
            },
        )
        btnCenterPlay.contentDescription = getString(if (playing) R.string.pause else R.string.play_now)
        updatePipParams()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControlsRunnable)
        if (!inPip && player?.isPlaying == true && nextUpCard.visibility != View.VISIBLE) {
            handler.postDelayed(hideControlsRunnable, 3200L)
        }
    }

    private fun updateProgressUi() {
        val exo = player ?: return
        val dur = exo.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val pos = exo.currentPosition.coerceAtLeast(0L).let { if (dur > 0) it.coerceAtMost(dur) else it }
        if (!userSeeking) {
            txtPosition.text = Format.time(pos)
            txtDuration.text = if (dur > 0L) Format.time(dur) else "--:--"
            seekBar.progress = if (dur > 0L) ((pos * 1000L) / dur).toInt().coerceIn(0, 1000) else 0
            val buffered = exo.bufferedPosition.coerceAtLeast(pos)
            seekBar.secondaryProgress = if (dur > 0L) ((buffered * 1000L) / dur).toInt().coerceIn(0, 1000) else 0
        }
        updateSkipPill(pos)
    }

    private fun updateSkipPill(posMs: Long) {
        val src = currentSource
        if (src == null || isLocal || inPip) {
            if (skipPill.visibility != View.GONE) skipPill.visibility = View.GONE
            activeSkipRange = null
            return
        }
        val sec = posMs / 1000.0
        val intro = src.intro?.takeIf { it.end > it.start && it.end > 0.0 }
        val outro = src.outro?.takeIf { it.end > it.start && it.end > 0.0 }
        val (range, label) = when {
            intro != null && sec >= intro.start && sec < intro.end -> intro to getString(R.string.skip_intro)
            outro != null && sec >= outro.start && sec < outro.end -> outro to getString(R.string.skip_outro)
            else -> null to null
        }
        if (range != null && label != null) {
            activeSkipRange = range
            txtSkip.text = label
            if (skipPill.visibility != View.VISIBLE) skipPill.visibility = View.VISIBLE
        } else {
            activeSkipRange = null
            if (skipPill.visibility != View.GONE) skipPill.visibility = View.GONE
        }
    }

    private fun seekBy(deltaMs: Long, indicator: View?) {
        val exo = player ?: return
        val dur = exo.duration.takeIf { it > 0L && it != C.TIME_UNSET }
        val target = (exo.currentPosition + deltaMs).coerceAtLeast(0L).let { if (dur != null) it.coerceAtMost(dur) else it }
        exo.seekTo(target)
        if (exo.playbackState == Player.STATE_ENDED && (dur == null || target < dur)) {
            exo.playWhenReady = true
            playbackEnded = false
        }
        if (indicator != null) flashIndicator(indicator)
        updateProgressUi()
        scheduleHide()
    }

    private fun flashIndicator(indicator: View) {
        indicator.animate().cancel()
        indicator.alpha = 0f
        indicator.scaleX = 0.92f
        indicator.scaleY = 0.92f
        indicator.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(140L)
            .withEndAction {
                indicator.animate()
                    .alpha(0f)
                    .setStartDelay(560L)
                    .setDuration(240L)
                    .start()
            }
            .start()
    }

    private fun updateHeader() {
        txtTitle.text = animeTitle
        val ep = if (totalEpisodes > 1) "EP $currentEp / $totalEpisodes" else "EP $currentEp"
        val parts = mutableListOf<String>()
        parts.add(if (isLocal) "Offline · $ep" else ep)
        parts.add(AudioMode.label(currentAudioKey))
        currentSource?.server?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        txtSubtitle.text = parts.joinToString(" · ")
        txtLanguage.text = AudioMode.shortLabel(currentAudioKey)
        val serverLabel = currentSource?.server?.takeIf { it.isNotBlank() }
            ?: currentSource?.id
            ?: if (isLocal) "Offline" else "Servers"
        txtServer.text = serverLabel
    }

    private fun toggleCc() {
        prefs.ccEnabled = !prefs.ccEnabled
        applyTextSelection(true)
        applyCcTint()
        Toast.makeText(this, if (prefs.ccEnabled) "Subtitles on" else "Subtitles off", Toast.LENGTH_SHORT).show()
        scheduleHide()
    }

    private fun applyCcTint() {
        val color = ContextCompat.getColor(this, if (prefs.ccEnabled) R.color.text_primary else R.color.text_tertiary)
        btnCc.imageTintList = ColorStateList.valueOf(color)
    }

    /** Forces the first available caption track when CC is on, or disables text tracks when off. */
    private fun applyTextSelection(force: Boolean) {
        val exo = player ?: return
        val enabled = prefs.ccEnabled
        val textGroups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
        val key = (if (enabled) "on|" else "off|") + (currentSource?.id ?: "") + "|" +
            textGroups.joinToString(",") { "${it.mediaTrackGroup.id}:${it.mediaTrackGroup.length}" }
        if (!force && key == lastTextSelectionKey) return
        lastTextSelectionKey = key

        val builder = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (enabled) {
            val chosen = textGroups.firstOrNull { it.isSelected } ?: textGroups.firstOrNull()
            if (chosen != null) {
                val override = TrackSelectionOverride(chosen.mediaTrackGroup, 0)
                builder.addOverride(override)
            }
        }
        exo.trackSelectionParameters = builder.build()
    }

    /** Sets Media3's preferred audio language before the new media item is prepared. */
    private fun applyPreferredAudioLanguage(language: String) {
        val exo = player ?: return
        val builder = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if (language.isNotBlank()) {
            builder.setPreferredAudioLanguage(AudioMode.isoCode(language))
        } else {
            builder.setPreferredAudioLanguage(null)
        }
        exo.trackSelectionParameters = builder.build()
    }

    private fun clearAudioOverride() {
        val exo = player ?: return
        val builder = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setPreferredAudioLanguage(null)
        exo.trackSelectionParameters = builder.build()
    }

    /**
     * Multi-language HLS sources (VdoHide) expose several audio renditions in
     * one master playlist. Force the rendition that matches the language the
     * user picked so e.g. Tamil actually plays instead of the default Hindi.
     */
    private fun applyAudioSelection(force: Boolean) {
        if (isLocal) return
        val exo = player ?: return
        val wanted = AudioMode.normalizeLanguage(desiredAudioLanguage)
        if (wanted.isBlank()) return
        val audioGroups = exo.currentTracks.groups.filter {
            it.type == C.TRACK_TYPE_AUDIO && it.length > 0
        }
        if (audioGroups.isEmpty()) return

        fun groupMatches(group: Tracks.Group): Boolean {
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                if (AudioMode.matchesLanguage(format.language, wanted)) return true
                if (AudioMode.matchesLanguage(format.label, wanted)) return true
            }
            return AudioMode.matchesLanguage(group.mediaTrackGroup.id, wanted)
        }

        val chosen = audioGroups.firstOrNull(::groupMatches)
        val key = wanted + "|" + audioGroups.joinToString(",") { group ->
            val formats = (0 until group.length).take(3).joinToString("/") { i ->
                val f = group.getTrackFormat(i)
                "${f.language.orEmpty()}:${f.label.orEmpty()}"
            }
            "${group.mediaTrackGroup.id}:$formats:${group.isSelected}"
        } + "|" + (chosen?.mediaTrackGroup?.id ?: "")
        if (!force && key == lastAudioSelectionKey) return
        lastAudioSelectionKey = key
        if (chosen == null) return

        val builder = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(chosen.mediaTrackGroup, 0))
        exo.trackSelectionParameters = builder.build()
    }

    // ------------------------------------------------------- speed / quality

    private fun updateSpeedUi() {
        txtSpeed.text = Format.speed(prefs.speed)
    }

    private fun setSpeed(speed: Float) {
        prefs.speed = speed
        player?.setPlaybackSpeed(speed)
        updateSpeedUi()
    }

    private fun updateQualityUi() {
        txtQuality.text = qualityCap?.let { "${it}p" } ?: "Auto"
    }

    private fun applyQualityCap() {
        val selector = trackSelector ?: return
        val cap = qualityCap
        val w: Int
        val h: Int
        when (cap) {
            1080 -> { w = 1920; h = 1080 }
            720 -> { w = 1280; h = 720 }
            480 -> { w = 854; h = 480 }
            360 -> { w = 640; h = 360 }
            else -> { w = Int.MAX_VALUE; h = Int.MAX_VALUE }
        }
        selector.setParameters(
            selector.buildUponParameters()
                .setMaxVideoSize(w, h),
        )
    }

    private fun showSpeedDialog() {
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        val labels = speeds.map { Format.speed(it) }.toTypedArray()
        val checked = speeds.indexOfFirst { abs(it - prefs.speed) < 0.01f }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Playback speed")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                setSpeed(speeds[which])
                dialog.dismiss()
                scheduleHide()
            }
            .show()
    }

    private fun showQualityDialog() {
        val labels = arrayOf("Auto", "1080p", "720p", "480p", "360p")
        val caps = arrayOf<Int?>(null, 1080, 720, 480, 360)
        val checked = caps.indexOf(qualityCap).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Video quality cap")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                qualityCap = caps[which]
                applyQualityCap()
                updateQualityUi()
                dialog.dismiss()
                Toast.makeText(this, "Quality cap: ${labels[which]}", Toast.LENGTH_SHORT).show()
                scheduleHide()
            }
            .show()
    }

    // ---------------------------------------------------------- persistence

    private fun saveProgress() {
        if (isLocal || animeId.isBlank()) return
        val exo = player ?: return
        val dur = exo.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: return
        val pos = exo.currentPosition.coerceAtLeast(0L)
        if (pos <= 3000L) return
        if (exo.playbackState == Player.STATE_ENDED || pos >= dur - 8000L) {
            prefs.removeProgress(animeId)
            return
        }
        val d = detail
        prefs.saveProgress(
            PrefsStore.Progress(
                id = animeId,
                title = animeTitle,
                poster = posterUrl,
                episode = currentEp,
                positionMs = pos,
                durationMs = dur,
                audioKey = currentAudioKey,
                type = d?.type,
                year = d?.year,
                score = d?.score,
                totalEpisodes = totalEpisodes,
            ),
        )
    }

    // ---------------------------------------------------------- bottom sheets

    private fun buildSheet(): BottomSheetDialog {
        val dialog = BottomSheetDialog(this, R.style.KuroBottomSheetDialog)
        // Always open fully expanded: on short (landscape) screens a collapsed
        // sheet hides the source rows / options below the fold.
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return@setOnShowListener
            val behavior = BottomSheetBehavior.from(sheet)
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }
        return dialog
    }

    private fun buildAudioTabs(res: StreamResponse): List<AudioTab> {
        val tabs = mutableListOf(AudioTab(AudioMode.SUB, "SUB", "SUB"))
        val seen = mutableSetOf(AudioMode.SUB)
        for (lang in res.languages) {
            val raw = lang.key.trim().lowercase(Locale.US)
            if (raw.isEmpty() || raw == "sub" || raw == "japanese") continue
            val key = AudioMode.dubKey(raw)
            if (seen.add(key)) {
                tabs.add(AudioTab(key, AudioMode.label(key), "DUB"))
            }
        }
        if (seen.add(currentAudioKey)) {
            tabs.add(AudioTab(currentAudioKey, AudioMode.label(currentAudioKey), "DUB"))
        }
        return tabs
    }

    private fun showAudioSheet() {
        if (isLocal) {
            Toast.makeText(this, "You're watching an offline download", Toast.LENGTH_SHORT).show()
            return
        }
        val res = currentStream
        if (res == null) {
            Toast.makeText(this, "The stream is still loading…", Toast.LENGTH_SHORT).show()
            return
        }
        handler.removeCallbacks(hideControlsRunnable)

        val dialog = buildSheet()
        val content = layoutInflater.inflate(R.layout.sheet_audio, null)
        dialog.setContentView(content)
        val langGroup = content.findViewById<ChipGroup>(R.id.audio_lang_group)
        val serversLabel = content.findViewById<TextView>(R.id.audio_servers_label)
        val serverGroup = content.findViewById<ChipGroup>(R.id.audio_server_group)

        fun populateServers(key: String) {
            serverGroup.setOnCheckedStateChangeListener(null)
            serverGroup.removeAllViews()
            val sources = if (key == currentAudioKey) res.sources.filter { it.isPlayable() } else emptyList()
            val servers = sources.map { it.server.ifBlank { it.id } }.filter { it.isNotBlank() }.distinct()
            serversLabel.visibility = if (servers.isEmpty()) View.GONE else View.VISIBLE
            serverGroup.visibility = if (servers.isEmpty()) View.GONE else View.VISIBLE
            if (servers.isEmpty()) return
            val currentServer = currentSource?.let { it.server.ifBlank { it.id } }
            for (server in servers) {
                serverGroup.addChoice(server, checked = server == currentServer, tagValue = server)
            }
            serverGroup.setOnCheckedStateChangeListener { group, ids ->
                if (ids.isEmpty()) return@setOnCheckedStateChangeListener
                val chip = group.findViewById<Chip>(ids.first()) ?: return@setOnCheckedStateChangeListener
                val server = chip.tag as? String ?: return@setOnCheckedStateChangeListener
                val src = res.sources.firstOrNull { it.server.ifBlank { it.id } == server } ?: return@setOnCheckedStateChangeListener
                dialog.dismiss()
                if (src.id == currentSource?.id) return@setOnCheckedStateChangeListener
                val pos = player?.currentPosition?.takeIf { it > 1000L } ?: seekOnReadyMs
                prefs.setPreferredSource(animeId, src.id)
                failedSourceIds.clear()
                playSource(src, resumeAt = pos, isFallback = false)
                updateHeader()
            }
        }

        val tabs = buildAudioTabs(res)
        var selectedTab = currentAudioKey
        for (tab in tabs) {
            langGroup.addChoice(tab.label, checked = tab.key == currentAudioKey, tagValue = tab.key)
        }
        langGroup.setOnCheckedStateChangeListener { group, ids ->
            if (ids.isEmpty()) return@setOnCheckedStateChangeListener
            val chip = group.findViewById<Chip>(ids.first()) ?: return@setOnCheckedStateChangeListener
            val key = chip.tag as? String ?: return@setOnCheckedStateChangeListener
            if (key == selectedTab) return@setOnCheckedStateChangeListener
            selectedTab = key
            if (key == currentAudioKey) {
                populateServers(key)
                return@setOnCheckedStateChangeListener
            }
            dialog.dismiss()
            val pos = player?.currentPosition?.takeIf { it > 1000L } ?: 0L
            loadStream(currentEp, key, preferredSource = null, resumeAt = pos)
        }
        populateServers(currentAudioKey)
        dialog.show()
    }

    private fun showDownloadSheet() {
        if (isLocal) {
            Toast.makeText(this, "You're already watching an offline download", Toast.LENGTH_SHORT).show()
            return
        }
        handler.removeCallbacks(hideControlsRunnable)
        val dialog = buildSheet()
        val content = layoutInflater.inflate(R.layout.sheet_download, null)
        dialog.setContentView(content)
        val audioGroup = content.findViewById<ChipGroup>(R.id.download_audio_group)
        val subtitle = content.findViewById<TextView>(R.id.download_subtitle)
        val container = content.findViewById<LinearLayout>(R.id.download_sources_container)

        // The download audio is independent of what is currently playing: the
        // user can pick SUB or any DUB language right from this sheet.
        var selectedAudioKey = currentAudioKey
        val cache = mutableMapOf<String, StreamResponse>()
        var loadJob: Job? = null
        var tabsBuilt = false
        var loadFor: (String) -> Unit = {}

        fun showSheetMessage(audioKey: String, message: String) {
            subtitle.text = "Episode $currentEp · ${AudioMode.label(audioKey)}"
            container.removeAllViews()
            val tv = TextView(this)
            tv.text = message
            tv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            tv.setPadding(0, dp(16), 0, dp(8))
            container.addView(tv)
        }

        fun populateAudioTabs(res: StreamResponse) {
            if (tabsBuilt) return
            tabsBuilt = true
            audioGroup.setOnCheckedStateChangeListener(null)
            audioGroup.removeAllViews()
            for (tab in buildAudioTabs(res)) {
                audioGroup.addChoice(tab.label, checked = tab.key == selectedAudioKey, tagValue = tab.key)
            }
            audioGroup.setOnCheckedStateChangeListener { group, ids ->
                if (ids.isEmpty()) return@setOnCheckedStateChangeListener
                val chip = group.findViewById<Chip>(ids.first()) ?: return@setOnCheckedStateChangeListener
                val key = chip.tag as? String ?: return@setOnCheckedStateChangeListener
                if (key == selectedAudioKey) return@setOnCheckedStateChangeListener
                selectedAudioKey = key
                loadFor(key)
            }
        }

        loadFor = { key ->
            loadJob?.cancel()
            val cached = cache[key]
            if (cached != null) {
                bindDownloadSources(cached, key, dialog, content)
            } else {
                showSheetMessage(key, "Fetching ${AudioMode.label(key)} download options…")
                loadJob = lifecycleScope.launch {
                    try {
                        val fetched = repo.stream(animeId, currentEp, key)
                        cache[key] = fetched
                        if (dialog.isShowing && selectedAudioKey == key) {
                            if (!tabsBuilt) populateAudioTabs(fetched)
                            bindDownloadSources(fetched, key, dialog, content)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        if (dialog.isShowing && selectedAudioKey == key) {
                            val reason = e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                            showSheetMessage(
                                key,
                                "Couldn't load ${AudioMode.label(key)} download options$reason. Check your connection and tap the language again to retry.",
                            )
                        }
                    }
                }
            }
        }
        dialog.setOnDismissListener { loadJob?.cancel() }

        val res = currentStream
        if (res != null && res.sources.any { it.isPlayable() }) {
            cache[selectedAudioKey] = res
            populateAudioTabs(res)
            bindDownloadSources(res, selectedAudioKey, dialog, content)
            dialog.show()
            return
        }

        // Stream metadata is not ready yet (or had no playable source): fetch the
        // download options right here instead of making the user tap again later.
        showSheetMessage(selectedAudioKey, "Fetching download options…")
        dialog.show()
        loadFor(selectedAudioKey)
    }

    private fun bindDownloadSources(
        res: StreamResponse,
        audioKey: String,
        dialog: BottomSheetDialog,
        content: View,
    ) {
        val container = content.findViewById<LinearLayout>(R.id.download_sources_container)
        val subtitle = content.findViewById<TextView>(R.id.download_subtitle)
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val taskId = DownloadManager.taskId(animeId, currentEp, audioKey)
        val existing = DownloadManager.get(taskId)
        val audioLabel = AudioMode.label(audioKey)
        // Single-file MP4 sources first (muxed audio, exported to Gallery), then
        // HLS sources (saved offline with video + audio + subtitles).
        val sources = res.sources
            .filter { it.isPlayable() }
            .sortedByDescending { it.kind.equals("mp4", ignoreCase = true) }
        if (sources.isEmpty()) {
            subtitle.text = "Episode $currentEp · $audioLabel"
            val tv = TextView(this)
            tv.text = "No downloadable sources for this episode in $audioLabel. " +
                "Pick another language above, or try another episode."
            tv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            tv.setPadding(0, dp(16), 0, dp(8))
            container.addView(tv)
            return
        }
        val hasMp4 = sources.any { it.kind.equals("mp4", ignoreCase = true) }
        subtitle.text = if (hasMp4) {
            "Episode $currentEp · $audioLabel · MP4 saves one file to Gallery · HLS keeps video + audio + subtitles offline in Kuro"
        } else {
            "Episode $currentEp · $audioLabel · HLS keeps video + audio + subtitles offline in Kuro"
        }
        val mp4Sources = sources.filter { it.kind.equals("mp4", ignoreCase = true) }
        val anySubtitled = sources.any { it.subtitles.isNotEmpty() }
        // Prefer an MP4 that includes subtitles; if no source has subtitles, the first MP4 is fine.
        val recommendedId = (mp4Sources.firstOrNull { it.subtitles.isNotEmpty() }
            ?: mp4Sources.firstOrNull()?.takeIf { !anySubtitled })?.id
        for (source in sources) {
            val root = inflater.inflate(R.layout.item_download_source, container, false)
            val row = DownloadSourceRow(root)
            val isMp4 = source.kind.equals("mp4", ignoreCase = true)
            row.icon.setImageResource(if (isMp4) R.drawable.ic_download else R.drawable.ic_dns)
            row.title.text = source.server.ifBlank { source.id }
            val metaParts = mutableListOf<String>()
            source.detail?.takeIf { it.isNotBlank() }?.let { metaParts.add(it) }
            metaParts.add(if (isMp4) "MP4 · single file · Gallery" else "HLS · video + audio offline")
            source.language?.takeIf { it.isNotBlank() }?.let { metaParts.add(Format.titleCase(it)) }
            if (source.subtitles.isNotEmpty()) {
                val n = source.subtitles.size
                metaParts.add("$n subtitle track" + (if (n == 1) "" else "s"))
            } else {
                metaParts.add("no subtitles")
            }
            if (audioKey == currentAudioKey && source.id == currentSource?.id) metaParts.add("Now playing")
            if (source.id == recommendedId) metaParts.add("Recommended")
            row.meta.text = metaParts.joinToString(" · ")
            row.badge.text = if (isMp4) "MP4" else "HLS"
            row.action.setImageResource(
                when (existing?.status) {
                    DownloadManager.STATUS_COMPLETED -> R.drawable.ic_check
                    DownloadManager.STATUS_FAILED -> R.drawable.ic_refresh
                    DownloadManager.STATUS_QUEUED, DownloadManager.STATUS_DOWNLOADING -> R.drawable.ic_pause
                    else -> R.drawable.ic_download
                },
            )
            root.setOnClickListener { startDownloadFor(source, audioKey, dialog) }
            container.addView(root)
        }
    }

    private fun startDownloadFor(source: StreamSource, audioKey: String, dialog: BottomSheetDialog) {
        val kind = if (source.kind.equals("mp4", ignoreCase = true)) "mp4" else "hls"
        val serverName = source.server.ifBlank { source.id }
        val audioLabel = AudioMode.label(audioKey)
        val requestId = DownloadManager.taskId(animeId, currentEp, audioKey)
        lifecycleScope.launch {
            // Resolve device-bound URLs (Ravok) before handing the download to DownloadManager.
            val playableUrl = try {
                RavokResolver.resolveUrl(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.makeText(
                    this@PlayerActivity,
                    e.message?.takeIf { it.isNotBlank() } ?: "Couldn't prepare this download",
                    Toast.LENGTH_LONG,
                ).show()
                return@launch
            }
            if (playableUrl.isBlank()) {
                Toast.makeText(this@PlayerActivity, "This source has no downloadable URL", Toast.LENGTH_LONG).show()
                return@launch
            }
            val request = DownloadRequest(
                id = requestId,
                animeId = animeId,
                title = animeTitle,
                poster = posterUrl,
                episode = currentEp,
                audioKey = audioKey,
                audioLabel = audioLabel,
                server = serverName,
                sourceId = source.id,
                kind = kind,
                direct = playableUrl,
                referer = source.referer,
                subtitles = source.subtitles,
            )
            val existing = DownloadManager.get(request.id)
            if (existing != null) {
                when (existing.status) {
                    DownloadManager.STATUS_COMPLETED -> {
                        Toast.makeText(this@PlayerActivity, "Episode $currentEp ($audioLabel) is already downloaded", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        return@launch
                    }
                    DownloadManager.STATUS_QUEUED, DownloadManager.STATUS_DOWNLOADING -> {
                        Toast.makeText(this@PlayerActivity, "Episode $currentEp ($audioLabel) is already downloading", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        return@launch
                    }
                    else -> Unit
                }
            }
            if (kind == "mp4" && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(this@PlayerActivity, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                pendingDownloadRequest = request
                dialog.dismiss()
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return@launch
            }
            DownloadManager.enqueue(this@PlayerActivity, request)
            Toast.makeText(
                this@PlayerActivity,
                "Download started · $serverName · EP $currentEp ($audioLabel)",
                Toast.LENGTH_SHORT,
            ).show()
            dialog.dismiss()
        }
    }

    private fun showEpisodesSheet() {
        if (isLocal) {
            Toast.makeText(this, "Offline playback is single-episode", Toast.LENGTH_SHORT).show()
            return
        }
        handler.removeCallbacks(hideControlsRunnable)
        val dialog = buildSheet()
        val content = layoutInflater.inflate(R.layout.sheet_episodes, null)
        dialog.setContentView(content)
        val count = content.findViewById<TextView>(R.id.episodes_sheet_count)
        val rangeScroll = content.findViewById<View>(R.id.episodes_range_scroll)
        val rangeGroup = content.findViewById<ChipGroup>(R.id.episodes_range_group)
        val grid = content.findViewById<RecyclerView>(R.id.episodes_sheet_grid)

        val nums = episodeNumbers.distinct().sorted().ifEmpty { listOf(currentEp) }
        count.text = "${nums.size} EPISODE" + (if (nums.size == 1) "" else "S") + " · NOW PLAYING EP $currentEp"

        val episode = detail?.episodes?.firstOrNull { it.number == currentEp }
        val info = EpisodeInfo.build(
            episode = episode,
            number = currentEp,
            animeTitle = detail?.title?.takeIf { it.isNotBlank() } ?: animeTitle,
            synopsis = detail?.synopsis.orEmpty(),
        )
        content.findViewById<TextView>(R.id.episodes_sheet_ep_eyebrow).text = info.eyebrow
        content.findViewById<TextView>(R.id.episodes_sheet_ep_title).text = info.title
        val infoMeta = content.findViewById<TextView>(R.id.episodes_sheet_ep_meta)
        infoMeta.text = info.meta
        infoMeta.visibility = if (info.meta.isBlank()) View.GONE else View.VISIBLE
        content.findViewById<TextView>(R.id.episodes_sheet_ep_desc).text = info.description

        val ranges = if (nums.size > 60) {
            nums.chunked(50).map { chunk -> "${chunk.first()}–${chunk.last()}" to chunk }
        } else {
            listOf("All episodes" to nums)
        }
        val focusRange = ranges.indexOfFirst { it.second.contains(currentEp) }.coerceAtLeast(0)
        grid.layoutManager = GridLayoutManager(this, 5)
        grid.adapter = EpisodeCellAdapter(ranges[focusRange].second, currentEp) { ep ->
            dialog.dismiss()
            if (ep != currentEp) playEpisode(ep)
            else scheduleHide()
        }
        if (ranges.size > 1) {
            rangeScroll.visibility = View.VISIBLE
            for ((index, range) in ranges.withIndex()) {
                rangeGroup.addChoice(range.first, checked = index == focusRange, tagValue = index)
            }
            rangeGroup.setOnCheckedStateChangeListener { group, ids ->
                if (ids.isEmpty()) return@setOnCheckedStateChangeListener
                val chip = group.findViewById<Chip>(ids.first()) ?: return@setOnCheckedStateChangeListener
                val index = chip.tag as? Int ?: return@setOnCheckedStateChangeListener
                if (index in ranges.indices) {
                    (grid.adapter as? EpisodeCellAdapter)?.submit(ranges[index].second, currentEp)
                }
            }
        } else {
            rangeScroll.visibility = View.GONE
        }
        dialog.show()
    }

    private fun showSettingsSheet() {
        handler.removeCallbacks(hideControlsRunnable)
        val dialog = buildSheet()
        val content = layoutInflater.inflate(R.layout.sheet_settings, null)
        dialog.setContentView(content)
        val swCc = content.findViewById<SwitchMaterial>(R.id.switch_cc)
        val swAuto = content.findViewById<SwitchMaterial>(R.id.switch_auto_next)
        val speedGroup = content.findViewById<ChipGroup>(R.id.settings_speed_group)
        val qualityGroup = content.findViewById<ChipGroup>(R.id.settings_quality_group)

        content.findViewById<TextView>(R.id.settings_version)?.text =
            "KURO ${com.kozy.kuro.data.Updater.installedVersionName(this)} · STREAMS FROM PUBLIC SOURCES"
        swCc.isChecked = prefs.ccEnabled
        swAuto.isChecked = prefs.autoNext
        swCc.setOnCheckedChangeListener { _, checked ->
            if (prefs.ccEnabled != checked) {
                prefs.ccEnabled = checked
                applyTextSelection(true)
                applyCcTint()
            }
        }
        swAuto.setOnCheckedChangeListener { _, checked -> prefs.autoNext = checked }

        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        for (s in speeds) {
            speedGroup.addChoice(Format.speed(s), checked = abs(s - prefs.speed) < 0.01f, tagValue = s)
        }
        speedGroup.setOnCheckedStateChangeListener { group, ids ->
            if (ids.isEmpty()) return@setOnCheckedStateChangeListener
            val chip = group.findViewById<Chip>(ids.first()) ?: return@setOnCheckedStateChangeListener
            val value = chip.tag as? Float ?: return@setOnCheckedStateChangeListener
            setSpeed(value)
        }

        val qualities = listOf("Auto" to 0, "1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360)
        val currentCap = qualityCap ?: 0
        for ((label, cap) in qualities) {
            qualityGroup.addChoice(label, checked = cap == currentCap, tagValue = cap)
        }
        qualityGroup.setOnCheckedStateChangeListener { group, ids ->
            if (ids.isEmpty()) return@setOnCheckedStateChangeListener
            val chip = group.findViewById<Chip>(ids.first()) ?: return@setOnCheckedStateChangeListener
            val cap = chip.tag as? Int ?: return@setOnCheckedStateChangeListener
            qualityCap = cap.takeIf { it > 0 }
            applyQualityCap()
            updateQualityUi()
        }
        dialog.show()
    }

    companion object {
        private const val ACTION_PIP_TOGGLE = "com.kozy.kuro.action.PIP_TOGGLE"
        private const val EXTRA_ID = "anime_id"
        private const val EXTRA_TITLE = "anime_title"
        private const val EXTRA_POSTER = "anime_poster"
        private const val EXTRA_EPISODE = "episode"
        private const val EXTRA_POSITION_MS = "position_ms"
        private const val EXTRA_AUDIO_KEY = "audio_key"
        private const val EXTRA_TOTAL_EPISODES = "total_episodes"
        private const val EXTRA_LOCAL_FILE = "local_file"
        private const val EXTRA_LOCAL_SUBTITLES = "local_subtitles"

        @Suppress("DEPRECATION")
        private fun readLocalSubtitles(intent: Intent?): List<LocalSubtitle> {
            val raw = intent?.getSerializableExtra(EXTRA_LOCAL_SUBTITLES) as? ArrayList<*> ?: return emptyList()
            return raw.filterIsInstance<LocalSubtitle>()
        }

        /**
         * Instrumented-test hook: latest ExoPlayer playback state (one of
         * [Player.STATE_IDLE], [Player.STATE_BUFFERING], [Player.STATE_READY],
         * [Player.STATE_ENDED]). Volatile because the listener writes it on the
         * main thread while tests poll it from the instrumentation thread.
         */
        @Volatile
        var testPlaybackState: Int = Player.STATE_IDLE
            private set

        /** Instrumented-test hook: last user-visible playback error, if any. */
        @Volatile
        var testLastError: String? = null
            private set

        /** Builds the player intent, starts it, and returns it (for tests/flags). */
        fun open(
            context: Context,
            animeId: String,
            title: String,
            poster: String,
            episode: Int,
            positionMs: Long,
            audioKey: String,
            totalEpisodes: Int,
        ): Intent {
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_ID, animeId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_POSTER, poster)
                putExtra(EXTRA_EPISODE, episode)
                putExtra(EXTRA_POSITION_MS, positionMs)
                putExtra(EXTRA_AUDIO_KEY, audioKey)
                putExtra(EXTRA_TOTAL_EPISODES, totalEpisodes)
            }
            context.startActivity(intent)
            return intent
        }

        /** Builds the offline-player intent, starts it, and returns it. */
        fun openLocal(
            context: Context,
            animeId: String,
            title: String,
            poster: String,
            episode: Int,
            audioKey: String,
            totalEpisodes: Int,
            localFile: String,
            subtitles: List<LocalSubtitle> = emptyList(),
        ): Intent {
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_ID, animeId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_POSTER, poster)
                putExtra(EXTRA_EPISODE, episode)
                putExtra(EXTRA_POSITION_MS, 0L)
                putExtra(EXTRA_AUDIO_KEY, audioKey)
                putExtra(EXTRA_TOTAL_EPISODES, totalEpisodes)
                putExtra(EXTRA_LOCAL_FILE, localFile)
                putExtra(EXTRA_LOCAL_SUBTITLES, ArrayList(subtitles))
            }
            context.startActivity(intent)
            return intent
        }
    }
}
