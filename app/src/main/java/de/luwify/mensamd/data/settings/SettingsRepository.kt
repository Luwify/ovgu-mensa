package de.luwify.mensamd.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import de.luwify.mensamd.backup.BackupFormat
import de.luwify.mensamd.backup.SettingValue
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import de.luwify.mensamd.favorites.FavoriteInfo
import de.luwify.mensamd.favorites.FavoriteNotifications
import de.luwify.mensamd.stats.StatsRange
import de.luwify.mensamd.stats.LastScan
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

fun settingsRepository(context: Context) = SettingsRepository(context.applicationContext.settingsDataStore)

class SettingsRepository(private val store: DataStore<Preferences>) {
    private val defaultMensaKey = stringPreferencesKey("default_mensa_id")

    /** Null until the user picked one: that is what triggers the first-run picker. */
    val defaultMensaId: Flow<String?> = store.data.map { it[defaultMensaKey] }

    suspend fun setDefaultMensaId(id: String) {
        store.edit { it[defaultMensaKey] = id }
    }

    private val orderKey = stringPreferencesKey("mensa_order")

    /**
     * The user's custom tab order as Mensa ids, empty if never reordered. May contain ids that no
     * longer exist or miss new ones: feed it through `resolveOrder`.
     */
    val mensaOrder: Flow<List<String>> = store.data.map { prefs ->
        prefs[orderKey]?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
    }

    suspend fun setMensaOrder(ids: List<String>) {
        store.edit { it[orderKey] = ids.joinToString(",") }
    }

    private val filtersKey = stringPreferencesKey("dish_filters")

    /** Active filter keys (tag keys); shared by all Mensen. Empty when nothing is active. */
    val activeFilters: Flow<Set<String>> = store.data.map { prefs ->
        prefs[filtersKey]?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    }

    /** Atomic read-modify-write so two quick taps never lose one. */
    suspend fun toggleFilter(key: String) {
        store.edit { prefs ->
            val current = prefs[filtersKey]?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
            val next = if (key in current) current - key else current + key
            prefs[filtersKey] = next.joinToString(",")
        }
    }

    private val filterOrderKey = stringPreferencesKey("filter_order")

    /** The user's filter chip order (keys); empty until they first drag a chip. Keys never contain commas. */
    val filterOrder: Flow<List<String>> = store.data.map { prefs ->
        prefs[filterOrderKey]?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
    }

    /** Applies a drag on one page ([visibleNew]) to the stored order, atomically (see `DishFilters.mergeOrder`). */
    suspend fun reorderFilters(visibleNew: List<String>, merge: (List<String>, List<String>) -> List<String>) {
        store.edit { prefs ->
            val stored = prefs[filterOrderKey]?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
            prefs[filterOrderKey] = merge(stored, visibleNew).joinToString(",")
        }
    }

    private val excludedCodesKey = stringPreferencesKey("excluded_codes")

    /** Additive/allergen codes whose dishes are hidden; shared by all Mensen. */
    val excludedCodes: Flow<Set<String>> = store.data.map { prefs ->
        prefs[excludedCodesKey]?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    }

    /** Selects or deselects several codes at once (a family like a1-a6), atomically. */
    suspend fun setCodesExcluded(codes: Set<String>, excluded: Boolean) {
        store.edit { prefs ->
            val current = prefs[excludedCodesKey]?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
            prefs[excludedCodesKey] = (if (excluded) current + codes else current - codes).joinToString(",")
        }
    }

    suspend fun clearExcludedCodes() {
        store.edit { it.remove(excludedCodesKey) }
    }

    private val priceGroupKey = intPreferencesKey("price_group")

    /** Index into the legend's price columns (0 = students, the default). */
    val priceGroup: Flow<Int> = store.data.map { (it[priceGroupKey] ?: 0).coerceAtLeast(0) }

    suspend fun setPriceGroup(index: Int) {
        store.edit { it[priceGroupKey] = index.coerceAtLeast(0) }
    }

    private val compactKey = booleanPreferencesKey("compact_mode")

    /** Compact dish cards instead of the normal ones; applies to all Mensen. */
    val compactMode: Flow<Boolean> = store.data.map { it[compactKey] ?: false }

    suspend fun setCompactMode(compact: Boolean) {
        store.edit { it[compactKey] = compact }
    }

    private val legendaryKey = booleanPreferencesKey("legendary_favorites")

    /** "Favoriten funkeln": favorites get the gold aura with sparkles; on by default. */
    val legendaryFavorites: Flow<Boolean> = store.data.map { it[legendaryKey] ?: true }

