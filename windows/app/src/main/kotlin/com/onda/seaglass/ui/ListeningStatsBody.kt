package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListeningStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields

/** The colours of the page the statistics are on. */
class StatsColors(val text: Color, val secondary: Color, val accent: Color)

/**
 * "Statistiche di ascolto", under the page's own title and choice of the month: when the music plays (see [ListeningStats]).
 * [month] null: everything. A day of the month's calendar shows the songs listened to on it. The same file on Android and
 * Windows.
 */
@Composable
fun ListeningStatsBody(events: List<ListenEvent>, month: YearMonth?, titles: (String) -> String?, colors: StatsColors, modifier: Modifier = Modifier) {
    val stats by produceState<ListeningStats?>(null, events, month) {
        value = withContext(Dispatchers.Default) { ListeningStats.make(events, month) }
    }
    val shown = stats ?: return
    val numbers = remember { NumberFormat.getIntegerInstance(L10n.locale) }
    val weekdays = remember { WeekFields.of(L10n.locale).firstDayOfWeek.let { first -> (0L..6L).map { first.plus(it) } } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (shown.minutes == 0) {
            Text(tr("Le statistiche si riempiono con la musica che ascolti in Seaglass."), fontSize = 15.sp, color = colors.secondary)
            return@Column
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(numbers.format(shown.minutes), tr("minuti di ascolto"), colors, Modifier.weight(1f))
                Tile(numbers.format(shown.minutesADay), tr("minuti nei giorni con musica"), colors, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(numbers.format(shown.streak), tr("giorni di fila, fino a oggi"), colors, Modifier.weight(1f))
                Tile(numbers.format(shown.bestStreak), tr("giorni di fila, il record"), colors, Modifier.weight(1f))
            }
        }
        Section(tr("A che ora ascolti"), colors) {
            val names = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(L10n.locale).let { form -> (0..23).map { LocalTime.of(it, 0).format(form) } } }
            Bars(shown.minutesByHour, names, colors, gap = 2)
            Row {
                listOf(0, 6, 12, 18).forEach { Text(names[it], Modifier.weight(1f).clearAndSetSemantics { }, fontSize = 12.sp, color = colors.secondary, maxLines = 1) }
            }
        }
        Section(tr("In che giorni ascolti"), colors) {
            Bars(weekdays.map { shown.minutesByWeekday[it.value - 1] }, weekdays.map { it.getDisplayName(TextStyle.FULL_STANDALONE, L10n.locale) }, colors, gap = 14)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                weekdays.forEach {
                    Text(
                        it.getDisplayName(TextStyle.SHORT_STANDALONE, L10n.locale), Modifier.weight(1f).clearAndSetSemantics { },
                        fontSize = 12.sp, color = colors.secondary, maxLines = 1, textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (month != null && shown.minutesByDay.size == month.lengthOfMonth()) MonthDays(shown, month, weekdays, events, titles, colors)
    }
}

@Composable
private fun Tile(value: String, label: String, colors: StatsColors, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(colors.text.copy(alpha = 0.06f)).semantics(mergeDescendants = true) { }.padding(14.dp)) {
        Text(value, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = colors.text, maxLines = 1)
        Text(label, fontSize = 13.sp, lineHeight = 17.sp, color = colors.secondary, minLines = 2)
    }
}

@Composable
private fun Section(title: String, colors: StatsColors, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
        content()
    }
}

/** One bar for each of [values], in minutes; the tallest says its minutes, and each says its own to a screen reader. */
@Composable
private fun Bars(values: List<Int>, names: List<String>, colors: StatsColors, gap: Int) {
    val most = maxOf(1, values.max())
    val tallest = values.indexOf(values.max())
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${names[tallest]} · ${tr("%lld minuti", values[tallest])}", Modifier.clearAndSetSemantics { }, fontSize = 13.sp, color = colors.secondary, maxLines = 1)
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.Bottom) {
            values.forEachIndexed { index, minutes ->
                val said = "${names[index]}, ${tr("%lld minuti", minutes)}"
                Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = said }, contentAlignment = Alignment.BottomCenter) {
                    // (An hour without music keeps a thin line: the baseline.)
                    Box(
                        Modifier.fillMaxWidth().height(maxOf(2f, 110f * minutes / most).dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(if (minutes == 0) colors.text.copy(alpha = 0.12f) else colors.accent),
                    )
                }
            }
        }
    }
}

/** The month as a calendar: the more music, the fuller the day's colour. */
@Composable
private fun MonthDays(stats: ListeningStats, month: YearMonth, weekdays: List<DayOfWeek>, events: List<ListenEvent>, titles: (String) -> String?, colors: StatsColors) {
    var chosen by remember(month) { mutableStateOf<LocalDate?>(null) }
    val most = maxOf(1, stats.minutesByDay.max())
    val long = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(L10n.locale) }
    Section(tr("Giorno per giorno"), colors) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            weekdays.forEach {
                Text(
                    it.getDisplayName(TextStyle.NARROW_STANDALONE, L10n.locale), Modifier.weight(1f).clearAndSetSemantics { },
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.secondary, textAlign = TextAlign.Center,
                )
            }
        }
        val blanks = weekdays.indexOf(month.atDay(1).dayOfWeek)
        val places = List<LocalDate?>(blanks) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            places.chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (place in 0 until 7) {
                        val date = week.getOrNull(place)
                        if (date == null) {
                            Spacer(Modifier.weight(1f))
                            continue
                        }
                        val minutes = stats.minutesByDay[date.dayOfMonth - 1]
                        val shape = RoundedCornerShape(9.dp)
                        val said = "${date.format(long)}, ${tr("%lld minuti", minutes)}"
                        Box(
                            Modifier.weight(1f).height(40.dp).clip(shape)
                                .background(if (minutes == 0) colors.text.copy(alpha = 0.05f) else colors.accent.copy(alpha = 0.15f + 0.5f * minutes / most))
                                .then(if (chosen == date) Modifier.border(2.dp, colors.text, shape) else Modifier)
                                .selectable(selected = chosen == date) { chosen = if (chosen == date) null else date }
                                .semantics { contentDescription = said },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${date.dayOfMonth}", Modifier.clearAndSetSemantics { }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.text)
                        }
                    }
                }
            }
        }
        val date = chosen
        if (date == null) {
            Text(tr("Scegli un giorno per vedere i brani ascoltati."), fontSize = 13.sp, color = colors.secondary)
        } else {
            val songs by produceState(emptyList<ListeningStats.Song>(), events, date) {
                value = withContext(Dispatchers.Default) { ListeningStats.songs(events, date, title = titles) }
            }
            Row(Modifier.padding(top = 6.dp)) {
                Text(date.format(long), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Text(tr("%lld minuti", stats.minutesByDay[date.dayOfMonth - 1]), fontSize = 15.sp, color = colors.secondary)
            }
            songs.forEach { song ->
                Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(song.title, fontSize = 15.sp, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, fontSize = 13.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(tr("%lld ascolti", song.listens), fontSize = 13.sp, color = colors.secondary)
                }
            }
        }
    }
}
