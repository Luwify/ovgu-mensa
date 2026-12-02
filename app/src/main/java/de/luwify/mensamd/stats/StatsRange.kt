package de.luwify.mensamd.stats

import java.time.LocalDate
import java.time.Month

/**
 * The period the statistics overview shows: a calendar month, a semester (winter Oct-Mar, summer Apr-Sep) or everything
 * ([Kind.TOTAL], from the first event or scan to today). [start] and [end] are inclusive. Pure.
 */
data class StatsRange(val kind: Kind, val start: LocalDate, val end: LocalDate) {
    /** Stored by name (settings key `stats_period`). */
    enum class Kind { MONTH, SEMESTER, TOTAL }

    operator fun contains(date: LocalDate) = !date.isBefore(start) && !date.isAfter(end)

    /** A winter semester (starts in October): its label spans two years ("2026/27"). */
    val isWinter: Boolean get() = kind == Kind.SEMESTER && start.month == Month.OCTOBER

    /** The month or semester before; null for [Kind.TOTAL]. */
    fun previous(): StatsRange? = when (kind) {
        Kind.MONTH -> month(start.minusMonths(1))
        Kind.SEMESTER -> semester(start.minusMonths(6))
        Kind.TOTAL -> null
    }

    fun next(): StatsRange? = when (kind) {
        Kind.MONTH -> month(start.plusMonths(1))
        Kind.SEMESTER -> semester(start.plusMonths(6))
        Kind.TOTAL -> null
    }

    /** Whether the arrow back leads somewhere: the period before still has a day on or after [first] (the first data). */
    fun canGoBack(first: LocalDate?): Boolean = first != null && previous()?.let { !it.end.isBefore(first) } == true

    /** Whether the arrow forward leads somewhere: never past the period containing [today]. */
    fun canGoForward(today: LocalDate): Boolean = next()?.let { !it.start.isAfter(today) } == true

    companion object {
        fun month(date: LocalDate): StatsRange {
            val start = date.withDayOfMonth(1)
            return StatsRange(Kind.MONTH, start, start.plusMonths(1).minusDays(1))
        }

        /** The semester containing [date]: April-September or October-March. */
        fun semester(date: LocalDate): StatsRange {
            val start = when (date.monthValue) {
                in 4..9 -> LocalDate.of(date.year, 4, 1)
                in 10..12 -> LocalDate.of(date.year, 10, 1)
                else -> LocalDate.of(date.year - 1, 10, 1)
            }
            return StatsRange(Kind.SEMESTER, start, start.plusMonths(6).minusDays(1))
        }

        /** Everything: from the first event or scan (today without any) to [today]. */
        fun total(data: StatsData, today: LocalDate): StatsRange =
            StatsRange(Kind.TOTAL, firstDay(data)?.let { minOf(it, today) } ?: today, today)

        /** The period of [kind] containing [today]. */
        fun current(kind: Kind, data: StatsData, today: LocalDate): StatsRange = when (kind) {
            Kind.MONTH -> month(today)
            Kind.SEMESTER -> semester(today)
            Kind.TOTAL -> total(data, today)
        }

        /** The earliest day with an event or a scan; null without either. */
        fun firstDay(data: StatsData): LocalDate? =
            listOfNotNull(data.events.minOfOrNull { it.date }, data.scans.minOfOrNull { it.date }).minOrNull()

        fun kindOf(name: String?): Kind = Kind.entries.firstOrNull { it.name == name } ?: Kind.MONTH
    }
}
