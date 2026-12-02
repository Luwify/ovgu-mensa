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

    /** One bar group: the week (starting Monday) or month starting at [start]. */
    data class Period(val start: LocalDate, val spent: Int, val toppedUp: Int)

    data class Weekday(val day: DayOfWeek, val spent: Int, val payments: Int)

    data class BalancePoint(val at: Long, val balance: Int)

    data class Totals(
        val spentThisMonth: Int,
        val toppedUpThisMonth: Int,
        /** Pfand returned this month (Pfand events). */
        val pfandThisMonth: Int,
        /** Pfand paid with drinks this month ([CardEvent.pfandPaid]): not part of [spentThisMonth]. */
        val pfandPaidThisMonth: Int,
        /**
         * Spending per visit: a "visit" is one payment, and a payment that stands for at least two ([CardEvent.payments])
         * counts as that many. Null without payments.
         */
        val averagePerVisit: Int?,
        /**
         * This month's spending per Mensa day ([mensaDays]): weekdays (Mon-Fri) from the first scan (or the month's start)
         * to today on which the default Mensa had a menu, plus every day with a payment. Days the menu cache doesn't
         * cover count as normal weekdays ([estimatedDays] of them, none of which had a payment). Null without such days.
         */
        val averagePerDay: Int?,
        val mensaDays: Int,
        val estimatedDays: Int,
        /** This month's spending per day with at least one payment (an undated payment counts on its scan's day). */
        val averagePerPaymentDay: Int?,
        val payments: Int,
        val currentBalance: Int?,
    )

    fun periodStart(date: LocalDate, unit: Unit): LocalDate = when (unit) {
        Unit.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Unit.MONTH -> date.withDayOfMonth(1)
    }

    /**
     * The last [count] periods up to the one containing [today], oldest first; empty periods included, but none before the
     * first period with any event (the axis starts where the data does; the current period is always there).
     */
    fun periods(events: List<CardEvent>, unit: Unit, today: LocalDate, count: Int): List<Period> {
        val last = periodStart(today, unit)
        val first = events.minOfOrNull { it.date }?.let { periodStart(it, unit) } ?: last
        val starts = (count - 1 downTo 0).map { i -> if (unit == Unit.WEEK) last.minusWeeks(i.toLong()) else last.minusMonths(i.toLong()) }
            .filter { !it.isBefore(first) || it == last }
        val byStart = events.groupBy { periodStart(it.date, unit) }
        return starts.map { start ->
            val list = byStart[start].orEmpty()
            Period(start, list.sumOf { it.spent }, list.sumOfKind(EventKind.TOP_UP))
        }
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

    /** [coverage] null = no menu information at all: every weekday counts as an estimate. */
    fun totals(data: StatsData, today: LocalDate, coverage: MenuCoverage? = null): Totals {
        val month = periodStart(today, Unit.MONTH)
        val thisMonth = data.events.filter { periodStart(it.date, Unit.MONTH) == month }
        val payments = data.events.filter { it.kind == EventKind.PAYMENT && it.spent > 0 }
        val spent = payments.sumOf { it.spent.toLong() }
        // A payment kept as "at least 2" counts as that many visits.
        val visits = payments.sumOf { it.payments }
        val monthPayments = payments.filter { !it.date.isBefore(month) && !it.date.isAfter(today) }
        val paymentDays = monthPayments.map { it.date }.toSet()
        val from = data.scans.minOfOrNull { it.date }?.let { maxOf(it, month) } ?: month
        val estimated = mutableSetOf<LocalDate>()
        val menuDays = paymentDays.toMutableSet()
        var date = from
        while (!date.isAfter(today)) {
            if (date.dayOfWeek.value <= 5 && date !in paymentDays) {
                when {
                    coverage == null || !coverage.covers(date) -> { estimated += date; menuDays += date }
                    date in coverage.openDays -> menuDays += date
                }
            }
            date = date.plusDays(1)
        }
        val spentMonth = thisMonth.sumOf { it.spent }
        return Totals(
            spentThisMonth = spentMonth,
            toppedUpThisMonth = thisMonth.sumOfKind(EventKind.TOP_UP),
            pfandThisMonth = thisMonth.sumOfKind(EventKind.PFAND),
            pfandPaidThisMonth = thisMonth.sumOf { it.pfandPaid },
            averagePerVisit = visits.takeIf { it > 0 }?.let { (spent / it).toInt() },
            averagePerDay = menuDays.size.takeIf { it > 0 }?.let { spentMonth / it },
            mensaDays = menuDays.size,
            estimatedDays = estimated.size,
            averagePerPaymentDay = paymentDays.size.takeIf { it > 0 }?.let { spentMonth / it },
            payments = visits,
            currentBalance = data.scans.lastOrNull { data.card == null || it.card == data.card.hash }?.balance
                ?: data.scans.lastOrNull()?.balance,
        )
    }

    private fun List<CardEvent>.sumOfKind(kind: EventKind) = filter { it.kind == kind }.sumOf { it.amount }
}
