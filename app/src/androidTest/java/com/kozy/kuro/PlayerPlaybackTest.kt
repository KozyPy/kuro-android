package com.kozy.kuro

import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.kozy.kuro.R
import com.kozy.kuro.ui.detail.DetailActivity
import com.kozy.kuro.ui.player.PlayerActivity
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented UI test for the "tapping Play does not start playback" bug.
 *
 * Flow under test:
 *   1. Open an anime (DetailActivity) for the test anime id.
 *   2. Wait until the detail is loaded (title populated).
 *   3. Tap the Play button.
 *   4. PlayerActivity must actually open (player_view on screen).
 *   5. The player must reach STATE_READY, or surface a clear error,
 *      within 60 seconds.
 *
 * The test reads two lightweight hooks exposed on [PlayerActivity]'s
 * companion object ([PlayerActivity.testPlaybackState] and
 * [PlayerActivity.testLastError]) so it can assert on the real player
 * state instead of guessing from the UI.
 */
@RunWith(AndroidJUnit4::class)
class PlayerPlaybackTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)

    @Test
    fun tappingPlayOpensPlayerAndReachesReadyOrShowsClearError() {
        // 1. Launch DetailActivity for the test anime id (One Piece, id 58090).
        val context = instrumentation.targetContext
        val detailIntent = DetailActivity.intent(context, TEST_ANIME_ID)
        val detailScenario = ActivityScenario.launch<DetailActivity>(detailIntent)

        // 2. Wait for the detail screen to finish loading its data. The Play
        //    button is a no-op until `detail` is populated, so we wait for
        //    the title to be filled in by DetailActivity.
        waitForTitleNotBlank(DETAIL_TIMEOUT_MS)

        // 3. Tap Play.
        val playButton = findObjectOrWait(R.id.detail_play, DETAIL_TIMEOUT_MS)
        playButton.click()

        // 4. PlayerActivity must actually open. This is the exact
        //    regression: previously the returned Intent was discarded and
        //    never started, so player_view never appeared.
        findObjectOrWait(R.id.player_view, PLAYER_LAUNCH_TIMEOUT_MS)

        // 5. Wait up to 60s for the player to reach STATE_READY or show a
        //    clear error.
        val deadline = System.currentTimeMillis() + PLAYER_READY_TIMEOUT_MS
        var reachedReady = false
        var lastError: String? = null

        while (System.currentTimeMillis() < deadline && !reachedReady) {
            if (PlayerActivity.testPlaybackState == Player.STATE_READY) {
                reachedReady = true
                break
            }
            lastError = PlayerActivity.testLastError
            if (!lastError.isNullOrBlank()) {
                break
            }
            Thread.sleep(POLL_INTERVAL_MS)
        }

        if (!reachedReady && lastError.isNullOrBlank()) {
            throw AssertionError(
                "Player did not reach STATE_READY within " +
                    "${PLAYER_READY_TIMEOUT_MS / 1000}s and reported no error. " +
                    "Last playback state=${stateName(PlayerActivity.testPlaybackState)}, " +
                    "lastError=$lastError. Playback never started.",
            )
        }

        detailScenario.close()
    }

    // ------------------------------------------------------------- helpers

    /** Builds a BySelector for the view with [resId]. */
    private fun bySelector(resId: Int): BySelector {
        val context = instrumentation.targetContext
        val entryName = context.resources.getResourceEntryName(resId)
        // entryName is e.g. "id/detail_play"; the full resource name is
        // "<package>:id/detail_play".
        return By.res("${context.packageName}:$entryName")
    }

    /** Polls the device until the view with [resId] exists. */
    private fun findObjectOrWait(resId: Int, timeoutMs: Long): UiObject2 {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val obj = device.findObject(bySelector(resId))
            if (obj != null) return obj
            Thread.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError(
            "View with resource id R.id.$resId did not appear within " +
                "${timeoutMs}ms.",
        )
    }

    /** Polls until the detail_title view has non-blank text (detail loaded). */
    private fun waitForTitleNotBlank(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val obj = device.findObject(bySelector(R.id.detail_title))
            if (obj != null) {
                val text = obj.getText()
                if (text != null && text.isNotBlank()) return
            }
            Thread.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError(
            "DetailActivity never populated the title (detail_title stayed blank). " +
                "The anime detail screen failed to load.",
        )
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
