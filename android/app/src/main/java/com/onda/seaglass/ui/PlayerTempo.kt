package com.onda.seaglass.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.PremiumFeature
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.BitPerfect
import com.onda.seaglass.playback.PlaybackTempo
import com.onda.seaglass.playback.automix.AutoMixLibrary
import com.onda.seaglass.room.ListenTogether
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/** Whether Premium's features are open now, followed as the account changes. */
@Composable
internal fun premiumUnlocked(): Boolean {
    val signedIn by Account.signedIn.collectAsStateWithLifecycle()
    val details by Account.details.collectAsStateWithLifecycle()
    val enabled by Account.premiumEnabled.collectAsStateWithLifecycle()
    return remember(signedIn, details, enabled) { Account.unlocks() }
}

/**
 * The player's tempo button, as on the iPhone: a symbol, or the change in percent while there is one,
 * on a faint disc. Without Premium it explains Premium instead, with a small lock on it.
 */
@Composable
fun TempoButton(track: Track, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val tempo by Prefs.tempo.collectAsStateWithLifecycle()
    val unlocked = premiumUnlocked()
    var open by remember { mutableStateOf(false) }
    val inRoom = ListenTogether.state.collectAsStateWithLifecycle().value.info != null
    val there = GoogleCast.state.collectAsStateWithLifecycle().value.place != null
    val on = unlocked && tempo != 0.0 && !inRoom && !there
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Ink.copy(alpha = if (on) 0.18f else 0f))
            .clickable { if (!ListenTogether.forbids(always = true) && !GoogleCast.forbids()) Account.withPremium(PremiumFeature.TEMPO) { open = true } }
            .semantics { contentDescription = tr("Tempo") },
        contentAlignment = Alignment.Center,
    ) {
        if (on) {
            Text(
                PlaybackTempo.percent(tempo), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        } else {
            Icon(Icons.Rounded.Speed, null, tint = Ink, modifier = Modifier.size(24.dp))
        }
        if (!unlocked) {
            Icon(
                Icons.Rounded.Lock, null, tint = Ink.copy(alpha = 0.8f),
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(11.dp),
            )
        }
    }
    if (open) TempoSheet(track) { open = false }
}

