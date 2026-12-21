package com.onda.seaglass.data

import com.onda.seaglass.BuildConfig
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.tr
import okhttp3.Request
import org.json.JSONArray

/**
 * New versions of the Android app, published on GitHub as releases tagged `android-vX.Y.Z`, never
 * marked "Latest" (that is the iPhone app's release). [SelfUpdate] downloads and installs them.
 */
object Updates {
    data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String?,
        val pageUrl: String,
        /** The APK's size and SHA-256 (lowercase hex) as GitHub lists them, to check the download against. */
        val apkSize: Long? = null,
        val apkDigest: String? = null,
    ) {
        /**
         * Seaglass can download and install it itself: the release's own APK, with a size and a
         * checksum to verify it against. Otherwise the APK opens in the browser, as before.
         */
        val installable: Boolean
            get() = apkUrl != null && isReleaseAsset(apkUrl, version) && (apkSize ?: 0) > 0 && apkDigest != null
    }

    /** What happens when a new version is out (Impostazioni › Aggiornamenti › Nuove versioni), as on the Mac. */
    enum class Mode(val key: String) {
        NOTIFY("notify"), INSTALL("install");

        val title: String
            get() = when (this) {
                NOTIFY -> tr("Avvisami")
                INSTALL -> tr("Installa in automatico")
            }
    }

    private const val RELEASES = "https://api.github.com/repos/Foglio24/onda/releases?per_page=30"
    private const val DOWNLOADS = "https://github.com/Foglio24/onda/releases/download/"

    /** The newest Android release, or null when GitHub has none. */
    suspend fun latest(): Release? {
        val request = Request.Builder().url(RELEASES).header("Accept", "application/vnd.github+json").build()
        return newest(JSONArray(Http.text(request)), wants32 = android.os.Build.SUPPORTED_64_BIT_ABIS.isEmpty())
    }

    /**
     * The newest Android release in GitHub's list, with the APK for this phone: "-32bit" on 32-bit
     * ARM phones, otherwise the arm64 one. Entries that aren't what they should be are skipped.
     */
    fun newest(releases: JSONArray, wants32: Boolean): Release? =
        (0 until releases.length()).mapNotNull { releases.optJSONObject(it) }
            .filter { it.optString("tag_name").startsWith("android-v") && !it.optBoolean("draft") }
            .mapNotNull { release ->
                val version = release.optString("tag_name").removePrefix("android-v")
                if (!Regex("""\d+(\.\d+){1,3}""").matches(version)) return@mapNotNull null
                val assets = release.optJSONArray("assets") ?: JSONArray()
                val apks = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                    .filter { it.optString("name").endsWith(".apk") }
                val apk = apks.firstOrNull { it.optString("name").contains("-32bit") == wants32 } ?: apks.firstOrNull()
                Release(
                    version = version,
                    notes = release.optString("body"),
                    apkUrl = apk?.optString("browser_download_url")?.takeIf { it.isNotEmpty() },
                    pageUrl = release.optString("html_url").takeIf { it.startsWith("https://github.com/") }
                        ?: "https://github.com/Foglio24/onda/releases",
                    apkSize = apk?.optLong("size", 0)?.takeIf { it > 0 },
                    apkDigest = apk?.optString("digest")?.let(::sha256Of),
                )
            }
            .maxWithOrNull { a, b -> compare(a.version, b.version) }

    /** GitHub's "sha256:…" digest as lowercase hex, or null when it's missing or another kind. */
    fun sha256Of(digest: String): String? =
        digest.removePrefix("sha256:").lowercase().takeIf { digest.startsWith("sha256:") && Regex("[0-9a-f]{64}").matches(it) }

    /** The release's own file on GitHub, and nothing else: no other host, repository or release. */
    fun isReleaseAsset(url: String, version: String): Boolean {
        val prefix = "${DOWNLOADS}android-v$version/"
        if (!url.startsWith(prefix)) return false
        val name = url.removePrefix(prefix)
        return name.endsWith(".apk") && Regex("[A-Za-z0-9._-]+").matches(name) && !name.startsWith(".")
    }

    /**
     * A new APK may replace the installed app only if it carries every certificate the app is signed
     * with (by SHA-256): the same key, or a later one whose history includes it.
     */
    fun signersMatch(installed: Set<String>, archive: Set<String>): Boolean = installed.isNotEmpty() && archive.containsAll(installed)

    fun isNewer(release: Release) = compare(release.version, BuildConfig.VERSION_NAME) > 0

    /** Compares "1.2.10" with "1.2.9" number by number. */
    fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val difference = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (difference != 0) return difference
        }
        return 0
    }
}
