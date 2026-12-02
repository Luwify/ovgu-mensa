package de.luwify.mensamd.stats

import de.luwify.mensamd.model.MenuDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Numbers for the statistics overview, from [StatsData]. Pure; amounts in mills. Spending is [CardEvent.spent]: Pfand paid
 * with a drink comes back, so it is shown apart; a payment of Pfand only is no visit.
 */
object StatsSummary {
    enum class Unit { WEEK, MONTH }

    /** One bar: the week, month or semester starting at [start]. */
    data class Period(val start: LocalDate, val spent: Int, val toppedUp: Int)

    data class Weekday(val day: DayOfWeek, val spent: Int, val payments: Int)

    data class BalancePoint(val at: Long, val balance: Int)

    data class Totals(
        /** Spending in the range ([CardEvent.spent]: Pfand paid with drinks left out). */
        val spent: Int,
        val toppedUp: Int,
        /** Pfand returned in the range (Pfand events). */
        val pfandReturned: Int,
        /** Pfand paid with drinks in the range ([CardEvent.pfandPaid]): not part of [spent]. */
        val pfandPaid: Int,
        /**
         * Spending per visit in the range: a "visit" is one payment, and a payment that stands for at least two
         * ([CardEvent.payments]) counts as that many. Null without payments.
         */
        val averagePerVisit: Int?,
        /**
         * Spending per Mensa day ([mensaDays]): weekdays (Mon-Fri) of the range from the first scan to today on which the
         * default Mensa had a menu, plus every day with a payment. Days the menu cache doesn't cover count as normal
         * weekdays ([estimatedDays] of them, none of which had a payment). Null without such days.
         */
        val averagePerDay: Int?,
        val mensaDays: Int,
        val estimatedDays: Int,
        /** Spending per day with at least one payment (an undated payment counts on its scan's day). */
        val averagePerPaymentDay: Int?,
        val payments: Int,
        /** The latest scan of the registered card (else of any card): always current, whatever the range. */
        val currentBalance: Int?,
    )

    fun periodStart(date: LocalDate, unit: Unit): LocalDate = when (unit) {
        Unit.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Unit.MONTH -> date.withDayOfMonth(1)
    }

    /**
     * Spending per weekday, only payments whose day is known. Monday to Friday always; Saturday and Sunday only when
     * there was a payment then.
     */
    fun weekdays(events: List<CardEvent>): List<Weekday> {
        val payments = events.filter { it.kind == EventKind.PAYMENT && it.dateKnown }
        return DayOfWeek.entries.mapNotNull { day ->
            val list = payments.filter { it.date.dayOfWeek == day }
            if (list.isEmpty() && day.value >= 6) null else Weekday(day, list.sumOf { it.spent }, list.filter { it.spent > 0 }.sumOf { it.payments })
        }
    }

    /** The balance at every scan of the current card ([card] = its hash; null = every scan), oldest first. */
    fun balance(scans: List<Scan>, card: String?): List<BalancePoint> =
        scans.filter { card == null || it.card == card }.map { BalancePoint(it.at, it.balance) }

    /**
     * What the cache knows about the default Mensa's open days: the days of [openDays] had dishes. A weekday between
     * [first] and [last] that is not in [openDays] was closed (holiday); outside that window nothing is known.
     */
    data class MenuCoverage(val openDays: Set<LocalDate>, val first: LocalDate, val last: LocalDate) {
        fun covers(date: LocalDate) = !date.isBefore(first) && !date.isAfter(last)
    }

    /**
     * The coverage of a cached menu page: [days] as listed (kept past days included), [fetchedOn] the day it was fetched
     * (a page fetched that day knows that day even when it lists nothing for it). Null without a page ([days] null).
     */
    fun coverage(days: List<MenuDay>?, fetchedOn: LocalDate?): MenuCoverage? {
        if (days == null) return null
        val listed = days.map { it.date }
        val first = listOfNotNull(listed.minOrNull(), fetchedOn).minOrNull() ?: return null
        val last = listOfNotNull(listed.maxOrNull(), fetchedOn).maxOrNull() ?: return null
        return MenuCoverage(days.filter { it.dishes.isNotEmpty() }.map { it.date }.toSet(), first, last)
    }

    /** [coverage] null = no menu information at all: every weekday counts as an estimate. Days after [today] never count. */
    fun totals(data: StatsData, range: StatsRange, today: LocalDate, coverage: MenuCoverage? = null): Totals {
        val inRange = data.events.filter { it.date in range && !it.date.isAfter(today) }
        val payments = inRange.filter { it.kind == EventKind.PAYMENT && it.spent > 0 }
        val spent = inRange.sumOf { it.spent }
        // A payment kept as "at least 2" counts as that many visits.
        val visits = payments.sumOf { it.payments }
        val paymentDays = payments.map { it.date }.toSet()
        val from = data.scans.minOfOrNull { it.date }?.let { maxOf(it, range.start) } ?: range.start
        val to = minOf(range.end, today)
        val estimated = mutableSetOf<LocalDate>()
        val menuDays = paymentDays.toMutableSet()
        var date = from
        while (!date.isAfter(to)) {
            if (date.dayOfWeek.value <= 5 && date !in paymentDays) {
                when {
                    coverage == null || !coverage.covers(date) -> { estimated += date; menuDays += date }
                    date in coverage.openDays -> menuDays += date
                }
            }
            date = date.plusDays(1)
        }
        return Totals(
            spent = spent,
            toppedUp = inRange.sumOfKind(EventKind.TOP_UP),
            pfandReturned = inRange.sumOfKind(EventKind.PFAND),
            pfandPaid = inRange.sumOf { it.pfandPaid },
            averagePerVisit = visits.takeIf { it > 0 }?.let { spent / it },
            averagePerDay = menuDays.size.takeIf { it > 0 }?.let { spent / it },
            mensaDays = menuDays.size,
            estimatedDays = estimated.size,
            averagePerPaymentDay = paymentDays.size.takeIf { it > 0 }?.let { spent / it },
            payments = visits,
            currentBalance = data.scans.lastOrNull { data.card == null || it.card == data.card.hash }?.balance
                ?: data.scans.lastOrNull()?.balance,
        )
    }

