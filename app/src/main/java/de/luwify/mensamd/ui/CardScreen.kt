package de.luwify.mensamd.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.luwify.mensamd.R
import de.luwify.mensamd.card.CardBalance
import de.luwify.mensamd.card.CardScanState
import de.luwify.mensamd.card.NfcCardScanner
import de.luwify.mensamd.card.formatCardAmount
import de.luwify.mensamd.stats.EventKind
import de.luwify.mensamd.stats.RecordResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableLongStateOf
import de.luwify.mensamd.ui.stats.rememberStatsViewModel
import de.luwify.mensamd.ui.stats.ScanStatsNote
import de.luwify.mensamd.ui.stats.StatsScreen
import de.luwify.mensamd.ui.stats.TopBar
import de.luwify.mensamd.ui.theme.StatsIcon
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import de.luwify.mensamd.ui.theme.CardIcon
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Badge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import de.luwify.mensamd.ui.theme.withContrast
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import de.luwify.mensamd.stats.LastBalance
import de.luwify.mensamd.stats.LastBalances
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton

/**
 * The "Karte" screen. The scanner runs while the activity is resumed (see `MainActivity`); it opens this screen on a
 * scan. The gear opens the settings on their card tab ([onOpenSettings], an overlay in `MensaRoot` above this screen),
 * the "Statistik" button at the bottom (statistics on, in thumb reach, with the open questions' count) the statistics,
 * an overlay here. Before a scan the last known balance is shown in the tinted balance card, labeled "Zuletzt bekannt"
 * ([LastKnownBalance]).
 */
@Composable
fun CardScreen(scanner: NfcCardScanner, mainVm: MainViewModel, onOpenSettings: () -> Unit, onBack: () -> Unit) {
    val statsVm = rememberStatsViewModel()
    var showStats by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = !showStats, onBack = onBack)
    val openStats by mainVm.openStats.collectAsStateWithLifecycle()
    LaunchedEffect(openStats) {
        if (openStats) {
            showStats = true
            mainVm.consumeOpenStats()
        }
    }
    val state by scanner.state.collectAsStateWithLifecycle()
    val settings by statsVm.settings.collectAsStateWithLifecycle()
    val statsOn = settings?.enabled == true
    val snackbar = remember { SnackbarHostState() }
    val record by statsVm.lastRecord.collectAsStateWithLifecycle()
    val stats by statsVm.data.collectAsStateWithLifecycle()
    val lastScan by statsVm.lastCardScan.collectAsStateWithLifecycle()
    val lastBalance = LastBalances.pick(statsOn, stats, lastScan)
    val openCount = if (statsOn) stats?.open?.size ?: 0 else 0
    var announcedSeq by rememberSaveable { mutableLongStateOf(0L) }
    val pfandText = stringResource(R.string.pfand_snackbar)
    val reassignText = stringResource(R.string.pfand_reassign)
    val locale = LocalConfiguration.current.locales[0]
    // An automatic Pfand return: say so once per scan, with "Anders zuordnen" (it may have been a top-up + payment).
    LaunchedEffect(record) {
        val r = record ?: return@LaunchedEffect
        val recorded = r.result as? RecordResult.Recorded ?: return@LaunchedEffect
        if (r.seq == announcedSeq || (state as? CardScanState.Success)?.seq != r.seq) return@LaunchedEffect
        val pfand = recorded.newEvents.firstOrNull { it.kind == EventKind.PFAND } ?: return@LaunchedEffect
        announcedSeq = r.seq
        val result = snackbar.showSnackbar(pfandText.format(formatCardAmount(pfand.amount, locale)), reassignText, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed && stats?.events?.any { it.id == pfand.id } == true) {
            statsVm.reassignCredit(pfand.id)
            showStats = true
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(stringResource(R.string.card_title), onBack) {
                IconButton(onClick = onOpenSettings) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.card_settings_title))
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CardContent(state, lastBalance)
                    if (statsOn) ScanStatsNote(statsVm, state as? CardScanState.Success, onOpenStats = { showStats = true })
                    val launch = rememberPopupLaunch()
                    val hintDismissed by mainVm.popupHintDismissed.collectAsStateWithLifecycle()
                    if (launch == PopupLaunch.BLOCKED && hintDismissed == false && state != CardScanState.NoNfc) {
                        val context = LocalContext.current
                        PopupLaunchHint(onAllow = { openPopupLaunchSettings(context) }, onDismiss = mainVm::dismissPopupHint)
                    }
                }
            }
            Text(
                stringResource(if (statsOn) R.string.card_privacy_stats else R.string.card_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (statsOn) Modifier else Modifier.navigationBarsPadding())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
            if (statsOn) StatsButton(openCount, onClick = { showStats = true })
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        SnackbarHost(snackbar, Modifier.navigationBarsPadding().padding(bottom = if (statsOn) 128.dp else 48.dp))
    }
    if (showStats && statsOn) StatsScreen(statsVm, mainVm, onRegister = onOpenSettings, onBack = { showStats = false })
}