    suspend fun setLegendaryFavorites(on: Boolean) {
        store.edit { it[legendaryKey] = on }
    }

    private val popupHintDismissedKey = booleanPreferencesKey("popup_launch_hint_dismissed")

    /**
     * "Nein danke" on the card screen's hint for Android's "Starten über NFC" switch (see `ui/PopupLaunchAccess.kt`). Device state:
     * the switch belongs to this phone, so the key is not in the backup (`BackupFormat.EXCLUDED_KEYS`). Added key, no step needed.
     */
    val popupHintDismissed: Flow<Boolean> = store.data.map { it[popupHintDismissedKey] ?: false }

    suspend fun setPopupHintDismissed() {
        store.edit { it[popupHintDismissedKey] = true }
    }

    private val stundenplanBannerHiddenKey = booleanPreferencesKey("stundenplan_banner_hidden")

    /**
     * The Stundenplan MD banner at the top of the settings: hidden or shown as the user chose, null = never chosen (then
     * it shows only while Stundenplan MD isn't installed, see CompanionPolicy.wanted). Added key, no step needed.
     */
    val stundenplanBannerHidden: Flow<Boolean?> = store.data.map { it[stundenplanBannerHiddenKey] }

    /** [hidden] null = back to "never chosen". */
    suspend fun setStundenplanBannerHidden(hidden: Boolean?) {
        store.edit { if (hidden == null) it.remove(stundenplanBannerHiddenKey) else it[stundenplanBannerHiddenKey] = hidden }
    }

    private val themeKey = stringPreferencesKey("theme_mode")

