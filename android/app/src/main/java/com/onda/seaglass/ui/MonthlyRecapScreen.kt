package com.onda.seaglass.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.Instant
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as TextStyles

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
internal fun RecapStoryCard(recap: MonthlyRecap, tint: Color) {
    val year = recap.period is RecapPeriod.Year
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
                heading(tr(if (year) "Il tuo anno" else "Il tuo mese"))
                line(periodName(recap.period), 34.sp, FontWeight.ExtraBold, maxLines = 1)
            }
            when {
                recap.listens == 0 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    line(tr(if (year) "Ancora nessun ascolto quest'anno" else "Ancora nessun ascolto questo mese"), 30.sp, FontWeight.ExtraBold)
                    line(tr("Il riepilogo si riempie con la musica che ascolti in Seaglass."), 15.sp, FontWeight.Medium, 0.85f)
                }
                recap.hasFewListens -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    line(tr("Pochi ascolti, per ora"), 30.sp, FontWeight.ExtraBold)
                    line(
                        if (year) tr("%lld ascolti e %lld minuti quest'anno: la classifica compare da %lld ascolti.", recap.listens, recap.minutes, MonthlyRecap.FEW_LISTENS)
                        else tr("%lld ascolti e %lld minuti questo mese: la classifica compare da %lld ascolti.", recap.listens, recap.minutes, MonthlyRecap.FEW_LISTENS),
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
                    if (year) {
                        MonthBars(recap)
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                heading(tr("Artisti"))
                                recap.topArtists.forEachIndexed { place, artist -> line("${place + 1}  ${artist.name}", 14.sp, FontWeight.Bold, maxLines = 1) }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                heading(tr("Brani"))
                                recap.topSongs.forEachIndexed { place, song -> line("${place + 1}  ${song.title}", 14.sp, FontWeight.Bold, maxLines = 1) }
                            }
                        }
                        recap.discoveries?.takeIf { it.isNotEmpty() }?.let { line(tr("%lld artisti ascoltati per la prima volta", it.size), 13.sp, FontWeight.SemiBold, 0.85f) }
                        return@Column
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

/** A year's minutes month by month: the busiest in white, with its name. */
@Composable
private fun MonthBars(recap: MonthlyRecap) {
    val busiest = recap.busiestMonth ?: return
    val most = recap.minutesByMonth.max()
    val style = TextStyle(fontFamily = FontFamily.Default, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.7f))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            tr("Il mese con più musica: %@", Month.of(busiest).getDisplayName(TextStyles.FULL_STANDALONE, L10n.locale)),
            style = style.copy(fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f)), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            recap.minutesByMonth.forEachIndexed { index, minutes ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((40f * minutes / most).coerceAtLeast(2f).dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(Color.White.copy(alpha = if (index + 1 == busiest) 1f else 0.4f)),
                    )
                    Text(Month.of(index + 1).getDisplayName(TextStyles.NARROW_STANDALONE, L10n.locale), style = style, maxLines = 1)
                }
            }
        }
    }
}

/**
 * "Riepilogo del mese" and "Il tuo anno": the card of the month or the year chosen, shared through Android's
 * menu or saved in the gallery, as the listener chooses. Nothing leaves the phone until they do.
 */
