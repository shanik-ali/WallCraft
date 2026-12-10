package com.promaxx.wallpaper.live

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Asks GitHub for the newest published release of the project (one small HTTPS request to api.github.com, nothing about the user is sent).
 * Call OFF the main thread. The answer is treated as untrusted: size-limited, the version must look like a version, and the
 * link is only used if it points into our own repository (see [UpdateOps.safeReleaseUrl]).
 */
object UpdateChecker {
    class Latest(val tag: String, val url: String, val title: String, val notes: String)

    sealed class Result {
        class Found(val latest: Latest) : Result()
        object NoReleases : Result()        // the repository exists but has no release yet
        object Failed : Result()            // offline, rate-limited, bad answer ...
    }

    fun fetchLatest(repo: String): Result {
        if (!UpdateOps.repoConfigured(repo)) return Result.Failed
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(AppLinks.latestReleaseApi(repo)).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "update-check")
            }
            when (conn.responseCode) {
                404 -> Result.NoReleases
                200 -> {
                    val out = ByteArrayOutputStream()
                    val ok = conn.inputStream.use { ShareOps.copyLimited(it, out, 256L * 1024, ShareOps.Budget()) }
                    if (!ok) return Result.Failed
                    val o = JSONObject(out.toString("UTF-8"))
                    val tag = o.optString("tag_name", "")
                    if (!UpdateOps.isValidVersion(tag)) return Result.Failed
                    Result.Found(Latest(tag, UpdateOps.safeReleaseUrl(o.optString("html_url", null), repo), ShareOps.cleanName(o.optString("name", ""), tag), UpdateOps.trimNotes(o.optString("body", ""))))
                }
                else -> Result.Failed
            }
        } catch (e: Exception) {
            Result.Failed
        } finally {
            conn?.disconnect()
        }
    }
}
