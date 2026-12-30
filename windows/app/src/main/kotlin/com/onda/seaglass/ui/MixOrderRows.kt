package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.MixOrder
import com.onda.seaglass.data.MixOrderMode
import com.onda.seaglass.data.MixOrderModel
import com.onda.seaglass.model.Track
import kotlin.math.roundToInt

/**
 * "Ordina per il mix" under the page's own title and choice of the order: what the analysis found, the songs in the order
 * suggested with how each passes into the next, and those that couldn't be placed. The same file on Android and Windows.
 */
fun LazyListScope.mixOrderRows(model: MixOrderModel, state: MixOrderModel.State, colors: StatsColors, artwork: @Composable (Track) -> Unit) {
    item(key = "summary") { Summary(model, state, colors) }
    val placed = state.result.placed
    if (placed.isNotEmpty()) item(key = "suggested") { Header(tr("Ordine suggerito"), colors) }
    itemsIndexed(placed, key = { _, position -> position }) { index, position ->
        Column {
            Song(index + 1, model.tracks[position], colors, artwork) { Badges(state.features[position], state.energyLevel(position), colors) }
            val features = state.features[position]
            val next = placed.getOrNull(index + 1)?.let(state.features::get)
            if (features != null && next != null) Passage(features, next, colors)
        }
    }
    val others = state.result.unplaced
    if (others.isEmpty() || state.running && placed.isEmpty()) return
    item(key = "others") { Header(tr("Senza analisi"), colors) }
    itemsIndexed(others, key = { _, position -> position }) { _, position ->
        val track = model.tracks[position]
        Song(null, track, colors, artwork) {
            if (!state.running) Text(tr(if (model.onDevice(track)) "Analisi non riuscita" else "Non scaricato"), fontSize = 12.sp, color = colors.secondary)
        }
    }
    item(key = "why") {
        Text(
            tr("Questi brani non sono sul dispositivo o non si possono analizzare: restano in fondo, nell'ordine della playlist, e nessun valore viene inventato. Scaricali per includerli."),
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp), fontSize = 13.sp, lineHeight = 17.sp, color = colors.secondary,
        )
    }
}

@Composable
private fun Summary(model: MixOrderModel, state: MixOrderModel.State, colors: StatsColors) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(colors.text.copy(alpha = 0.06f)).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(
        if (state.mode == MixOrderMode.SMOOTH) tr("Brani vicini per tempo, tonalità ed energia: ogni passaggio il più morbido possibile.")
        else tr("Dal brano più calmo al più energico, misurati dall'analisi di AutoMix."),
        fontSize = 14.sp, lineHeight = 19.sp, color = colors.secondary,
    )
    if (state.running && state.toLook > 0) {
        Text(tr("Analisi dei brani sul dispositivo: %lld di %lld", state.looked, state.toLook), fontSize = 15.sp, color = colors.text)
        LinearProgressIndicator({ state.looked.toFloat() / state.toLook }, Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.text.copy(alpha = 0.12f))
    } else {
        Text(tr("Analizzati %lld brani di %lld", state.features.size, model.tracks.size), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
    }
    val (now, before) = state.summary to state.before
    if (now.tempoPairs > 0) Text(tr("Passaggi a tempo: %lld di %lld (prima %lld)", now.tempoClose, now.tempoPairs, before.tempoClose), fontSize = 13.sp, color = colors.secondary)
    if (now.keyPairs > 0) Text(tr("Passaggi in tonalità: %lld di %lld (prima %lld)", now.keysMatch, now.keyPairs, before.keysMatch), fontSize = 13.sp, color = colors.secondary)
}

@Composable
private fun Header(title: String, colors: StatsColors) = Text(
    title, Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp).semantics { heading() },
    fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text,
)

@Composable
private fun Song(number: Int?, track: Track, colors: StatsColors, artwork: @Composable (Track) -> Unit, trailing: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.padding(horizontal = 16.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(number?.toString() ?: "–", Modifier.width(26.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.secondary, textAlign = TextAlign.Center, maxLines = 1)
    artwork(track)
    Column(Modifier.weight(1f)) {
        Text(track.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, fontSize = 13.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    trailing()
}

@Composable
private fun Badges(features: MixFeatures?, energy: Int?, colors: StatsColors) = Column(horizontalAlignment = Alignment.End) {
    if (features == null) return@Column
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val tempo = tr("Tempo incerto")
        val key = tr("Tonalità incerta")
        Text(
            features.tempo?.let { "${it.roundToInt()} BPM" } ?: "– BPM", Modifier.semantics { if (features.tempo == null) contentDescription = tempo },
            fontSize = 12.sp, color = if (features.tempo == null) colors.secondary else colors.text, maxLines = 1,
        )
        Text(
            features.camelotCode ?: "–", Modifier.semantics { if (features.camelot == null) contentDescription = key },
            fontSize = 12.sp, color = if (features.camelot == null) colors.secondary else colors.text, maxLines = 1,
        )
    }
    if (energy != null) {
        val description = tr("Energia %lld su 5", energy)
        Text("●".repeat(energy) + "○".repeat(5 - energy), Modifier.semantics { contentDescription = description }, fontSize = 9.sp, color = colors.accent, maxLines = 1)
    }
}

/** How a song passes into the next, where both are known. */
@Composable
private fun Passage(from: MixFeatures, to: MixFeatures, colors: StatsColors) {
    val fits = listOfNotNull(
        tr("A tempo").takeIf { MixOrder.tempoClose(from, to) == true }, tr("In tonalità").takeIf { MixOrder.keysMatch(from, to) == true },
    )
    if (fits.isNotEmpty()) Text("↓ " + fits.joinToString(" · "), Modifier.padding(start = 54.dp), fontSize = 12.sp, color = colors.accent)
}
