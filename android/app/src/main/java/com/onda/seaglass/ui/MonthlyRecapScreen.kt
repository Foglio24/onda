package com.onda.seaglass.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Sharing
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.MonthlyRecap
import com.onda.seaglass.data.RecapPeriod
import com.onda.seaglass.data.SongDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "Dicembre 2026", in the app's language. */
private fun monthName(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("LLLL yyyy", L10n.locale)).replaceFirstChar { it.titlecase(L10n.locale) }

private fun periodName(period: RecapPeriod): String = when (period) {
    is RecapPeriod.Month -> monthName(period.month)
    is RecapPeriod.Year -> period.year.toString()
}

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
                line(Sharing.HOST, 11.sp, FontWeight.Medium, 0.75f, maxLines = 1)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                heading(tr("Il tuo mese"))
                line(periodName(recap.period), 34.sp, FontWeight.ExtraBold, maxLines = 1)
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
                val day = Instant.ofEpochMilli(from).atZone(ZoneId.systemDefault()).toLocalDate()
                line(tr("Ascolti registrati su questo dispositivo dal %@.", SongDetails.format(day)), 11.sp, FontWeight.Medium, 0.7f)
            }
        }
    }
}

/**
 * "Riepilogo del mese": the card of the month chosen, shared through Android's menu or saved in the gallery,
 * as the listener chooses. Nothing leaves the phone until they do.
 */
@Composable
fun MonthlyRecapScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val events by ListeningLog.events.collectAsStateWithLifecycle()
    val history by Library.history.collectAsStateWithLifecycle()
    val liked by Library.liked.collectAsStateWithLifecycle()
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    val months = remember(events) { MonthlyRecap.months(events) }
    var chosen by remember { mutableStateOf<YearMonth?>(null) }
    val month = chosen?.takeIf { it in months } ?: months.first()
    // Titles the library knows, for plays recorded without one.
    val recap = remember(events, month, history, liked, playlists) {
        val titles = HashMap<String, String>()
        (history + liked + playlists.flatMap { it.tracks }).forEach { titles.putIfAbsent(it.videoId, it.title) }
        MonthlyRecap.make(events, month) { titles[it] }
    }
    val tint = LocalAccent.current
    val card = rememberGraphicsLayer()
    var picking by remember { mutableStateOf(false) }

    /** The card as a PNG image, made away from the main thread from what is on screen. */
    suspend fun image(): Bitmap? = runCatching { card.toImageBitmap().asAndroidBitmap() }.getOrNull()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { ScreenTitle(tr("Riepilogo del mese"), Modifier.fillMaxWidth()) }
            if (months.size > 1) {
                item {
                    Box {
                        Row(
                            Modifier.clip(CircleShape).background(Ink.copy(alpha = 0.1f)).clickable { picking = true }.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(monthName(month), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Rounded.ExpandMore, tr("Mese"), modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                            months.forEach { option ->
                                DropdownMenuItem(text = { Text(monthName(option)) }, onClick = { chosen = option; picking = false })
                            }
                        }
                    }
                }
            }
            item {
                // Drawn at three pixels a point, so the image is 1080 × 1920 whatever the screen, and shown scaled down.
                BoxWithConstraints(
                    Modifier
                        .padding(horizontal = 20.dp)
                        .widthIn(max = 340.dp)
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
                        ) { RecapStoryCard(recap, tint) }
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(tr("Condividi"), Icons.Rounded.IosShare, Modifier.weight(1f), filled = true) {
                        scope.launch {
                            val bitmap = image() ?: return@launch
                            share(context, bitmap, month)
                        }
                    }
                    PillButton(tr("Salva nella galleria"), Icons.Rounded.Download, Modifier.weight(1f)) {
                        scope.launch {
                            val bitmap = image() ?: return@launch
                            val saved = saveToGallery(context, bitmap, month)
                            Toast.makeText(context, if (saved) tr("Immagine salvata nella galleria.") else tr("Impossibile salvare l'immagine."), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tr("Solo dati registrati su questo dispositivo: un ascolto conta da 30 secondi in su (metà di un brano più breve di un minuto), un brano ripreso dove era rimasto conta una volta, pause e salti nel brano non aggiungono ascolti. Le demo non contano."),
                        fontSize = 13.sp, color = Secondary,
                    )
                    Text(tr("L'immagine resta sul dispositivo finché non scegli tu di condividerla o salvarla."), fontSize = 13.sp, color = Secondary)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

private fun fileName(month: YearMonth) = "Seaglass $month.png"

/** Through Android's share menu, from a file in the app's cache that only the app chosen may read. */
private suspend fun share(context: Context, bitmap: Bitmap, month: YearMonth) {
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val folder = File(context.cacheDir, "recap").apply { deleteRecursively(); mkdirs() }
            File(folder, fileName(month)).also { file -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }.getOrNull()
    } ?: return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, tr("Riepilogo del mese")))
}

/** Into the gallery's Pictures/Seaglass (no permission needed from Android 10). */
private suspend fun saveToGallery(context: Context, bitmap: Bitmap, month: YearMonth): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName(month))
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
