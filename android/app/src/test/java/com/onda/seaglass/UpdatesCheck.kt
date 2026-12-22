package com.onda.seaglass

import com.onda.seaglass.data.Updates
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's own updates: which release and APK it picks from GitHub's list, and what it accepts to install. */
class UpdatesCheck {
    private val digest = "a7c913043c105e44c8a1f65db2421c402e7438f122df3f8f6bc50233ba23545d"

    private val releases = JSONArray(
        """[
          {"tag_name":"v1.47.0","html_url":"https://github.com/Foglio24/onda/releases/tag/v1.47.0","assets":[{"name":"Seaglass.ipa"}]},
          {"tag_name":"android-v0.10.0","draft":true,"assets":[]},
          {"tag_name":"android-v0.9.0","body":"Notes","html_url":"https://github.com/Foglio24/onda/releases/tag/android-v0.9.0","assets":[
            {"name":"Seaglass-0.9.0-32bit.apk","size":25040480,"digest":"sha256:2a8a936b3b979cbe44efe973f2c74183b34475555e463348eca3e87412221dbd",
             "browser_download_url":"https://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0-32bit.apk"},
            {"name":"Seaglass-0.9.0.apk","size":27166310,"digest":"sha256:$digest",
             "browser_download_url":"https://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0.apk"},
            null, "not an asset"
          ]},
          {"tag_name":"android-v0.8.0","assets":[]},
          {"tag_name":"android-vbroken","assets":[]},
          "not a release", null
        ]""",
    )

    @Test
    fun picksTheNewestAndroidReleaseAndThePhonesApk() {
        val arm64 = Updates.newest(releases, wants32 = false)
        assertEquals("0.9.0", arm64?.version)
        assertEquals("Notes", arm64?.notes)
        assertEquals("https://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0.apk", arm64?.apkUrl)
        assertEquals(27166310L, arm64?.apkSize)
        assertEquals(digest, arm64?.apkDigest)
        assertTrue(arm64?.installable == true)

        val arm32 = Updates.newest(releases, wants32 = true)
        assertEquals("https://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0-32bit.apk", arm32?.apkUrl)
        assertEquals(25040480L, arm32?.apkSize)

        assertNull(Updates.newest(JSONArray("[]"), wants32 = false))
    }

    @Test
    fun installsOnlyTheReleasesOwnCheckedFile() {
        val url = "https://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0.apk"
        assertTrue(Updates.isReleaseAsset(url, "0.9.0"))
        // Another release, repository, host or path.
        assertFalse(Updates.isReleaseAsset(url, "0.9.1"))
        assertFalse(Updates.isReleaseAsset("https://github.com/someone/onda/releases/download/android-v0.9.0/Seaglass-0.9.0.apk", "0.9.0"))
        assertFalse(Updates.isReleaseAsset("http://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0.apk", "0.9.0"))
        assertFalse(Updates.isReleaseAsset("https://github.com/Foglio24/onda/releases/download/android-v0.9.0/../v1.0/Seaglass.apk", "0.9.0"))
        assertFalse(Updates.isReleaseAsset("https://github.com/Foglio24/onda/releases/download/android-v0.9.0/Seaglass-0.9.0.zip", "0.9.0"))

        val release = Updates.Release("0.9.0", "", url, "https://github.com/Foglio24/onda/releases", 27166310L, digest)
        assertTrue(release.installable)
        // Without a size or a checksum to check it against, the APK goes to the browser as before.
        assertFalse(release.copy(apkDigest = null).installable)
        assertFalse(release.copy(apkSize = null).installable)
        assertFalse(release.copy(apkUrl = null).installable)
    }

    @Test
    fun readsGitHubsDigest() {
        assertEquals(digest, Updates.sha256Of("sha256:$digest"))
        assertEquals(digest, Updates.sha256Of("sha256:${digest.uppercase()}"))
        assertNull(Updates.sha256Of("sha512:$digest"))
        assertNull(Updates.sha256Of("sha256:abc"))
        assertNull(Updates.sha256Of(""))
    }

    @Test
    fun comparesVersionsNumberByNumber() {
        assertTrue(Updates.compare("0.10.0", "0.9.0") > 0)
        assertTrue(Updates.compare("1.2.9", "1.2.10") < 0)
        assertEquals(0, Updates.compare("1.0", "1.0.0"))
    }

    @Test
    fun acceptsOnlyTheInstalledAppsSigner() {
        val ours = setOf("b60978d57390426f32b33115f9c85b486b4b8a9e4d3cf5e6456d20e3ef8bfcd7")
        assertTrue(Updates.signersMatch(ours, ours))
        // A rotated key keeps the old one in its history.
        assertTrue(Updates.signersMatch(ours, ours + "0".repeat(64)))
        assertFalse(Updates.signersMatch(ours, setOf("1".repeat(64))))
        assertFalse(Updates.signersMatch(emptySet(), ours))
    }

    /** What Android wants before it lets Seaglass install an update, and then install it without asking (12 and later). */
    @Test
    fun declaresWhatInstallingNeeds() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        for (permission in listOf("REQUEST_INSTALL_PACKAGES", "UPDATE_PACKAGES_WITHOUT_USER_ACTION", "RECEIVE_BOOT_COMPLETED")) {
            assertTrue(permission, "\"android.permission.$permission\"" in manifest)
        }
    }
}
