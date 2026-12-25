package com.onda.seaglass.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.onda.seaglass.BuildConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.FileNotFoundException

/**
 * Hands the covers to the car's screen: Android Auto shows pictures only from an app's provider, not from
 * the network. An address holds the cover's own, and only YouTube's covers are fetched (through the app's
 * image cache): whoever else reads it gets nothing but public pictures.
 */
class ArtworkProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val url = address(uri)?.takeIf { mode == "r" } ?: throw FileNotFoundException()
        val context = requireNotNull(context)
        val images = SingletonImageLoader.get(context)
        images.diskCache?.openSnapshot(url)?.use { return ParcelFileDescriptor.open(it.data.toFile(), ParcelFileDescriptor.MODE_READ_ONLY) }
        // Called on one of the system's threads for it, never the app's main one.
        val answer = runBlocking { withTimeoutOrNull(10_000) { images.execute(ImageRequest.Builder(context).data(url).diskCacheKey(url).build()) } }
        if (answer == null || answer is ErrorResult) throw FileNotFoundException()
        val snapshot = images.diskCache?.openSnapshot(url) ?: throw FileNotFoundException()
        // Open, the file can be read to its end even if the cache drops it meanwhile.
        return snapshot.use { ParcelFileDescriptor.open(it.data.toFile(), ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.artwork"
        private val hosts = listOf("googleusercontent.com", "ggpht.com", "ytimg.com")
        private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        /** The provider's address for the cover at [url], or null when it isn't one of YouTube's. */
        fun uri(url: String?): Uri? = url?.takeIf(::isCover)
            ?.let { Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(Base64.encodeToString(it.toByteArray(), FLAGS)).build() }

        /** The cover's own address in [uri], or null. */
        fun address(uri: Uri): String? =
            runCatching { String(Base64.decode(uri.lastPathSegment.orEmpty(), FLAGS)) }.getOrNull()?.takeIf(::isCover)

        private fun isCover(url: String): Boolean {
            val address = url.toHttpUrlOrNull() ?: return false
            return address.isHttps && address.port == 443 && hosts.any { address.host == it || address.host.endsWith(".$it") }
        }
    }
}
