package com.kozy.kuro

import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.ui.player.PlayerActivity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented UI test for the "tapping Play does not start playback" bug.
 *
 * Flow under test:
 *   1. Open an anime (DetailActivity).
 *   2. Tap the Play button.
 *   3. PlayerActivity must open and the ExoPlayer must reach STATE_READY
 *      (or surface a clear error) within 60 seconds.
 *
 * The test reads two lightweight hooks exposed on [PlayerActivity]'s companion
 * object ([PlayerActivity.testPlaybackState] and [PlayerActivity.testLastError])
 * so it can assert on the real player state instead of guessing from the UI.
 */
@RunWith(AndroidJUnit4::class)
class PlayerPlaybackTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)

    @Test
    fun tappingPlayOpensPlayerAndReachesReadyOrShowsClearError() {
        // 1. Open an anime detail screen (same intent Home/Browse/Search use).
        val detailIntent = DetailActivity.intent(instrumentation.targetContext, TEST_ANIME_ID)
        val detailScenario = ActivityScenario.launch(DetailActivity::class.java, detailIntent)

        // 2. Wait for the detail screen to finish loading its data. The Play
        //    button is a no-op until `detail` is populated, so we wait for the
        //    title to be filled in by DetailActivity.render().
        val title = waitForText(
            resId = "id/detail_title",
            predicate = { it.isNotBlank() },
            timeoutMs = DETAIL_TIMEOUT_MS,
            notFoundMessage = "DetailActivity never showed a title (detail_title). " +
                "The anime detail screen failed to load.",
        )
        assertNotNull("Detail screen did not load (no title).", title)

        // 3. Tap Play. Before the fix this returned an Intent that was never
        //    started, so PlayerActivity never appeared.
        val playButton = device.wait(
            androidx.test.uiautomator.Until.findObject(By.res("id/detail_play")),
            DETAIL_TIMEOUT_MS,
        )
        assertNotNull(
            "DetailActivity did not show the Play button (detail_play).",
            playButton,
        )
        playButton.click()

        // 4. PlayerActivity must actually open. This is the exact regression:
        //    previously the returned Intent was discarded and never started.
        val playerView = device.wait(
            androidx.test.uiautomator.Until.findObject(By.res("id/player_view")),
            PLAYER_LAUNCH_TIMEOUT_MS,
        )
        assertNotNull(
            "PlayerActivity never opened after tapping Play (no player_view on screen). " +
                "Tapping Play must start the player screen.",
            playerView,
        )

        // 5. Wait up to 60s for the player to reach STATE_READY or show an error.
        val deadline = System.currentTimeMillis() + PLAYER_READY_TIMEOUT_MS
        var lastState = PlayerActivity.testPlaybackState
        var lastError: String? = null
        var reachedReady = false

        while (System.currentTimeMillis() < deadline && !reachedReady) {
            lastState = PlayerActivity.testPlaybackState
            lastError = PlayerActivity.testLastError

            if (lastState == Player.STATE_READY) {
                reachedReady = true
                break
            }
            if (!lastError.isNullOrBlank()) {
                throw AssertionError(
                    "Player reported an error instead of reaching READY: $lastError",
                )
            }
            // Also treat the error overlay becoming visible as a failure.
            val errorOverlay = device.findObject(By.res("id/player_error"))
            if (errorOverlay != null && errorOverlay.isShown) {
                val msg = device.findObject(By.res("id/txt_player_error"))?.text
                throw AssertionError(
                    "Player showed the error overlay instead of playing: " +
                        "${msg ?: lastError ?: "unknown error"}",
                )
            }
            Thread.sleep(POLL_INTERVAL_MS)
        }

        assertTrue(
            "Player did not reach STATE_READY within ${PLAYER_READY_TIMEOUT_MS / 1000}s. " +
                "Last playback state=${stateName(lastState)}, lastError=$lastError. " +
                "Playback never started.",
            reachedReady,
        )

        detailScenario.close()
    }

    // ------------------------------------------------------------- helpers

    /** Polls a resource until [predicate] holds on its text, or times out. */
    private fun waitForText(
        resId: String,
        predicate: (String) -> Boolean,
        timeoutMs: Long,
        notFoundMessage: String,
    ): UiObject2? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val obj = device.findObject(By.res(resId))
            if (obj != null && predicate(obj.text.orEmpty())) return obj
            Thread.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError(notFoundMessage)
    }

    private fun stateName(state: Int): String = when (state) {
        Player.STATE_IDLE -> "IDLE"
        Player.STATE_BUFFERING -> "BUFFERING"
        Player.STATE_READY -> "READY"
        Player.STATE_ENDED -> "ENDED"
        else -> "UNKNOWN($state)"
    }

    private companion object {
        /** One Piece — a hero item in the live catalog with multiple sources. */
        const val TEST_ANIME_ID = "58090"
        const val DETAIL_TIMEOUT_MS = 30_000L
        const val PLAYER_LAUNCH_TIMEOUT_MS = 20_000L
        const val PLAYER_READY_TIMEOUT_MS = 60_000L
        const val POLL_INTERVAL_MS = 500L
    }
}