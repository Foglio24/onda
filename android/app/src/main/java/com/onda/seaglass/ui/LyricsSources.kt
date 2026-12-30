package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onda.seaglass.data.LyricsEditing
import com.onda.seaglass.data.LyricsDelays
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.LyricsTiming

/**
 * "Fonte del testo": every version of the playing song's lyrics that was found, how closely each follows
 * the voice, and the one in use. The choice is remembered for the song.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsSourceSheet(lyrics: PlayerLyrics) {
    val versions = lyrics.versions
    val current = lyrics.current
    ModalBottomSheet(
        onDismissRequest = { lyrics.choosing = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DialogColor.copy(alpha = 0.97f),
        dragHandle = null,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text(tr("Fonte del testo"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (current != null) Text(tr("Attuale: %@", current.title), color = Secondary, fontSize = 14.sp)
            }
            HorizontalDivider(color = LocalPalette.current.separator)
            if (lyrics.lyrics is LyricsState.Synced) {
                DelayRow(lyrics.delay, lyrics::moveTo)
                HorizontalDivider(color = LocalPalette.current.separator)
            }
            if ((versions?.size ?: 0) > 1) {
                Row(
                    Modifier.fillMaxWidth().clickable { lyrics.tryAnother() }.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(24.dp), tint = Ink.copy(alpha = 0.9f))
                    Column(Modifier.padding(start = 18.dp)) {
                        Text(tr("Prova un'altra fonte"), fontSize = 16.sp)
                        Text(tr("Passa alla versione successiva, se questa non va bene"), color = Secondary, fontSize = 13.sp)
                    }
                }
                HorizontalDivider(color = LocalPalette.current.separator)
            }
            SourceRow(tr("Automatica"), tr("La migliore trovata"), null, lyrics.chosen == null) { lyrics.choose(null) }
            when {
                versions == null -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = LocalAccent.current, strokeWidth = 2.5.dp)
                }
                versions.isEmpty() -> Text(
                    tr("Nessuna fonte ha il testo di questo brano."), Modifier.padding(horizontal = 20.dp, vertical = 14.dp), color = Secondary, fontSize = 15.sp,
                )
                else -> versions.forEach { version ->
                    SourceRow(version.title, version.duration?.let(::formatDuration), version.timing, lyrics.chosen == version.id) { lyrics.choose(version) }
                }
            }
            HorizontalDivider(color = LocalPalette.current.separator)
            Row(
                Modifier.fillMaxWidth().clickable { lyrics.choosing = false; lyrics.editing = true }.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Edit, null, Modifier.size(24.dp), tint = Ink.copy(alpha = 0.9f))
                Text(tr("Scrivi o correggi il testo"), Modifier.padding(start = 18.dp), fontSize = 16.sp)
            }
        }
    }
}

/**
 * "Scrivi o correggi il testo": the user's own words for the song, kept on the phone (see [com.onda.seaglass.data.LyricsEditing]
 * for how they keep following the voice).
 */
@Composable
internal fun LyricsEditor(lyrics: PlayerLyrics) {
    val before = remember { LyricsEditing.text(lyrics.found) }
    var text by rememberSaveable { mutableStateOf(before) }
    var removing by remember { mutableStateOf(false) }
    val hasOwn = remember { lyrics.hasOwn }
    // (A tap outside doesn't throw away what was typed.)
    Dialog({ lyrics.editing = false }, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier.safeDrawingPadding().imePadding().padding(12.dp).widthIn(max = 640.dp).fillMaxSize()
                .clip(RoundedCornerShape(24.dp)).background(DialogColor).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("Scrivi o correggi il testo"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                tr("Una riga per verso: se cambi le parole, i tempi restano. Puoi anche incollare un testo con i suoi tempi (.lrc)."),
                color = Secondary, fontSize = 13.sp, lineHeight = 17.sp,
            )
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().weight(1f), label = { Text(tr("Testo del brano")) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasOwn) TextButton({ removing = true }) { Text(tr("Elimina il tuo testo"), color = Color(0xFFFF453A)) }
                Spacer(Modifier.weight(1f))
                TextButton({ lyrics.editing = false }) { Text(tr("Annulla")) }
                TextButton({ lyrics.write(text); lyrics.editing = false }, enabled = text.isNotBlank() && text != before) { Text(tr("Salva")) }
            }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(tr("Eliminare il testo che hai scritto?")) },
            confirmButton = { TextButton({ removing = false; lyrics.editing = false; lyrics.removeOwn() }) { Text(tr("Elimina il tuo testo")) } },
            dismissButton = { TextButton({ removing = false }) { Text(tr("Annulla")) } },
        )
    }
}

/** "Tempo del testo": the lyrics half a second earlier or later at a time, for those that don't follow this recording. */
@Composable
internal fun DelayRow(delay: Double, onChange: (Double) -> Unit) {
    @Composable
    fun step(icon: ImageVector, description: String, by: Double) {
        val to = delay + by
        val can = to in -LyricsDelays.LIMIT..LyricsDelays.LIMIT
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Ink.copy(alpha = if (can) 0.12f else 0.05f)).clickable(enabled = can) { onChange(to) },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, description, tint = Ink.copy(alpha = if (can) 0.9f else 0.3f)) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(tr("Tempo del testo"), fontSize = 16.sp)
            Text(
                if (delay == 0.0) tr("Se non segue la voce, spostalo per questo brano") else tr("Rimetti a posto"),
                Modifier.clickable(enabled = delay != 0.0) { onChange(0.0) },
                color = if (delay == 0.0) Secondary else LocalAccent.current, fontSize = 13.sp, lineHeight = 17.sp,
            )
        }
        step(Icons.Rounded.Remove, tr("Mostra il testo prima"), -LyricsDelays.STEP)
        Text(
            delayText(delay), Modifier.widthIn(min = 72.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, maxLines = 1,
        )
        step(Icons.Rounded.Add, tr("Mostra il testo dopo"), LyricsDelays.STEP)
    }
}

/** "+1,5 s", as the language writes it. */
private fun delayText(seconds: Double): String = String.format(L10n.locale, if (seconds == 0.0) "%.1f s" else "%+.1f s", seconds)

@Composable
private fun SourceRow(title: String, detail: String?, timing: LyricsTiming?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { this.selected = selected }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (detail != null) Text(detail, color = Secondary, fontSize = 13.sp)
        }
        if (timing != null) {
            Text(
                timing.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (timing == LyricsTiming.WORDS) LocalAccent.current.copy(alpha = 0.28f) else Ink.copy(alpha = 0.1f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        Box(Modifier.padding(start = 12.dp).size(22.dp)) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current)
        }
    }
}