    /** System colors (default) or the own Soft palette. */
    val themeMode: Flow<ThemeMode> = store.data.map { ThemeMode.fromKey(it[themeKey]) }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[themeKey] = mode.key }
    }

    private val customBaseKey = stringPreferencesKey("custom_theme_base")
    private val customAccentKey = intPreferencesKey("custom_theme_accent")

    /** Before the accent could be typed as a color only a hue was stored; still read, so nobody loses theirs. */
    private val legacyCustomHueKey = intPreferencesKey("custom_theme_hue")
    private val customGlowKey = booleanPreferencesKey("custom_theme_glow")
    private val customOverridesKey = stringPreferencesKey("custom_theme_overrides")

    /** The user's own theme (used when the theme mode is CUSTOM). */
    val customTheme: Flow<CustomThemeSpec> = store.data.map { prefs ->
        CustomThemeSpec(
            base = CustomBase.fromKey(prefs[customBaseKey]),
            accent = prefs[customAccentKey]?.and(0xFFFFFF)
                ?: prefs[legacyCustomHueKey]?.let { hueToAccent(it) }
                ?: CustomThemeSpec.DEFAULT_ACCENT,
            glow = prefs[customGlowKey] ?: false,
            overrides = CustomThemeSpec.decodeOverrides(prefs[customOverridesKey]),
        )
    }

    /** The glow border for every theme; null = never chosen (AMOLED then glows, as before; the others do not). */
    val cardGlow: Flow<Boolean?> = store.data.map { it[customGlowKey] }

    suspend fun setCardGlow(on: Boolean) {
        store.edit { it[customGlowKey] = on }
    }

    suspend fun setCustomTheme(spec: CustomThemeSpec) {
        store.edit {
            it[customBaseKey] = spec.base.key
            it[customAccentKey] = spec.accent and 0xFFFFFF
            it.remove(legacyCustomHueKey)
            it[customGlowKey] = spec.glow
            if (spec.overrides.isEmpty()) it.remove(customOverridesKey)
            else it[customOverridesKey] = CustomThemeSpec.encodeOverrides(spec.overrides)
        }
    }

    private val favoritesKey = stringSetPreferencesKey("favorites")

    /**
     * Favorite dishes as normalized German names (see `Favorites`); global for all Mensen. A string set, not a
     * joined string: names contain commas. Stays on the device and is never logged.
     */
    val favorites: Flow<Set<String>> = store.data.map { it[favoritesKey].orEmpty() }

    private val favoriteInfoKey = stringPreferencesKey("favorite_info")
    private val infoJson = Json { ignoreUnknownKeys = true }
    private val infoSerializer = MapSerializer(String.serializer(), FavoriteInfo.serializer())

    private fun decodeInfo(text: String?): Map<String, FavoriteInfo> = if (text == null) emptyMap() else try {
        infoJson.decodeFromString(infoSerializer, text)
    } catch (_: SerializationException) {
        emptyMap() // unreadable: names come back as the overview finds the dishes again
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }

    /** Name and tags per favorite key, for the favorites overview (see `FavoriteInfo`). JSON, keys = favorite keys. */
    val favoriteInfo: Flow<Map<String, FavoriteInfo>> = store.data.map { decodeInfo(it[favoriteInfoKey]) }

    /**
     * Atomic toggle; returns true if [key] is a favorite afterwards. Adding stores [info] (when given), removing
     * drops the stored info.
     */
    suspend fun toggleFavorite(key: String, info: FavoriteInfo? = null): Boolean {
        var added = false
        store.edit { prefs ->
            val current = prefs[favoritesKey].orEmpty()
            added = key !in current
            prefs[favoritesKey] = if (added) current + key else current - key
            val infos = decodeInfo(prefs[favoriteInfoKey])
            val next = if (added) (if (info != null) infos + (key to info) else infos) else infos - key
            if (next != infos) prefs[favoriteInfoKey] = infoJson.encodeToString(infoSerializer, next)
        }
        return added
    }

    /** Makes [key] a favorite (undo of a removal), with its [info]. */
    suspend fun addFavorite(key: String, info: FavoriteInfo?) {
        store.edit { prefs ->
            prefs[favoritesKey] = prefs[favoritesKey].orEmpty() + key
            if (info != null) prefs[favoriteInfoKey] = infoJson.encodeToString(infoSerializer, decodeInfo(prefs[favoriteInfoKey]) + (key to info))
        }
    }

    /** Stores newer infos for favorites; keys that are no longer favorites are ignored. */
    suspend fun saveFavoriteInfo(updates: Map<String, FavoriteInfo>) {
        if (updates.isEmpty()) return
        store.edit { prefs ->
            val favorites = prefs[favoritesKey].orEmpty()
            val infos = decodeInfo(prefs[favoriteInfoKey])
            val next = infos + updates.filterKeys { it in favorites }
            if (next != infos) prefs[favoriteInfoKey] = infoJson.encodeToString(infoSerializer, next)
        }
    }

    private val notifyEnabledKey = booleanPreferencesKey("notify_enabled")

    /** Daily favorites notifications; on by default (they need favorites and the system permission anyway). */
    val notificationsEnabled: Flow<Boolean> = store.data.map { it[notifyEnabledKey] ?: true }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        store.edit { it[notifyEnabledKey] = enabled }
    }

    private val notifyMinuteKey = intPreferencesKey("notify_minute_of_day")

    /** When the favorites notification comes (default 18:00). Before noon it announces the same day. */
    val notifyTime: Flow<LocalTime> = store.data.map { prefs ->
        prefs[notifyMinuteKey]?.takeIf { it in 0 until 24 * 60 }?.let { LocalTime.of(it / 60, it % 60) }
            ?: FavoriteNotifications.DEFAULT_RUN_AT
    }

    suspend fun setNotifyTime(time: LocalTime) {
        store.edit { it[notifyMinuteKey] = time.hour * 60 + time.minute }
    }

    private val notifyMensenKey = stringSetPreferencesKey("notify_mensen")

    /** Mensa ids the daily job checks. Until the user changes it: only the default Mensa. */
    val notifyMensen: Flow<Set<String>> = store.data.map { prefs ->
        prefs[notifyMensenKey] ?: setOfNotNull(prefs[defaultMensaKey])
    }

    suspend fun setNotifyMensa(id: String, watched: Boolean) {
        store.edit { prefs ->
            val current = prefs[notifyMensenKey] ?: setOfNotNull(prefs[defaultMensaKey])
            prefs[notifyMensenKey] = if (watched) current + id else current - id
        }
    }

    private val notifiedKey = stringSetPreferencesKey("notified_favorites")

    /** "date|mensaId|favorite" entries already announced, so nothing is announced twice. */
    suspend fun notifiedFavorites(): Set<String> = store.data.first()[notifiedKey].orEmpty()

    /** Adds [entries] and drops what [prune] rejects (entries for past days), in one atomic edit. */
    suspend fun recordNotified(entries: Set<String>, today: LocalDate, prune: (Set<String>, LocalDate) -> Set<String>) {
        store.edit { prefs -> prefs[notifiedKey] = prune(prefs[notifiedKey].orEmpty() + entries, today) }
    }

    private val permissionExplainedKey = booleanPreferencesKey("notify_permission_explained")

    /** Whether the notification permission was already explained and asked for (asked once, on the first favorite). */
    val notificationPermissionExplained: Flow<Boolean> = store.data.map { it[permissionExplainedKey] ?: false }

    suspend fun setNotificationPermissionExplained() {
        store.edit { it[permissionExplainedKey] = true }
    }

    private val permissionRequestedKey = booleanPreferencesKey("notify_permission_requested")

    /** Whether the system permission dialog was launched before: after that, a denial may be permanent. */
    val notificationPermissionRequested: Flow<Boolean> = store.data.map { it[permissionRequestedKey] ?: false }

    suspend fun setNotificationPermissionRequested() {
        store.edit { it[permissionRequestedKey] = true }
    }
    /** Every stored setting except device state (see `BackupFormat.EXCLUDED_KEYS`), for the backup. */
    suspend fun exportAll(): Map<String, SettingValue> = store.data.first().asMap().mapNotNull { (key, value) ->
        val v: SettingValue = when (value) {
            is Boolean -> SettingValue.Bool(value)
            is Int -> SettingValue.IntValue(value)
            is Long -> SettingValue.LongValue(value)
            is Float -> SettingValue.FloatValue(value)
            is Double -> SettingValue.DoubleValue(value)
            is String -> SettingValue.Text(value)
            is Set<*> -> SettingValue.Texts(value.filterIsInstance<String>().toSet())
            else -> return@mapNotNull null
        }
        key.name to v
    }.toMap().filterKeys { it !in BackupFormat.EXCLUDED_KEYS }

    /**
     * Replaces every setting (except device state) with [values], in one atomic edit (backup import and its undo). A
     * value whose type doesn't match the key this app reads is dropped (it would make every read of that key throw);
     * keys this version doesn't know are kept as they are.
     */
    suspend fun importAll(values: Map<String, SettingValue>) {
        store.edit { prefs ->
            prefs.asMap().keys.filter { it.name !in BackupFormat.EXCLUDED_KEYS }.forEach { prefs.remove(it) }
            values.filterKeys { it !in BackupFormat.EXCLUDED_KEYS }.filter { (name, v) -> typeMatches(name, v) }.forEach { (name, v) ->
                when (v) {
                    is SettingValue.Bool -> prefs[booleanPreferencesKey(name)] = v.value
                    is SettingValue.IntValue -> prefs[intPreferencesKey(name)] = v.value
                    is SettingValue.LongValue -> prefs[longPreferencesKey(name)] = v.value
                    is SettingValue.FloatValue -> prefs[floatPreferencesKey(name)] = v.value
                    is SettingValue.DoubleValue -> prefs[doublePreferencesKey(name)] = v.value
                    is SettingValue.Text -> prefs[stringPreferencesKey(name)] = v.value
                    is SettingValue.Texts -> prefs[stringSetPreferencesKey(name)] = v.value
                }
            }
        }
    }

    private val statsEnabledKey = booleanPreferencesKey("stats_enabled")

    private fun typeMatches(name: String, value: SettingValue): Boolean = when (KEY_TYPES[name]) {
        null -> true
        "bool" -> value is SettingValue.Bool
        "int" -> value is SettingValue.IntValue
        "string" -> value is SettingValue.Text
        "strings" -> value is SettingValue.Texts
        else -> false
    }
    private val statsDetailedKey = booleanPreferencesKey("stats_detailed")
    private val statsHighContrastKey = booleanPreferencesKey("stats_high_contrast")
    private val statsPeriodKey = stringPreferencesKey("stats_period")
    private val cardReminderKey = booleanPreferencesKey("card_reminder_enabled")
    private val cardReminderMinuteKey = intPreferencesKey("card_reminder_minute")
    private val topUpAmountsKey = stringPreferencesKey("stats_top_up_amounts")
    private val pfandAmountsKey = stringPreferencesKey("stats_pfand_amounts")

    /** The card statistics settings (card screen gear). All off by default; amounts in thousandths of a euro. */
    val cardStats: Flow<CardStatsSettings> = store.data.map { prefs ->
        CardStatsSettings(
            enabled = prefs[statsEnabledKey] ?: false,
            detailed = prefs[statsDetailedKey] ?: false,
            highContrast = prefs[statsHighContrastKey] ?: false,
            period = StatsRange.kindOf(prefs[statsPeriodKey]),
            reminder = prefs[cardReminderKey] ?: false,
            reminderTime = prefs[cardReminderMinuteKey]?.takeIf { it in 0 until 24 * 60 }?.let { LocalTime.of(it / 60, it % 60) }
                ?: CardStatsSettings.DEFAULT_REMINDER_TIME,
            topUps = prefs[topUpAmountsKey]?.let(::decodeAmounts) ?: CardStatsSettings.DEFAULT_TOP_UPS,
            pfand = prefs[pfandAmountsKey]?.let(::decodeAmounts) ?: CardStatsSettings.DEFAULT_PFAND,
        )
    }

    suspend fun setStatsEnabled(on: Boolean) {
        store.edit { it[statsEnabledKey] = on }
    }

    suspend fun setStatsDetailed(on: Boolean) {
        store.edit { it[statsDetailedKey] = on }
    }

    suspend fun setStatsHighContrast(on: Boolean) {
        store.edit { it[statsHighContrastKey] = on }
    }

    /** The statistics overview's period: Monat, Semester or Gesamt. */
    suspend fun setStatsPeriod(kind: StatsRange.Kind) {
        store.edit { it[statsPeriodKey] = kind.name }
    }

    suspend fun setCardReminder(on: Boolean) {
        store.edit { it[cardReminderKey] = on }
    }

    suspend fun setCardReminderTime(time: LocalTime) {
        store.edit { it[cardReminderMinuteKey] = time.hour * 60 + time.minute }
    }

    /** Positive amounts only, sorted and without duplicates. */
    suspend fun setTopUpAmounts(amounts: List<Int>) {
        store.edit { it[topUpAmountsKey] = encodeAmounts(amounts) }
    }

    suspend fun setPfandAmounts(amounts: List<Int>) {
        store.edit { it[pfandAmountsKey] = encodeAmounts(amounts) }
    }

    private val lastCardScanKey = stringPreferencesKey("last_card_scan")

    /** The last balance read from any card (no card id), for the card screen before a scan; in the backup. */
    val lastCardScan: Flow<LastScan?> = store.data.map { LastScan.decode(it[lastCardScanKey]) }

    suspend fun setLastCardScan(scan: LastScan) {
        store.edit { it[lastCardScanKey] = scan.encode() }
    }

}

