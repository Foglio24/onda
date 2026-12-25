package com.onda.seaglass.ui.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.onda.seaglass.core.tr
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PillButton
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * [story], drawn at 360 × 640 with three pixels a point, so that its image is a phone story's 1080 × 1920
 * whatever the screen, and shown scaled down in the room it's given. [layer] records it for [SharedStoryButtons].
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

/** "Salva immagine…", where the listener picks, and "Copia immagine", to paste in a chat: what [layer] recorded. */
@Composable
internal fun SharedStoryButtons(layer: GraphicsLayer, name: String) {
    val scope = rememberCoroutineScope()

    /** The card as an image, from what is on screen. */
    suspend fun image(): ImageBitmap? = runCatching { layer.toImageBitmap() }.getOrNull()

    // In two lines where a language's words don't fit in one.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(tr("Salva immagine…"), Icons.Rounded.Download, prominent = true) {
            scope.launch {
                val bitmap = image() ?: return@launch
                val file = chooseImageFile(name) ?: return@launch
                val saved = withContext(Dispatchers.IO) { runCatching { ImageIO.write(bitmap.toAwtImage(), "png", file) }.getOrDefault(false) }
                Nav.toast(if (saved) tr("Immagine salvata.") else tr("Impossibile salvare l'immagine."))
            }
        }
        PillButton(tr("Copia immagine"), Icons.Rounded.ContentCopy) {
            scope.launch {
                val bitmap = image() ?: return@launch
                val copied = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(ImageSelection(bitmap.toAwtImage()), null) }.isSuccess
                Nav.toast(if (copied) tr("Immagine copiata.") else tr("Impossibile salvare l'immagine."))
            }
        }
    }
}

/** Where to save the card: Windows's own Save dialog, in Pictures, with a PNG name. */
private fun chooseImageFile(name: String): File? {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, tr("Salva immagine…"), java.awt.FileDialog.SAVE)
    File(System.getProperty("user.home"), "Pictures").takeIf { it.isDirectory }?.let { dialog.directory = it.path }
    dialog.file = name
    dialog.isVisible = true
    val chosen = dialog.file ?: return null
    val file = File(dialog.directory, chosen)
    return if (file.extension.equals("png", ignoreCase = true)) file else File(file.path + ".png")
}

/** The card on the clipboard, to paste into a chat or a document. */
private class ImageSelection(private val image: java.awt.Image) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
    override fun getTransferData(flavor: DataFlavor): Any = if (flavor == DataFlavor.imageFlavor) image else throw UnsupportedFlavorException(flavor)
}