/**
 * The way into the statistics, at the bottom in thumb reach: a full-width filled button in the accent color, above the
 * navigation bar. Open questions show as a badge with their count.
 */
@Composable
private fun StatsButton(openCount: Int, onClick: () -> Unit) {
    val a11y = if (openCount > 0) pluralStringResource(R.plurals.stats_button_questions, openCount, openCount) else null
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .heightIn(min = 56.dp)
            .then(if (a11y != null) Modifier.semantics(mergeDescendants = true) { contentDescription = a11y } else Modifier),
    ) {
        Icon(StatsIcon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.stats_title), style = MaterialTheme.typography.titleMedium)
        if (openCount > 0) {
            Spacer(Modifier.width(10.dp))
            // On the accent fill: the inverse pair, so the badge reads as part of the button, not as an error.
            Badge(containerColor = MaterialTheme.colorScheme.onPrimary, contentColor = MaterialTheme.colorScheme.primary) {
                Text(openCount.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Android 16+ asks per app before NFC may open it ("Starten über NFC"); while that is off the card popup can't appear.
 * Shown only then, until "Nein danke"; the settings' card tab keeps the way to the switch.
 */
@Composable
private fun PopupLaunchHint(onAllow: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp)) {
            Text(stringResource(R.string.popup_launch_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 8.dp))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.popup_launch_text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.popup_launch_dismiss)) }
                TextButton(onClick = onAllow) { Text(stringResource(R.string.popup_launch_allow)) }
            }
        }
    }
}

/**
 * The balance area: a card tinted with the theme's primary container, the card icon in the accent color (nudged to 3:1
 * against the tint). Shared by the last known and the live balance.
 */