@Composable
fun MonthlyRecapScreen(year: Boolean = false) {
    val app = LocalApp.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val recent by ListeningLog.events.collectAsStateWithLifecycle()
    // The log's own plays at once, then with the older ones its archive keeps.
    val events by produceState(recent, recent.size) { value = ListeningLog.everything() }
    val history by Library.history.collectAsStateWithLifecycle()
    val liked by Library.liked.collectAsStateWithLifecycle()
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    var ofYear by rememberSaveable { mutableStateOf(year) }
    val periods = remember(events, ofYear) {
        if (ofYear) MonthlyRecap.years(events).map { RecapPeriod.Year(it) } else MonthlyRecap.months(events).map { RecapPeriod.Month(it) }
    }
    var chosen by remember { mutableStateOf<RecapPeriod?>(null) }
    val period = chosen?.takeIf { it in periods } ?: periods.first()
    // Titles the library knows, for plays recorded without one.
    val recap by produceState<MonthlyRecap?>(null, events, period, history, liked, playlists) {
        value = withContext(Dispatchers.Default) {
            val titles = HashMap<String, String>()
            (history + liked + playlists.flatMap { it.tracks }).forEach { titles.putIfAbsent(it.videoId, it.title) }
            MonthlyRecap.make(events, period) { titles[it] }
        }
    }
    val tint = LocalAccent.current
    val card = rememberGraphicsLayer()
    var picking by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { ScreenTitle(tr(if (ofYear) "Il tuo anno" else "Riepilogo del mese"), Modifier.fillMaxWidth()) }
            item {
                Segmented(listOf(false, true), ofYear, { tr(if (it) "Anno" else "Mese") }, Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp)) { ofYear = it }
            }
            if (periods.size > 1) {
                item {
                    Box {
                        Row(
                            Modifier.clip(CircleShape).background(Ink.copy(alpha = 0.1f)).clickable { picking = true }.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(periodName(period), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Rounded.ExpandMore, tr(if (ofYear) "Anno" else "Mese"), modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                            periods.forEach { option ->
                                DropdownMenuItem(text = { Text(periodName(option)) }, onClick = { chosen = option; picking = false })
                            }
                        }
                    }
                }
            }
            item {
                SharedStory(card, Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp).fillMaxWidth()) { recap?.let { RecapStoryCard(it, tint) } }
            }
            if (recap != null) item {
                val name = when (period) {
                    is RecapPeriod.Month -> period.month.toString()
                    is RecapPeriod.Year -> period.year.toString()
                }
                SharedStoryButtons(card, "Seaglass $name.png", tr(if (ofYear) "Il tuo anno" else "Riepilogo del mese"), Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp))
            }
            item {
                // Like the save button, this can sit half under the player on a software GPU.
                PillButton(tr("Statistiche di ascolto"), Icons.Rounded.BarChart,
                    Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp).fillMaxWidth(),
                    state = null) { app.open("listening-stats") }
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

/** "Statistiche di ascolto", opened from the recap: when the music plays, in a month or in everything the log holds. */
@Composable
fun ListeningStatsScreen() {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val recent by ListeningLog.events.collectAsStateWithLifecycle()
    val events by produceState(recent, recent.size) { value = ListeningLog.everything() }
    val months = remember(events) { MonthlyRecap.months(events) }
    val titles = libraryTitles()
    var everything by rememberSaveable { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<YearMonth?>(null) }
    val month = chosen?.takeIf { it in months } ?: months.first()
    var picking by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { ScreenTitle(tr("Statistiche di ascolto"), Modifier.fillMaxWidth()) }
            item {
                Segmented(listOf(false, true), everything, { tr(if (it) "Sempre" else "Mese") }, Modifier.padding(horizontal = 20.dp).widthIn(max = 340.dp)) { everything = it }
            }
            if (!everything && months.size > 1) {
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
                            months.forEach { option -> DropdownMenuItem(text = { Text(monthName(option)) }, onClick = { chosen = option; picking = false }) }
                        }
                    }
                }
            }
            item {
                ListeningStatsBody(
                    events, month.takeIf { !everything }, titles::get, StatsColors(Ink, Secondary, LocalAccent.current),
                    Modifier.padding(horizontal = 20.dp).widthIn(max = 560.dp),
                )
            }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

/** The titles the library knows, for plays recorded without one. */
@Composable
private fun libraryTitles(): Map<String, String> {
    val history by Library.history.collectAsStateWithLifecycle()
    val liked by Library.liked.collectAsStateWithLifecycle()
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    return remember(history, liked, playlists) {
        HashMap<String, String>().apply { (history + liked + playlists.flatMap { it.tracks }).forEach { putIfAbsent(it.videoId, it.title) } }
    }
}
