package com.tacomatow.monitor.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppRelease(
    val tag: String,
    val version: String,
    val notes: String,
)

sealed class CheckResult {
    data object UpToDate : CheckResult()
    data class Available(val release: AppRelease) : CheckResult()
    data class Failed(val reason: String) : CheckResult()
}

/**
 * Reads this project's GitHub releases and reports a newer one than the
 * installed build.
 *
 * Nothing is fetched or installed here any more. Every update has to go through
 * KingInstaller, because any other install path rewrites the record Android Auto
 * checks before it will show the projection screen — so this only answers "is
 * there a newer release, and does it carry an APK to install", and the phone
 * offers the release page.
 *
 * Kept dependency-free (HttpURLConnection + org.json) because this is a
 * side-loading convenience, not a Play pipeline: if the check fails the app
 * must still work exactly as before.
 */
object UpdateChecker {

    private const val REPO = "iairj84/TacomaTowMonitor"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    suspend fun check(currentVersion: String): CheckResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TacomaTowMonitor")
            }
            val code = conn.responseCode
            if (code == 404) {
                return@withContext CheckResult.Failed(
                    "GitHub says the repository is private, so updates can't be checked " +
                        "from the app. Make it public, or install releases by hand.",
                )
            }
            if (code != 200) {
                return@withContext CheckResult.Failed("Update check failed (HTTP $code).")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").orEmpty()
            val version = tag.trimStart('v', 'V')
            val notes = json.optString("body").orEmpty()

            // The release page is the only install path, so a release without an
            // APK is not an update: say so instead of sending the driver to an
            // empty page.
            val hasApk = json.optJSONArray("assets")?.let { assets ->
                (0 until assets.length()).any { i ->
                    assets.getJSONObject(i).optString("name").endsWith(".apk", ignoreCase = true)
                }
            } ?: false

            when {
                version.isBlank() -> CheckResult.Failed("The release has no version tag.")
                !isNewer(version, currentVersion) -> CheckResult.UpToDate
                !hasApk -> CheckResult.Failed(
                    "v$version is out, but that release has no APK attached.",
                )
                else -> CheckResult.Available(
                    AppRelease(tag = tag, version = version, notes = notes),
                )
            }
        } catch (e: Exception) {
            CheckResult.Failed(e.message ?: "Update check failed.")
        } finally {
            conn?.disconnect()
        }
    }

    /** True when [candidate] is a higher dotted version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(v: String): List<Int> =
        v.trimStart('v', 'V')
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { it.trim().toIntOrNull() ?: 0 }
}
