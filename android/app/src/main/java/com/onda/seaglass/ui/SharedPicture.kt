package com.onda.seaglass.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.onda.seaglass.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A story (9:16) to share: [story] is drawn into [layer] at 360 × 640 points and three pixels a point, so its
 * image is 1080 × 1920 whatever the screen, and shown scaled down.
 */
@Composable
internal fun SharedStory(layer: GraphicsLayer, modifier: Modifier = Modifier, story: @Composable () -> Unit) {
    BoxWithConstraints(
        modifier
            .aspectRatio(9f / 16f)
            .shadow(18.dp, RoundedCornerShape(26.dp), ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .clip(RoundedCornerShape(26.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val scale = constraints.maxWidth / 1080f
        CompositionLocalProvider(LocalDensity provides Density(3f, 1f)) {
            // Its own size is the image's (larger than the space it's shown in): centred, then scaled to fit.
            Box(
                Modifier
                    .requiredSize(360.dp, 640.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
            ) { story() }
        }
    }
}

/** "Condividi" and "Salva" (in the gallery) for what [layer] holds; [name]: the file's, [title]: of Android's menu. */
@Composable
internal fun SharedStoryButtons(layer: GraphicsLayer, name: String, title: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    suspend fun image(): Bitmap? = runCatching { layer.toImageBitmap().asAndroidBitmap() }.getOrNull()
    fun failed() = Toast.makeText(context, tr("Impossibile salvare l'immagine."), Toast.LENGTH_SHORT).show()
    Row(modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton(tr("Condividi"), Icons.Rounded.IosShare, Modifier.weight(1f), filled = true) {
            scope.launch {
                val file = image()?.let { cached(context, it, name) } ?: return@launch failed()
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, title))
            }
        }
        // Not glass: on the recap it opens cut by the screen's edge, half under the glass bar, and that froze
        // CI's emulator within a few openings (see HANDOFF.md, "Traps already hit").
        PillButton(tr("Salva"), Icons.Rounded.Download, Modifier.weight(1f), state = null) {
            scope.launch {
                if (image()?.let { saveToGallery(context, it, name) } == true) {
                    Toast.makeText(context, tr("Immagine salvata nella galleria."), Toast.LENGTH_SHORT).show()
                } else {
                    failed()
                }
            }
        }
    }
}

/** In the app's cache, where only the app chosen in Android's menu may read it (see res/xml/shared_files.xml). */
private suspend fun cached(context: Context, bitmap: Bitmap, name: String): File? = withContext(Dispatchers.IO) {
    runCatching {
        val folder = File(context.cacheDir, "recap").apply { deleteRecursively(); mkdirs() }
        File(folder, name).also { file -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }.getOrNull()
}

/** Into the gallery's Pictures/Seaglass (no permission needed from Android 10). */
private suspend fun saveToGallery(context: Context, bitmap: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Seaglass")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        val written = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: false
        if (!written) {
            resolver.delete(uri, null, null)
            return@runCatching false
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        true
    }.getOrDefault(false)
}