/** The color the old hue-only setting meant: the swatch tone of that hue (HSL saturation 62 %, lightness 52 %). */
internal fun hueToAccent(hue: Int): Int {
    val h = hue.mod(360) / 60.0
    val c = (1 - kotlin.math.abs(2 * 0.52 - 1)) * 0.62
    val x = c * (1 - kotlin.math.abs(h % 2 - 1))
    val (r, g, b) = when (h.toInt().coerceIn(0, 5)) {
        0 -> Triple(c, x, 0.0)
        1 -> Triple(x, c, 0.0)
        2 -> Triple(0.0, c, x)
        3 -> Triple(0.0, x, c)
        4 -> Triple(x, 0.0, c)
        else -> Triple(c, 0.0, x)
    }
    val m = 0.52 - c / 2
    fun ch(v: Double) = ((v + m) * 255 + 0.5).toInt().coerceIn(0, 255)
    return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

/** "10000,20000" <-> amounts; anything unreadable is dropped. An empty string is an empty list (all removed). */
internal fun decodeAmounts(text: String): List<Int> = text.split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { v -> v > 0 } }.distinct().sorted()

internal fun encodeAmounts(amounts: List<Int>): String = amounts.filter { it > 0 }.distinct().sorted().joinToString(",")

/**
 * The type of every key this app reads (`SettingsRepositoryTest` checks the list against the source). A backup value of
 * another type for one of these keys is dropped on import.
 */
internal val KEY_TYPES: Map<String, String> = mapOf(
    "card_reminder_enabled" to "bool", "card_reminder_minute" to "int", "compact_mode" to "bool",
    "custom_theme_accent" to "int", "custom_theme_base" to "string", "custom_theme_glow" to "bool",
    "custom_theme_hue" to "int", "custom_theme_overrides" to "string", "default_mensa_id" to "string",
    "dish_filters" to "string", "excluded_codes" to "string", "favorite_info" to "string", "favorites" to "strings",
    "filter_order" to "string", "last_card_scan" to "string", "legendary_favorites" to "bool", "mensa_order" to "string", "popup_launch_hint_dismissed" to "bool",
    "notified_favorites" to "strings", "notify_enabled" to "bool", "notify_mensen" to "strings",
    "notify_minute_of_day" to "int", "notify_permission_explained" to "bool", "notify_permission_requested" to "bool",
    "price_group" to "int", "stats_detailed" to "bool", "stats_enabled" to "bool", "stats_high_contrast" to "bool", "stats_pfand_amounts" to "string", "stats_period" to "string",
    "stats_top_up_amounts" to "string", "stundenplan_banner_hidden" to "bool", "theme_mode" to "string",
)
