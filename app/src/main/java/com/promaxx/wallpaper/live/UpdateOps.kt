package com.promaxx.wallpaper.live

import java.net.URI

/**
 * Where the project lives on GitHub. SET [GITHUB_REPO] to "owner/repository" once the repository exists
 * (for example "ayish/wallcraft"). Currently set to this project's repository.. Until then the update check and the "star" prompt stay switched off.
 */
object AppLinks {
    const val GITHUB_REPO = "shanik-ali/WallCraft"

    val configured: Boolean get() = UpdateOps.repoConfigured(GITHUB_REPO)
    fun repoUrl(repo: String = GITHUB_REPO) = "https://github.com/$repo"
    fun releasesUrl(repo: String = GITHUB_REPO) = "https://github.com/$repo/releases"
    fun issuesUrl(repo: String = GITHUB_REPO) = "https://github.com/$repo/issues"
    fun latestReleaseApi(repo: String = GITHUB_REPO) = "https://api.github.com/repos/$repo/releases/latest"
}

/** Pure logic (no Android classes): comparing versions, trusting (or not) what GitHub answers, and when to ask. */
object UpdateOps {
    const val DAY_MS = 24L * 60 * 60 * 1000

    private val repoPattern = Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}")

    /** "owner/repository" and not the placeholder. */
    fun repoConfigured(repo: String): Boolean = repoPattern.matches(repo) && !repo.startsWith("YOUR-USER/") && !repo.contains("..")

    private class Version(val nums: List<Int>, val pre: String?)

    private fun parse(v: String?): Version? {
        if (v == null) return null
        var s = v.trim()
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
        s = s.substringBefore('+')                       // build metadata does not count
        val pre = if (s.contains('-')) s.substringAfter('-') else null
        val core = s.substringBefore('-')
        val parts = core.split('.')
        if (parts.isEmpty() || parts.size > 6) return null
        val nums = parts.map { it.toIntOrNull()?.takeIf { n -> n in 0..1_000_000 } ?: return null }
        return Version(nums, pre?.ifBlank { null })
    }

    fun isValidVersion(v: String?): Boolean = parse(v) != null

    /** Negative, 0 or positive like compareTo. A release is newer than a pre-release of the same number (1.2.0 > 1.2.0-beta). Unusable text gives 0. */
    fun compare(a: String, b: String): Int {
        val x = parse(a) ?: return 0
        val y = parse(b) ?: return 0
        for (i in 0 until maxOf(x.nums.size, y.nums.size)) {
            val d = (x.nums.getOrElse(i) { 0 }).compareTo(y.nums.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return when {
            x.pre == null && y.pre == null -> 0
            x.pre == null -> 1
            y.pre == null -> -1
            else -> x.pre.compareTo(y.pre)
        }
    }

    fun isNewer(latest: String, current: String): Boolean = isValidVersion(latest) && isValidVersion(current) && compare(latest, current) > 0

    /**
     * The link GitHub gave for a release is only opened if it really is a page of OUR repository
     * (https, github.com, no user info or port, path under /owner/repo/releases). Anything else becomes the repository's releases page.
     */
    fun safeReleaseUrl(url: String?, repo: String): String {
        val fallback = AppLinks.releasesUrl(repo)
        if (url == null || url.length > 300) return fallback
        return try {
            val u = URI(url)
            val prefix = "/$repo/releases"
            val ok = u.scheme == "https" && u.host == "github.com" && u.userInfo == null && u.port == -1 && u.rawQuery == null &&
                u.rawPath != null && u.rawPath.startsWith(prefix, ignoreCase = true) &&
                (u.rawPath.length == prefix.length || u.rawPath[prefix.length] == '/') && !u.rawPath.contains("..")
            if (ok) url else fallback
        } catch (e: Exception) { fallback }
    }

    /** Release notes for a dialog: plain text, no control characters, at most [max] characters. */
    fun trimNotes(body: String?, max: Int = 500): String {
        val s = (body ?: "").filter { !it.isISOControl() || it == '\n' }.replace(Regex("\n{3,}"), "\n\n").trim()
        return if (s.length > max) s.take(max).trimEnd() + "…" else s
    }

    /** At most one check a day. */
    fun shouldCheck(lastCheckMs: Long, nowMs: Long, intervalMs: Long = DAY_MS): Boolean = lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= intervalMs

    /**
     * The polite "star us on GitHub" question: not before the 8th launch and the 3rd day, never again after "don't ask again",
     * and "maybe later" waits another 15 launches.
     */
    fun shouldAskForStar(launches: Int, firstLaunchMs: Long, nowMs: Long, snoozeUntilLaunch: Int, never: Boolean): Boolean =
        !never && launches >= 8 && launches >= snoozeUntilLaunch && firstLaunchMs > 0L && nowMs - firstLaunchMs >= 3 * DAY_MS
}