/**
 * The tempo fader, laid out as on the iPhone (TempoView) and a DJ app's: the tempo in BPM once the song is
 * measured, with the change in percent under it and the fader's range in its menu; an upright fader
 * with notches, the dot beside it to go back to 0 and the note for the key lock; − and + to nudge; and
 * the key lock's switch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TempoSheet(track: Track, onDismiss: () -> Unit) {
    val tempo by Prefs.tempo.collectAsStateWithLifecycle()
    val limit by Prefs.tempoLimit.collectAsStateWithLifecycle()
    val keyLock by Prefs.keyLock.flow.collectAsStateWithLifecycle()
    val bitPerfect by BitPerfect.status.collectAsStateWithLifecycle()
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    val tint = if (onda) OndaColors.aqua else LocalAccent.current
    // The song's own tempo, from AutoMix's analysis: measured now (as on the iPhone) unless it was before.
    var bpm by remember(track.videoId) { mutableStateOf<Double?>(null) }
    var measuring by remember(track.videoId) { mutableStateOf(false) }
    LaunchedEffect(track.videoId) {
        if (LocalMusic.isLocal(track.videoId)) return@LaunchedEffect
        measuring = true
        bpm = withContext(Dispatchers.IO) {
            runCatching { AutoMixLibrary.analysis(track.videoId) }.getOrNull()
                ?.let { analysis -> analysis.head.tempo.takeIf { it > 0 } ?: analysis.tail.tempo.takeIf { it > 0 } }
        }
        measuring = false
    }
    // A tick under the finger at 0, the fader's detent.
    val haptics = LocalHapticFeedback.current
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(tempo == 0.0) {
        if (first) first = false else haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DialogColor.copy(alpha = 0.97f),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(tr("Tempo"), style = SectionTitle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Group(
                footer = tr(
                    "Accelera o rallenta i brani fino al %@, come il cursore del tempo di un'app da DJ. Resta così per tutti i brani finché non lo reimposti; i podcast hanno la loro velocità.",
                    NumberFormat.getPercentInstance(com.onda.seaglass.core.L10n.locale).format(limit),
                ) + "\n" + tr("Con il tempo cambiato, AutoMix e la dissolvenza si fermano: i brani si susseguono senza mix.") +
                    if (bitPerfect is BitPerfect.Status.Active) "\n" + tr("Il bit-perfect invia l'audio senza modifiche: il tempo riprende quando lo spegni.") else "",
            ) {
                // The fader and its buttons the same way round in every language.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TempoHeader(tempo, limit, bpm, measuring, onda)
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            // Back to the song's own tempo.
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).clickable { Prefs.setTempo(0.0) }
                                    .semantics { contentDescription = tr("Reimposta") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (tempo == 0.0) Icons.Rounded.Circle else Icons.Rounded.RadioButtonUnchecked, null,
                                    tint = if (onda && tempo == 0.0) tint else Ink, modifier = Modifier.size(14.dp),
                                )
                            }
                            TempoFader(tempo, limit, onda, Modifier.size(width = 150.dp, height = 230.dp)) { Prefs.setTempo(it) }
                            // The key lock: the note lit while voices keep their pitch.
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).clickable { Prefs.keyLock.set(!keyLock) }
                                    .semantics {
                                        contentDescription = tr("Blocca tonalità")
                                        selected = keyLock
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.MusicNote, null, tint = if (keyLock) tint else Secondary, modifier = Modifier.size(28.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                            NudgeButton(Icons.Rounded.Remove, onda) { Prefs.setTempo(tempo - 0.001) }
                            NudgeButton(Icons.Rounded.Add, onda) { Prefs.setTempo(tempo + 0.001) }
                        }
                    }
                }
            }
            Group(footer = tr("La voce resta alla sua altezza a qualsiasi tempo. Disattivato, cambia con il tempo come su un giradischi: più veloce è più acuta, più lenta è più grave.")) {
                ToggleRow(tr("Blocca tonalità"), keyLock) { Prefs.keyLock.set(it) }
            }
        }
    }
}

/** "113.7" over "−0.9 % ⌄" (the fader's range in its menu); without a BPM, the percent alone. */
@Composable
private fun TempoHeader(tempo: Double, limit: Double, bpm: Double?, measuring: Boolean, onda: Boolean) {
    var ranges by remember { mutableStateOf(false) }
    val tabular = TextStyle(fontFeatureSettings = "tnum")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            bpm != null -> Text(
                String.format(com.onda.seaglass.core.L10n.locale, "%.1f", bpm * (1 + tempo)),
                fontSize = 44.sp, fontWeight = FontWeight.SemiBold,
                // Onda writes the tempo in the wave's colours.
                style = if (onda) tabular.copy(brush = Brush.linearGradient(OndaColors.wave)) else tabular,
            )
            measuring -> Box(Modifier.height(52.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), color = Ink, strokeWidth = 2.dp)
            }
        }
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable { ranges = true }.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    PlaybackTempo.percent(tempo), style = tabular,
                    fontSize = if (bpm == null) 44.sp else 20.sp,
                    fontWeight = if (bpm == null) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (bpm == null) Ink else Secondary, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, tr("Intervallo"), tint = if (bpm == null) Ink else Secondary, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = ranges, onDismissRequest = { ranges = false }) {
                Text(tr("Intervallo"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                for (range in PlaybackTempo.ranges) {
                    DropdownMenuItem(
                        text = { Text("±" + NumberFormat.getPercentInstance(com.onda.seaglass.core.L10n.locale).format(range)) },
                        trailingIcon = { if (range == limit) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current) },
                        onClick = {
                            Prefs.setTempoLimit(range)
                            ranges = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NudgeButton(icon: androidx.compose.ui.graphics.vector.ImageVector, onda: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 52.dp, height = 36.dp).clip(CircleShape)
            .background(if (onda) Ink.copy(alpha = 0.1f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Ink, modifier = Modifier.size(28.dp)) }
}

/**
 * An upright tempo fader, as on a turntable and in djay: the handle up for slower, down for faster,
 * notches every quarter of the range (the middle one, 0, brighter). Dragging moves it from where it is,
 * wherever it's grabbed, so it never jumps.
 */
@Composable
private fun TempoFader(value: Double, limit: Double, onda: Boolean, modifier: Modifier, onChange: (Double) -> Unit) {
    val accent = LocalAccent.current
    val ink = Ink
    val current by rememberUpdatedState(value)
    val range by rememberUpdatedState(limit)
    val change by rememberUpdatedState(onChange)
    // Set from the layout, not inside the gesture's block (which starts only at the first touch).
    var height by remember { mutableFloatStateOf(1f) }
    Canvas(
        modifier
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .semantics {
                contentDescription = tr("Tempo")
                stateDescription = PlaybackTempo.percent(value)
            }
            .pointerInput(Unit) {
                var start = 0.0
                var moved = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        start = current
                        moved = 0f
                    },
                ) { pointer, amount ->
                    pointer.consume()
                    moved += amount
                    val travel = (height - 30.dp.toPx()).coerceAtLeast(1f)
                    change(start + moved / travel * 2 * range)
                }
            },
    ) {
        val handle = 30.dp.toPx()
        val travel = (size.height - handle).coerceAtLeast(1f)
        val top = handle / 2
        val y = top + travel * ((value.coerceIn(-limit, limit) / limit + 1) / 2).toFloat()
        val middle = size.height / 2
        for (notch in 0..8) {
            val w = if (notch % 2 == 0) size.width * 0.86f else size.width * 0.6f
            val h = if (notch == 4) 2.dp.toPx() else 1.5.dp.toPx()
            drawRect(
                ink.copy(alpha = if (notch == 4) 0.55f else 0.22f),
                Offset((size.width - w) / 2, top + travel * notch / 8f - h / 2), Size(w, h),
            )
        }
        val trackWidth = 7.dp.toPx()
        drawRoundRect(
            Color.Black.copy(alpha = if (onda) 0.35f else 0.55f),
            Offset((size.width - trackWidth) / 2, top - 3.dp.toPx()), Size(trackWidth, travel + 6.dp.toPx()),
            CornerRadius(trackWidth / 2),
        )
        val wave = Brush.linearGradient(OndaColors.wave, Offset.Zero, Offset(size.width, size.height))
        if (onda) {
            // From 0, in the middle, to the handle.
            val from = minOf(y, middle) - trackWidth / 2
            drawRoundRect(wave, Offset((size.width - trackWidth) / 2, from), Size(trackWidth, kotlin.math.abs(y - middle) + trackWidth), CornerRadius(trackWidth / 2))
        }
        val handleWidth = size.width * 0.72f
        val handleTop = Offset((size.width - handleWidth) / 2, y - handle / 2)
        drawRoundRect(Color.Black.copy(alpha = 0.3f), handleTop + Offset(0f, 2.dp.toPx()), Size(handleWidth, handle), CornerRadius(handle / 2))
        if (onda) {
            drawRoundRect(wave, handleTop, Size(handleWidth, handle), CornerRadius(handle / 2))
        } else {
            drawRoundRect(Color.White.copy(alpha = 0.92f), handleTop, Size(handleWidth, handle), CornerRadius(handle / 2))
        }
        val mark = Size(14.dp.toPx(), 4.dp.toPx())
        drawRoundRect(
            if (onda) Color.White else accent,
            Offset((size.width - mark.width) / 2, y - mark.height / 2), mark, CornerRadius(mark.height / 2),
        )
    }
}
