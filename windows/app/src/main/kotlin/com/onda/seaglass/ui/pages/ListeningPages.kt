package com.onda.seaglass.ui.pages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.MonthlyRecap
import com.onda.seaglass.data.SmartCollections
import com.onda.seaglass.model.Track
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.PlayShuffleButtons
import com.onda.seaglass.ui.TrackList
import com.onda.seaglass.ui.mixBlack
import com.onda.seaglass.ui.titleWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.text.NumberFormat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.imageio.ImageIO

/**
 * The library's smart collections that Windows adds to its own Scaricati and Cronologia, as on the
 * iPhone: lists that update by themselves from what this computer keeps, never stored or synced.
 */
enum class SmartCollection(val key: String, val icon: ImageVector, val tint: Color) {
    RECENT("recent", Icons.Rounded.Schedule, Color(0xFF5856D6)),
    FORGOTTEN("forgotten", Icons.Rounded.HeartBroken, Color(0xFFFF3B30));

    val title: String
        get() = when (this) {
            RECENT -> tr("Ascoltati di recente")
            FORGOTTEN -> tr("Preferiti che ascolti poco")
        }

    fun tracks(liked: List<Track>, history: List<Track>, events: List<com.onda.seaglass.data.ListenEvent>): List<Track> = when (this) {
        RECENT -> SmartCollections.recent(history)
        FORGOTTEN -> SmartCollections.forgottenFavourites(liked, events, history).tracks
    }

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: RECENT
    }
}

private fun longDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(L10n.locale))

/** One smart collection: its rule in words, then its songs. */
@Composable
fun SmartCollectionPage(key: String) {
    val kind = SmartCollection.of(key)
    val palette = LocalPalette.current
    val liked by Library.liked.collectAsState()
    val history by Library.history.collectAsState()
    val events by ListeningLog.events.collectAsState()
    val tracks = remember(kind, liked, history, events) { kind.tracks(liked, history, events) }
    val rule = when (kind) {
        SmartCollection.RECENT -> tr("Gli ultimi %lld brani che hai avviato, dal più recente, presi dalla cronologia.", SmartCollections.RECENT_LIMIT)
        SmartCollection.FORGOTTEN -> SmartCollections.forgottenFavourites(liked, events, history).since?.let { since ->
            tr("Preferiti con al massimo un ascolto di almeno 30 secondi dal %@: da quel giorno Seaglass registra gli ascolti su questo dispositivo.", longDate(since))
        } ?: tr("Su questo dispositivo non ci sono ancora ascolti registrati: compaiono i preferiti che non sono nella cronologia.")
    }
    Page {
        Text(kind.title, fontSize = 34.sp, fontWeight = palette.titleWeight, color = palette.text, modifier = Modifier.padding(bottom = 6.dp))
        Text(rule, fontSize = 13.sp, color = palette.secondary, modifier = Modifier.padding(bottom = 14.dp).widthIn(max = 640.dp))
        if (tracks.isEmpty()) {
            val (title, detail) = when (kind) {
                SmartCollection.RECENT -> tr("Ancora nessun ascolto") to tr("Qui compaiono gli ultimi %lld brani che avvii, dal più recente.", SmartCollections.RECENT_LIMIT)
                SmartCollection.FORGOTTEN -> if (liked.isEmpty()) {
                    tr("Nessun preferito") to tr("Metti il cuore ai brani: quelli che ascolti poco compariranno qui.")
                } else {
                    tr("Ascolti spesso tutti i tuoi preferiti") to tr("Nessun preferito rientra nella regola qui sopra.")
                }
            }
            EmptyState(kind.icon, title, detail)
        } else {
            Row(Modifier.padding(bottom = 12.dp)) { PlayShuffleButtons(tracks, kind.title) }
            TrackList(tracks, kind.title)
        }
    }
}

/** "Dicembre 2026", in the app's language. */
private fun monthName(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("LLLL yyyy", L10n.locale)).replaceFirstChar { it.titlecase(L10n.locale) }

/**
 * The monthly recap as a story (9:16), as on the iPhone: what [MonthlyRecap] found, drawn at 360 × 640 so the
 * image, made at three times that, is a phone story's 1080 × 1920 pixels. It reads nothing from the theme
 * (the system font, white on the [tint]'s gradient), so the image is the same in every style.
 */
