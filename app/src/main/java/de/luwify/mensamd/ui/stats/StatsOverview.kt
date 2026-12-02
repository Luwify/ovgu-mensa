package de.luwify.mensamd.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.luwify.mensamd.R
import de.luwify.mensamd.card.formatCardAmount
import de.luwify.mensamd.stats.StatsRange
import de.luwify.mensamd.stats.StatsSummary
import de.luwify.mensamd.ui.SheetHeading
import de.luwify.mensamd.ui.theme.LocalMensaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The top of the statistics: the period switch (Monat / Semester / Gesamt), the period with arrows, one big number (spending
 * in the period, with the comparison to the period before) and a grid of small tiles. No explanations here: they are in
 * [StatsInfoSheet] behind the info icon. Numbers shrink to fit their tile instead of being cut (large font sizes).
 */
@Composable
internal fun StatsOverview(
    range: StatsRange,
    totals: StatsSummary.Totals,
    change: Int?,
    firstDay: LocalDate?,
    today: LocalDate,
    locale: Locale,
    onKind: (StatsRange.Kind) -> Unit,
    onStep: (StatsRange) -> Unit,
    onInfo: () -> Unit,
) {
    val fmt = { v: Int -> formatCardAmount(v, locale) }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val kinds = StatsRange.Kind.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            kinds.forEachIndexed { i, kind ->
                SegmentedButton(
                    selected = range.kind == kind,
                    onClick = { onKind(kind) },
                    shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
                    // No check mark: three labels have to fit at large font sizes.
                    icon = {},
                    label = {
                        Text(
                            stringResource(kindLabel(kind)), maxLines = 1, softWrap = false,
                            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                        )
                    },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val stepping = range.kind != StatsRange.Kind.TOTAL
            if (stepping) {
                IconButton(onClick = { range.previous()?.let(onStep) }, enabled = range.canGoBack(firstDay)) {
                    Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.stats_period_previous))
                }
            }
            Text(
                rangeTitle(range, locale),
                style = MaterialTheme.typography.titleMedium,
                textAlign = if (stepping) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (stepping) {
                IconButton(onClick = { range.next()?.let(onStep) }, enabled = range.canGoForward(today)) {
                    Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.stats_period_next))
                }
            }
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.stats_series_spent), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FitText(fmt(totals.spent), MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold), minSize = 20)
                changeText(range, change, fmt)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onInfo) {
                Icon(painterResource(R.drawable.ic_info), stringResource(R.string.stats_info), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val dash = "–"
        val tiles = listOf(
            stringResource(R.string.stats_average_day) to (totals.averagePerDay?.let(fmt) ?: dash),
            stringResource(R.string.stats_average_payment_day) to (totals.averagePerPaymentDay?.let(fmt) ?: dash),
            stringResource(R.string.stats_average_visit) to (totals.averagePerVisit?.let(fmt) ?: dash),
            stringResource(R.string.stats_topped_up) to fmt(totals.toppedUp),
            stringResource(R.string.stats_pfand) to stringResource(R.string.stats_pfand_value, fmt(totals.pfandPaid), fmt(totals.pfandReturned)),
            stringResource(R.string.stats_balance_now) to (totals.currentBalance?.let(fmt) ?: dash),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(2).forEach { row ->
                EqualHeightRow(row.map { (label, value) -> { Tile(label, value, Modifier) } })
            }
        }
    }
}

/**
 * Two equally wide tiles of the same height (the taller one's): measured at their width first, then placed at that height.
 * (Intrinsic measurement can't be used: [FitText] needs its width, BoxWithConstraints has no intrinsics.)
 */
@Composable
private fun EqualHeightRow(items: List<@Composable () -> Unit>, columns: Int = 2, gap: Dp = 8.dp) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gapPx = gap.roundToPx()
        val width = ((constraints.maxWidth - gapPx * (columns - 1)) / columns).coerceAtLeast(0)
        val height = subcompose("probe") { items.forEach { it() } }
            .maxOfOrNull { it.measure(Constraints(minWidth = width, maxWidth = width)).height } ?: 0
        val placeables = subcompose("tiles") { items.forEach { it() } }.map { it.measure(Constraints.fixed(width, height)) }
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { i, p -> p.place(i * (width + gapPx), 0) }
        }
    }
}

