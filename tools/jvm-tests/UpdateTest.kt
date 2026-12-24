import com.promaxx.wallpaper.live.AppLinks
import com.promaxx.wallpaper.live.UpdateOps

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun main() {
    // ---- versions ----
    check("newer versions are detected", UpdateOps.isNewer("v0.2.0", "0.1.0") && UpdateOps.isNewer("1.0.0", "0.9.9") && UpdateOps.isNewer("0.1.1", "0.1.0") && UpdateOps.isNewer("v1.10.0", "1.9.0"))
    check("the same or an older version is not an update", !UpdateOps.isNewer("0.1.0", "0.1.0") && !UpdateOps.isNewer("v0.1.0", "0.1.0") && !UpdateOps.isNewer("0.0.9", "0.1.0") && !UpdateOps.isNewer("1.9.0", "1.10.0"))
    check("missing parts count as zero", !UpdateOps.isNewer("1.2", "1.2.0") && !UpdateOps.isNewer("1.2.0", "1.2") && UpdateOps.isNewer("1.2.1", "1.2"))
    check("a release beats a pre-release of the same number", UpdateOps.isNewer("1.0.0", "1.0.0-beta") && !UpdateOps.isNewer("1.0.0-beta", "1.0.0") && UpdateOps.isNewer("1.0.1-beta", "1.0.0"))
    check("build metadata is ignored", !UpdateOps.isNewer("1.0.0+abc", "1.0.0") && UpdateOps.isNewer("1.0.1+x", "1.0.0"))
    check("junk is never an update (and never crashes)", listOf("", "latest", "v", "1.x", "1..2", "abc", "1.2.3.4.5.6.7", "99999999999.0", "-1.0", "<script>").none { UpdateOps.isNewer(it, "0.1.0") } &&
        !UpdateOps.isNewer("1.0.0", "junk"))
    check("version validity", UpdateOps.isValidVersion("v1.2.3") && UpdateOps.isValidVersion("0.1.0") && !UpdateOps.isValidVersion("") && !UpdateOps.isValidVersion(null) && !UpdateOps.isValidVersion("one"))

    // ---- the repository setting ----
    check("the placeholder is not a configured repository", !UpdateOps.repoConfigured("YOUR-USER/wallcraft"))
    check("the app points at the real repository", AppLinks.configured && AppLinks.GITHUB_REPO == "shanik-ali/WallCraft" && AppLinks.repoUrl() == "https://github.com/shanik-ali/WallCraft")
    // The real repository's published release is tagged "V1.1" (capital V, two numbers): the app must read that tag correctly.
    check("the real tag V1.1 is understood and compared properly", UpdateOps.isValidVersion("V1.1") && UpdateOps.isNewer("V1.1", "0.1.0") && !UpdateOps.isNewer("V1.1", "1.2.0") && UpdateOps.isNewer("v1.3.0", "1.2.0"))
    check("the real release link is trusted", UpdateOps.safeReleaseUrl("https://github.com/shanik-ali/WallCraft/releases/tag/V1.1", "shanik-ali/WallCraft") == "https://github.com/shanik-ali/WallCraft/releases/tag/V1.1")
    check("real repositories are accepted", UpdateOps.repoConfigured("ayish/wallcraft") && UpdateOps.repoConfigured("a-b/c.d_e-f") && UpdateOps.repoConfigured("user123/Depth-Clock"))
    check("odd repositories are refused", listOf("", "ayish", "ayish/", "/wallcraft", "a/b/c", "a b/c", "a/b c", "ayish/..", "ayish/wallcraft?x=1", "-bad/repo", "https://github.com/a/b").none { UpdateOps.repoConfigured(it) })

    // ---- the link GitHub gives us ----
    val repo = "ayish/wallcraft"
    val rel = AppLinks.releasesUrl(repo)
    check("a release page of our repository is trusted", UpdateOps.safeReleaseUrl("https://github.com/ayish/wallcraft/releases/tag/v0.2.0", repo) == "https://github.com/ayish/wallcraft/releases/tag/v0.2.0" &&
        UpdateOps.safeReleaseUrl("https://github.com/ayish/wallcraft/releases", repo) == "https://github.com/ayish/wallcraft/releases")
    val evil = listOf(null, "", "http://github.com/ayish/wallcraft/releases/tag/v1", "https://evil.com/ayish/wallcraft/releases", "https://github.com.evil.com/ayish/wallcraft/releases",
        "https://github.com@evil.com/ayish/wallcraft/releases", "https://user:pw@github.com/ayish/wallcraft/releases", "https://github.com:8443/ayish/wallcraft/releases",
        "https://github.com/other/repo/releases", "https://github.com/ayish/wallcraft", "https://github.com/ayish/wallcraft-evil/releases", "https://github.com/ayish/wallcraftreleases",
        "https://github.com/ayish/wallcraft/releases/../../../evil", "https://github.com/ayish/wallcraft/releases?next=http://evil.com", "javascript:alert(1)", "intent://x#Intent;end", "file:///etc/passwd",
        "market://details?id=x", "https://github.com/ayish/wallcraft/releases/" + "a".repeat(400), "not a url at all", "https://github.com/ayish/wallcraft/releases/ta g")
    val bad = evil.filter { UpdateOps.safeReleaseUrl(it, repo) != rel }
    check("every other link falls back to our releases page", bad.isEmpty(), bad.toString())
    check("the repository name is matched ignoring case, as GitHub does", UpdateOps.safeReleaseUrl("https://github.com/Ayish/Wallcraft/releases/tag/v1", repo).startsWith("https://github.com/Ayish/"))

    // ---- notes ----
    check("notes are trimmed and cleaned", UpdateOps.trimNotes(null) == "" && UpdateOps.trimNotes("  hi\u0000 there \n\n\n\nbye  ") == "hi there \n\nbye" && UpdateOps.trimNotes("x".repeat(2000)).length <= 501)

    // ---- when to check ----
    val now = 10L * UpdateOps.DAY_MS
    check("first check, a day later: yes; an hour later: no", UpdateOps.shouldCheck(0, now) && UpdateOps.shouldCheck(now - UpdateOps.DAY_MS, now) && !UpdateOps.shouldCheck(now - 3_600_000L, now))
    check("a clock set back counts as due", UpdateOps.shouldCheck(now + 1000, now))

    // ---- the star question ----
    val first = 1_000_000L
    val day = UpdateOps.DAY_MS
    check("not asked too early (launches or days)", !UpdateOps.shouldAskForStar(3, first, first + 10 * day, 0, false) && !UpdateOps.shouldAskForStar(20, first, first + day, 0, false) && !UpdateOps.shouldAskForStar(20, 0L, first + 10 * day, 0, false))
    check("asked after 8 launches and 3 days", UpdateOps.shouldAskForStar(8, first, first + 3 * day, 0, false))
    check("'maybe later' waits for the snooze", !UpdateOps.shouldAskForStar(10, first, first + 5 * day, 23, false) && UpdateOps.shouldAskForStar(23, first, first + 5 * day, 23, false))
    check("'don't ask again' and 'already opened' are final", !UpdateOps.shouldAskForStar(50, first, first + 50 * day, 0, true) && !UpdateOps.shouldAskForStar(50, first, first + 50 * day, Int.MAX_VALUE, false))
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