@Composable
private fun RecapStoryCard(recap: MonthlyRecap, tint: Color) {
    val numbers = remember { NumberFormat.getIntegerInstance(L10n.locale) }
    @Composable
    fun line(text: String, size: TextUnit, weight: FontWeight, alpha: Float = 1f, maxLines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
        Text(
            text, modifier,
            style = TextStyle(fontFamily = FontFamily.Default, fontSize = size, fontWeight = weight, color = Color.White.copy(alpha = alpha)),
            maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        )
    }
    @Composable
    fun heading(text: String) = line(text.uppercase(L10n.locale), 13.sp, FontWeight.Bold, 0.75f)

    Box(
        Modifier
            .requiredSize(360.dp, 640.dp)
            .background(Brush.verticalGradient(listOf(mixBlack(tint, 0.1f), mixBlack(tint, 0.62f), Color.Black))),
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.09f), 170.dp.toPx(), Offset(size.width / 2 + 150.dp.toPx(), size.height / 2 - 260.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.05f), 140.dp.toPx(), Offset(size.width / 2 - 160.dp.toPx(), size.height / 2 + 250.dp.toPx()))
        }
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                line("Seaglass", 15.sp, FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                // Whoever sees the shared image can find the app.
                line(com.onda.seaglass.core.Sharing.HOST, 11.sp, FontWeight.Medium, 0.75f, maxLines = 1)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                heading(tr("Il tuo mese"))
                line(monthName(recap.month), 34.sp, FontWeight.ExtraBold, maxLines = 1)
            }
            when {
                recap.listens == 0 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    line(tr("Ancora nessun ascolto questo mese"), 30.sp, FontWeight.ExtraBold)
                    line(tr("Il riepilogo si riempie con la musica che ascolti in Seaglass."), 15.sp, FontWeight.Medium, 0.85f)
                }
                recap.hasFewListens -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    line(tr("Pochi ascolti, per ora"), 30.sp, FontWeight.ExtraBold)
                    line(
                        tr("%lld ascolti e %lld minuti questo mese: la classifica compare da %lld ascolti.", recap.listens, recap.minutes, MonthlyRecap.FEW_LISTENS),
                        15.sp, FontWeight.Medium, 0.85f,
                    )
                    recap.topArtists.firstOrNull()?.let { line(tr("Finora più di tutti: %@", it.name), 15.sp, FontWeight.Bold, maxLines = 1) }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column {
                        line(numbers.format(recap.minutes), 64.sp, FontWeight.Black, maxLines = 1)
                        line(tr("minuti di ascolto"), 16.sp, FontWeight.SemiBold)
                        line(tr("%lld ascolti · %lld artisti", recap.listens, recap.artistCount), 13.sp, FontWeight.Medium, 0.75f, modifier = Modifier.padding(top = 4.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        heading(tr("Artisti più ascoltati"))
                        recap.topArtists.forEachIndexed { place, artist ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                line("${place + 1}", 15.sp, FontWeight.ExtraBold, 0.7f, modifier = Modifier.width(18.dp))
                                Spacer(Modifier.width(10.dp))
                                line(artist.name, 17.sp, FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(6.dp))
                                line(tr("%lld ascolti", artist.listens), 12.sp, FontWeight.Medium, 0.75f, maxLines = 1)
                            }
                        }
                    }
                    recap.topSongs.firstOrNull()?.let { song ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            heading(tr("Brano del mese"))
                            line(song.title, 17.sp, FontWeight.Bold, maxLines = 1)
                            line(song.artist, 13.sp, FontWeight.Medium, 0.75f, maxLines = 1)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        heading(tr("Nuove scoperte"))
                        val found = recap.discoveries
                        when {
                            found == null -> line(tr("Si contano dal mese dopo l'inizio dei dati."), 13.sp, FontWeight.Medium, 0.8f)
                            found.isEmpty() -> line(tr("Nessun artista nuovo questo mese"), 15.sp, FontWeight.SemiBold)
                            else -> {
                                line(tr("%lld artisti ascoltati per la prima volta", found.size), 15.sp, FontWeight.SemiBold)
                                line(found.take(3).joinToString(" · "), 13.sp, FontWeight.Medium, 0.8f, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            recap.coveredFrom?.let { from ->
                line(tr("Ascolti registrati su questo dispositivo dal %@.", longDate(from)), 11.sp, FontWeight.Medium, 0.7f)
            }
        }
    }
}

/**
 * "Riepilogo del mese": the card of the month chosen, saved as a PNG where the listener picks or copied
 * to paste in a chat. Nothing leaves the computer until they do.
 */
@Composable
fun MonthlyRecapPage() {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val events by ListeningLog.events.collectAsState()
    val history by Library.history.collectAsState()
    val liked by Library.liked.collectAsState()
    val playlists by Library.playlists.collectAsState()
    val months = remember(events) { MonthlyRecap.months(events) }
    var chosen by remember { mutableStateOf<YearMonth?>(null) }
    val month = chosen?.takeIf { it in months } ?: months.first()
    // Titles the library knows, for plays recorded without one.
    val recap = remember(events, month, history, liked, playlists) {
        val titles = HashMap<String, String>()
        (history + liked + playlists.flatMap { it.tracks }).forEach { titles.putIfAbsent(it.videoId, it.title) }
        MonthlyRecap.make(events, month) { titles[it] }
    }
    val card = rememberGraphicsLayer()
    var picking by remember { mutableStateOf(false) }

    /** The card as an image, from what is on screen. */
    suspend fun image(): ImageBitmap? = runCatching { card.toImageBitmap() }.getOrNull()

    Page {
        Text(tr("Riepilogo del mese"), fontSize = 34.sp, fontWeight = palette.titleWeight, color = palette.text, modifier = Modifier.padding(bottom = 14.dp))
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (months.size > 1) {
                Box {
                    Row(
                        Modifier.clip(CircleShape).background(palette.cardHover).clickable { picking = true }.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(monthName(month), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.ExpandMore, tr("Mese"), Modifier.size(20.dp), tint = palette.text)
                    }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        months.forEach { option ->
                            DropdownMenuItem(text = { Text(monthName(option)) }, onClick = { chosen = option; picking = false })
                        }
                    }
                }
            }
            // Drawn at three pixels a point, so the image is 1080 × 1920 whatever the screen, and shown scaled down.
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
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
                                card.record { this@drawWithContent.drawContent() }
                                drawLayer(card)
                            },
                    ) { RecapStoryCard(recap, palette.accent) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(tr("Salva immagine…"), Icons.Rounded.Download, prominent = true) {
                    scope.launch {
                        val bitmap = image() ?: return@launch
                        val file = chooseImageFile("Seaglass $month.png") ?: return@launch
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
            Text(
                tr("Solo dati registrati su questo dispositivo: un ascolto conta da 30 secondi in su (metà di un brano più breve di un minuto), un brano ripreso dove era rimasto conta una volta, pause e salti nel brano non aggiungono ascolti. Le demo non contano."),
                fontSize = 13.sp, color = palette.secondary,
            )
            Text(tr("L'immagine resta sul dispositivo finché non scegli tu di condividerla o salvarla."), fontSize = 13.sp, color = palette.secondary)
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
