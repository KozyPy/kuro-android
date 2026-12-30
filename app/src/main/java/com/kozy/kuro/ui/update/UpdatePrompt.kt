package com.kozy.kuro.ui.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.kozy.kuro.R
import com.kozy.kuro.data.UpdateVersion
import com.kozy.kuro.data.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/** Dialog flow for the in-app updater: check → notify → download → install. */
object UpdatePrompt {

    private const val CHECK_INTERVAL_MS = 3 * 60 * 60 * 1000L // 3 hours

    @Volatile
    private var checking = false

    @Volatile
    private var downloading = false

    private var downloadJob: Job? = null

    /** Called from MainActivity: checks at most every few hours, stays silent on errors. */
    fun checkAutomatically(activity: AppCompatActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val now = System.currentTimeMillis()
        if (now - Updater.lastCheckMs(activity) < CHECK_INTERVAL_MS) return
        Updater.markChecked(activity)
        check(activity, manual = false)
    }

    /** Called from the "Check updates" pill in Library. */
    fun checkManually(activity: AppCompatActivity) {
        check(activity, manual = true)
    }

    private fun check(activity: AppCompatActivity, manual: Boolean) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (checking) {
            if (manual) Toast.makeText(activity, "Already checking for updates…", Toast.LENGTH_SHORT).show()
            return
        }
        checking = true
        if (manual) Toast.makeText(activity, "Checking for updates…", Toast.LENGTH_SHORT).show()
        activity.lifecycleScope.launch {
            try {
                val latest = Updater.fetchLatest()
                if (activity.isFinishing || activity.isDestroyed) return@launch
                val local = Updater.installedVersionName(activity)
                if (latest != null && UpdateVersion.isNewer(latest.versionName, local)) {
                    if (manual || Updater.skippedVersion(activity) != latest.versionName) {
                        showUpdateDialog(activity, latest)
                    }
                } else if (manual) {
                    Toast.makeText(activity, "You're on the latest version (v$local)", Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (manual && !activity.isFinishing) {
                    val reason = e.message?.takeIf { it.isNotBlank() } ?: "network error"
                    Toast.makeText(activity, "Couldn't check for updates: $reason", Toast.LENGTH_LONG).show()
                }
            } finally {
                checking = false
            }
        }
    }

    private fun showUpdateDialog(activity: AppCompatActivity, info: Updater.UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return
        val size = if (info.sizeBytes > 0L) {
            String.format(Locale.US, " · %.1f MB", info.sizeBytes / (1024f * 1024f))
        } else {
            ""
        }
        val message = "KURO v${info.versionName} is available (you have v${Updater.installedVersionName(activity)})$size.\n\n" +
            "Your watchlist, downloads, progress and settings are kept when you update.\n\n" +
            "Android may ask you to allow installs from KURO the first time."
        MaterialAlertDialogBuilder(activity)
            .setTitle("Update available")
            .setMessage(message)
            .setPositiveButton("Update now") { _, _ -> startUpdate(activity, info) }
            .setNegativeButton("Later") { _, _ -> Updater.skipVersion(activity, info.versionName) }
            .setNeutralButton("Release notes") { _, _ -> Updater.openReleasePage(activity, info.releaseUrl) }
            .show()
    }

    private fun startUpdate(activity: AppCompatActivity, info: Updater.UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (downloading) {
            Toast.makeText(activity, "An update is already downloading…", Toast.LENGTH_SHORT).show()
            return
        }
        if (!Updater.canRequestPackageInstalls(activity)) {
            MaterialAlertDialogBuilder(activity)
                .setTitle("Allow app installs")
                .setMessage(
                    "Android needs your permission to install the KURO update. Tap \"Open settings\", " +
                        "enable \"Allow from this source\", then come back and tap Update now again.",
                )
                .setPositiveButton("Open settings") { _, _ ->
                    try {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}"),
                            ),
                        )
                    } catch (_: Throwable) {
                        Toast.makeText(
                            activity,
                            "Open Settings › Apps › Special access › Install unknown apps › KURO",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        downloading = true
        val app = activity.applicationContext
        val content = LayoutInflater.from(activity).inflate(R.layout.dialog_update_progress, null)
        val bar = content.findViewById<LinearProgressIndicator>(R.id.update_progress_bar)
        val label = content.findViewById<TextView>(R.id.update_progress_label)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Downloading KURO v${info.versionName}")
            .setView(content)
            .setCancelable(false)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
                downloadJob?.cancel()
            }
        }
        dialog.show()

        val job = activity.lifecycleScope.launch {
            try {
                val file = Updater.downloadApk(app, info) { pct ->
                    activity.runOnUiThread {
                        if (dialog.isShowing) {
                            bar.progress = pct
                            label.text = "Downloading update… $pct%"
                        }
                    }
                }
                if (dialog.isShowing) dialog.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@launch

                val problem = Updater.validateApk(app, file, info)
                if (problem != null) {
                    try {
                        file.delete()
                    } catch (_: Throwable) {
                    }
                    showError(activity, "Update failed", problem)
                    return@launch
                }
                if (!Updater.hasSameSigner(app, file)) {
                    showError(
                        activity,
                        "Can't install over this build",
                        "Your installed KURO app was signed with a different key than the official release " +
                            "(for example, a debug build). Uninstall the old app and install the official APK " +
                            "from the website once; every update after that installs in one tap.\n\n" +
                            "Official APK: ${Updater.FALLBACK_RELEASE_URL}",
                    )
                    return@launch
                }
                Updater.installApk(activity, file)
            } catch (e: CancellationException) {
                if (dialog.isShowing) dialog.dismiss()
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(activity, "Update download cancelled", Toast.LENGTH_SHORT).show()
                }
                throw e
            } catch (e: Throwable) {
                if (dialog.isShowing) dialog.dismiss()
                if (!activity.isFinishing && !activity.isDestroyed) {
                    val reason = e.message?.takeIf { it.isNotBlank() }
                        ?: "Could not download the update. Check your connection and try again."
                    showError(activity, "Update failed", reason)
                }
            } finally {
                downloading = false
                downloadJob = null
            }
        }
        downloadJob = job
    }

    private fun showError(activity: AppCompatActivity, title: String, message: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }
}