@Composable
private fun BalanceCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth().widthIn(max = 480.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val scheme = MaterialTheme.colorScheme
            val iconTint = remember(scheme.primary, scheme.primaryContainer) {
                scheme.primary.withContrast(3.0, listOf(scheme.primaryContainer))
            }
            Icon(CardIcon, contentDescription = null, modifier = Modifier.size(48.dp), tint = iconTint)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

/**
 * The last known balance before a scan, in the tinted card with the value in strong text: "not live" is said only by the
 * small "Zuletzt bekannt" label and the "Stand: …" line, never by greying out the value.
 */
@Composable
private fun LastKnownBalance(last: LastBalance) {
    val locale: Locale = LocalConfiguration.current.locales[0]
    val context = LocalContext.current
    val amount = formatCardAmount(last.balance, locale)
    val whenText = lastScanTime(last.at, locale, android.text.format.DateFormat.is24HourFormat(context))
    val line = stringResource(R.string.last_balance_when, whenText)
    val a11y = stringResource(R.string.last_balance_a11y, amount, whenText)
    BalanceCard(Modifier.semantics(mergeDescendants = true) { contentDescription = a11y }) {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(50),
        ) {
            Text(
                stringResource(R.string.last_balance_label),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(stringResource(if (last.mine) R.string.last_balance_mine else R.string.last_balance_any), style = MaterialTheme.typography.titleMedium)
        Text(amount, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold)
        Text(line, style = MaterialTheme.typography.bodyLarge)
    }
}

/** "heute 9:19", "gestern 18:02", "Mo. 23.11." (another year: "Mo. 23.11.2025"); English alike. */
@Composable
private fun lastScanTime(at: Long, locale: Locale, is24: Boolean): String {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val time = Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm a", locale))
    val de = locale.language == "de"
    return when (LastBalances.day(at, now, zone)) {
        LastBalances.Day.TODAY -> stringResource(R.string.last_balance_today, time)
        LastBalances.Day.YESTERDAY -> stringResource(R.string.last_balance_yesterday, time)
        LastBalances.Day.EARLIER -> {
            val date = LastBalances.date(at, zone)
            val sameYear = date.year == LastBalances.date(now, zone).year
            val pattern = when {
                de && sameYear -> "EE d.M."
                de -> "EE d.M.yyyy"
                sameYear -> "EEE d MMM"
                else -> "EEE d MMM yyyy"
            }
            date.format(DateTimeFormatter.ofPattern(pattern, locale))
        }
    }
}

@Composable
private fun CardContent(state: CardScanState, last: LastBalance?) {
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (state) {
            CardScanState.NoNfc -> Message(R.string.card_no_nfc)
            CardScanState.NfcOff -> {
                last?.let { LastKnownBalance(it) }
                Message(R.string.card_nfc_off)
                val context = LocalContext.current
                Button(onClick = { openNfcSettings(context) }) { Text(stringResource(R.string.card_nfc_settings)) }
            }
            CardScanState.Waiting -> {
                if (last != null) LastKnownBalance(last) else BigCardIcon()
                Message(R.string.card_hold)
            }
            CardScanState.Reading -> {
                CircularProgressIndicator()
                Message(R.string.card_reading)
            }
            is CardScanState.Success -> Balance(state.balance, state.seq)
            CardScanState.Unsupported -> {
                BigCardIcon()
                Message(R.string.card_unsupported)
                Hint()
            }
            CardScanState.Error -> {
                BigCardIcon()
                Message(R.string.card_error)
                Hint()
            }
        }
    }
}

/**
 * A live scan: the same tinted card without the "Zuletzt bekannt" label; the value highlights briefly once per scan
 * ([seq]; not again after a rotation).
 */
@Composable
private fun Balance(balance: CardBalance, seq: Long) {
    val locale: Locale = LocalConfiguration.current.locales[0]
    var shownSeq by rememberSaveable { mutableLongStateOf(-1L) }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(seq) {
        if (shownSeq == seq) return@LaunchedEffect
        shownSeq = seq
        pulse.snapTo(0f)
        pulse.animateTo(1f, tween(durationMillis = 220, easing = FastOutSlowInEasing))
        pulse.animateTo(0f, tween(durationMillis = 700, easing = LinearOutSlowInEasing))
    }
    val glow = MaterialTheme.colorScheme.primary
    BalanceCard {
        Text(stringResource(R.string.card_balance), style = MaterialTheme.typography.titleMedium)
        Text(
            formatCardAmount(balance.value, locale),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .graphicsLayer {
                    val scale = 1f + 0.06f * pulse.value
                    scaleX = scale
                    scaleY = scale
                }
                .drawBehind {
                    if (pulse.value > 0f) {
                        drawRoundRect(
                            glow.copy(alpha = 0.30f * pulse.value),
                            topLeft = Offset(-12.dp.toPx(), 0f),
                            size = Size(size.width + 24.dp.toPx(), size.height),
                            cornerRadius = CornerRadius(16.dp.toPx()),
                        )
                    }
                },
        )
        balance.lastTransaction?.let {
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.card_last_transaction, formatCardAmount(it, locale)), style = MaterialTheme.typography.titleMedium)
        }
    }
    Hint()
}

@Composable
private fun BigCardIcon() {
    Icon(CardIcon, contentDescription = null, modifier = Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Message(res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
}

@Composable
private fun Hint() {
    Text(
        stringResource(R.string.card_rescan),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

private fun openNfcSettings(context: android.content.Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            // no settings app to open
        }
    }
}