/** One small number: the theme's card colors (their text pairs are contrast-tested), a short label, the value on one line. */
@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    val theme = LocalMensaColors.current
    Surface(
        modifier = modifier.fillMaxSize(),
        color = theme.cardContainer ?: MaterialTheme.colorScheme.surface,
        border = theme.cardBorder?.let { BorderStroke(theme.cardBorderWidth, it) },
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            Spacer(Modifier.weight(1f))
            FitText(value, MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), minSize = 11)
        }
    }
}

/**
 * One line that shrinks (1 sp steps, down to [minSize] sp) only when it is wider than the space, rather than being cut or
 * wrapped. Fitted by width alone: TextAutoSize also fits the height, and measured without a height limit (as in
 * [EqualHeightRow]) it reports its smallest size.
 */
@Composable
private fun FitText(text: String, style: TextStyle, minSize: Int) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val max = constraints.maxWidth
        val size = remember(text, style, max) {
            var sp = style.fontSize.value
            while (sp > minSize && measurer.measure(text, style.copy(fontSize = sp.sp), maxLines = 1, softWrap = false).size.width > max) sp -= 1f
            sp.sp
        }
        Text(text, style = style.copy(fontSize = size), maxLines = 1, softWrap = false)
    }
}

/** The explanations behind the info icon: how each number is worked out, estimated days, the comparison, privacy. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StatsInfoSheet(range: StatsRange, totals: StatsSummary.Totals, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Text(stringResource(R.string.stats_info), style = MaterialTheme.typography.titleLarge)
            val estimated = if (totals.estimatedDays > 0) {
                " " + pluralStringResource(R.plurals.stats_estimated_days, totals.estimatedDays, totals.estimatedDays)
            } else ""
            InfoEntry(stringResource(R.string.stats_average_day), stringResource(R.string.stats_info_day) + estimated)
            InfoEntry(stringResource(R.string.stats_average_payment_day), stringResource(R.string.stats_info_payment_day))
            InfoEntry(stringResource(R.string.stats_average_visit), stringResource(R.string.stats_info_visit))
            InfoEntry(stringResource(R.string.stats_pfand), stringResource(R.string.stats_info_pfand))
            InfoEntry(stringResource(R.string.stats_balance_now), stringResource(R.string.stats_info_balance))
            if (range.kind != StatsRange.Kind.TOTAL) InfoEntry(stringResource(R.string.stats_info_change_title), stringResource(R.string.stats_info_change))
            Text(
                stringResource(R.string.stats_info_privacy),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp),
            )
        }
    }
}

@Composable
private fun InfoEntry(term: String, text: String) {
    SheetHeading(term)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun kindLabel(kind: StatsRange.Kind) = when (kind) {
    StatsRange.Kind.MONTH -> R.string.stats_period_month
    StatsRange.Kind.SEMESTER -> R.string.stats_period_semester
    StatsRange.Kind.TOTAL -> R.string.stats_period_total
}

/** "Dezember 2026", "WiSe 2026/27", "SoSe 2026", "Seit 3. Oktober 2026". */
@Composable
internal fun rangeTitle(range: StatsRange, locale: Locale): String = when (range.kind) {
    StatsRange.Kind.MONTH -> monthTitle(range.start, locale)
    StatsRange.Kind.SEMESTER -> semesterTitle(range)
    StatsRange.Kind.TOTAL -> stringResource(R.string.stats_since, range.start.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)))
}

@Composable
internal fun semesterTitle(range: StatsRange): String =
    if (range.isWinter) stringResource(R.string.stats_semester_winter, range.start.year, (range.start.year + 1) % 100)
    else stringResource(R.string.stats_semester_summer, range.start.year)

/** The short bar label of a semester: "WS 26/27", "SS 26". */
@Composable
internal fun semesterShort(range: StatsRange): String =
    if (range.isWinter) stringResource(R.string.stats_semester_winter_short, range.start.year % 100, (range.start.year + 1) % 100)
    else stringResource(R.string.stats_semester_summer_short, range.start.year % 100)

internal fun monthTitle(start: LocalDate, locale: Locale): String =
    start.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale) + " " + start.year

/** "+3,20 € zum Vormonat", "−1,10 € zum Vorsemester", "Wie im Vormonat"; null without a comparison. */
@Composable
private fun changeText(range: StatsRange, change: Int?, fmt: (Int) -> String): String? {
    if (change == null) return null
    val month = range.kind == StatsRange.Kind.MONTH
    if (change == 0) return stringResource(if (month) R.string.stats_same_month else R.string.stats_same_semester)
    val signed = (if (change > 0) "+" else "−") + fmt(kotlin.math.abs(change))
    return stringResource(if (month) R.string.stats_change_month else R.string.stats_change_semester, signed)
}
