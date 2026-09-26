package dev.piyush.paisa.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.piyush.paisa.net.PAISA_USER_AGENT
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * One of the only two files in this app allowed to touch a networking API (the
 * other is net/FxRates.kt, which fetches an exchange rate for a foreign-currency
 * charge). It fetches
 * one small JSON file from one hardcoded URL, compares a version number, and
 * returns a result — nothing else. No analytics, no crash reporting, no
 * telemetry belongs anywhere near this module; the "Paisa's only network
 * access is the update check and the exchange rate" claim in the manifest and
 * README is only true as long as that stays a rule enforced by not touching
 * these files, not just intent.
 *
 * Was GitHub Releases; the paisa repo is private, so that URL 404s for anyone
 * without repo access. Now a public Vercel Blob object that tools/release.sh /
 * tools/publish_download.sh (paisa) upload to after every release, fetched
 * without any token or GitHub dependency at all.
 *
 * TODO: replace with the real object URL tools/publish_download.sh prints on
 * its first successful upload (same host every run after that). Until then the
 * host does not resolve, so every check fails silently and no update notice can
 * ever show - the only thing that leaves the phone is a DNS lookup for it.
 */
private const val LATEST_JSON_URL =
    "https://REPLACE_WITH_BLOB_PUBLIC_HOST.public.blob.vercel-storage.com/paisa/latest.json"

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val versionCode: Int,
        val versionName: String,
        val url: String,
        val notes: String
    ) : UpdateCheckResult

    data object UpToDate : UpdateCheckResult
    data object CheckFailed : UpdateCheckResult
}

object UpdateChecker {

    // Pure and unit-testable without Android or a network call, same convention
    // Brands.kt uses for logic that can be verified on a plain JVM.
    fun isNewer(latestVersionCode: Int, currentVersionCode: Int): Boolean =
        latestVersionCode > currentVersionCode

    suspend fun checkForUpdate(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val currentVersionCode = PackageInfoCompat.getLongVersionCode(info).toInt()

            val connection = (URL(LATEST_JSON_URL).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", PAISA_USER_AGENT)
            }
            val body = try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            val json = JSONObject(body)
            val latestVersionCode = json.getInt("versionCode")

            if (isNewer(latestVersionCode, currentVersionCode)) {
                UpdateCheckResult.UpdateAvailable(
                    versionCode = latestVersionCode,
                    versionName = json.getString("versionName"),
                    url = json.getString("url"),
                    notes = json.optString("notes", "")
                )
            } else {
                UpdateCheckResult.UpToDate
            }
        } catch (e: Exception) {
            // Network down, download server unreachable, malformed JSON, timeout — a
            // background version check must never surface an error to the user.
            UpdateCheckResult.CheckFailed
        }
    }
}

/** Shown only when a real update was found — never for CheckFailed/UpToDate. */
@Composable
fun UpdateAvailableDialog(info: UpdateCheckResult.UpdateAvailable, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.SystemUpdate, null) },
        title = { Text("Update available") },
        text = {
            Text(
                "Paisa ${info.versionName} is available." +
                    if (info.notes.isNotBlank()) "\n\n${info.notes}" else ""
            )
        },
        confirmButton = {
            Button(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.url)))
                onDismiss()
            }) { Text("View release") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Later") }
        }
    )
}