    /**
     * The comparison line: spending in [range] minus spending in the period before it (month or semester). While [range]
     * is running (contains [today]), the period before counts only up to the same day (Dec 1-2 against Nov 1-2), so the
     * line doesn't swing at every period's start; a past period is compared whole. Null for [StatsRange.Kind.TOTAL] and
     * when the period before lies entirely before the first event or scan (nothing to compare).
     */
    fun change(data: StatsData, range: StatsRange, today: LocalDate): Int? {
        val previous = range.previous() ?: return null
        val first = StatsRange.firstDay(data) ?: return null
        if (previous.end.isBefore(first)) return null
        val until = if (today in range) today.minusMonths(if (range.kind == StatsRange.Kind.MONTH) 1 else 6) else previous.end
        fun spentIn(r: StatsRange, last: LocalDate) = data.events.filter { it.date in r && !it.date.isAfter(last) }.sumOf { it.spent }
        return spentIn(range, today) - spentIn(previous, until)
    }

    /** The events of [range] (up to [today]), for the charts and the meals below the numbers. */
    fun eventsIn(events: List<CardEvent>, range: StatsRange, today: LocalDate): List<CardEvent> =
        events.filter { it.date in range && !it.date.isAfter(today) }

    /** The bar chart of a range: the weeks of a month, the months of a semester, all months (or semesters, past [MAX_MONTH_BARS]). */
    data class Bars(val unit: BarUnit, val periods: List<Period>)

    enum class BarUnit { WEEK, MONTH, SEMESTER }

    const val MAX_MONTH_BARS = 12

    /**
     * The bars of [range] up to [today], oldest first. Month: one bar per week (starting Monday) that has a day in the
     * month, counting only the month's days ([Period.start] = the week's first day in the month); a part of a week with
     * only Saturday/Sunday and nothing on it is left out. Semester: its months.
     * Total: every month from the first one with data, or every semester when that would be more than [MAX_MONTH_BARS].
     */
    fun bars(events: List<CardEvent>, range: StatsRange, today: LocalDate): Bars {
        val list = eventsIn(events, range, today)
        val last = minOf(range.end, today)
        fun sums(start: LocalDate, end: LocalDate): Period {
            val inside = list.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
            return Period(start, inside.sumOf { it.spent }, inside.sumOfKind(EventKind.TOP_UP))
        }
        fun months(from: LocalDate) = generateSequence(from.withDayOfMonth(1)) { it.plusMonths(1) }.takeWhile { !it.isAfter(last) }
            .map { sums(it, it.plusMonths(1).minusDays(1)) }.toList()
        return when (range.kind) {
            StatsRange.Kind.MONTH -> Bars(
                BarUnit.WEEK,
                generateSequence(range.start) { periodStart(it, Unit.WEEK).plusWeeks(1) }.takeWhile { !it.isAfter(last) }
                    .map { it to minOf(periodStart(it, Unit.WEEK).plusDays(6), range.end) }
                    // A weekend cut off by the month's start or end (Sun 1st, Sat 31st) is no bar of its own unless paid then.
                    .map { (start, end) -> sums(start, end).takeIf { p -> p.spent > 0 || p.toppedUp > 0 || hasWeekday(start, end) } }
                    .filterNotNull().toList(),
            )
            StatsRange.Kind.SEMESTER -> Bars(BarUnit.MONTH, months(range.start))
            StatsRange.Kind.TOTAL -> {
                val byMonth = months(range.start)
                if (byMonth.size <= MAX_MONTH_BARS) Bars(BarUnit.MONTH, byMonth)
                else Bars(
                    BarUnit.SEMESTER,
                    generateSequence(StatsRange.semester(range.start)) { it.next() }.takeWhile { !it.start.isAfter(last) }
                        .map { sums(it.start, it.end) }.toList(),
                )
            }
        }
    }

    private fun hasWeekday(start: LocalDate, end: LocalDate) =
        generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.any { it.dayOfWeek.value <= 5 }

    /** The balance at every scan of the current card ([card] = its hash; null = every scan) in [range], oldest first. */
    fun balance(scans: List<Scan>, card: String?, range: StatsRange): List<BalancePoint> =
        scans.filter { it.date in range }.let { balance(it, card) }

    private fun List<CardEvent>.sumOfKind(kind: EventKind) = filter { it.kind == kind }.sumOf { it.amount }
}
