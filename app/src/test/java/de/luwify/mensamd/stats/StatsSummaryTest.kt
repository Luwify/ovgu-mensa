package de.luwify.mensamd.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import de.luwify.mensamd.model.Dish
import de.luwify.mensamd.model.LocalizedText
import de.luwify.mensamd.model.MenuDay
import java.time.DayOfWeek
import java.time.LocalDate

class StatsSummaryTest {
    private val thu = LocalDate.of(2026, 11, 5)
    private var id = 0L
    /** The current month's totals, as the overview shows them by default. */
    private fun m(data: StatsData, today: LocalDate, cov: StatsSummary.MenuCoverage? = null) = StatsSummary.totals(data, StatsRange.month(today), today, cov)
    private fun ev(kind: EventKind, amount: Int, date: LocalDate, known: Boolean = true) = CardEvent(++id, 0, kind, amount, date, known)

    private val events = listOf(
        ev(EventKind.PAYMENT, 3_100, thu),
        ev(EventKind.PAYMENT, 2_500, thu.minusDays(3)), // Monday same week
        ev(EventKind.TOP_UP, 20_000, thu.minusDays(3)),
        ev(EventKind.PAYMENT, 4_400, thu.minusDays(7)), // previous week (Thursday)
        ev(EventKind.PAYMENT, 5_000, thu.minusDays(8), known = false),
        ev(EventKind.PFAND, 2_000, thu),
        ev(EventKind.PAYMENT, 1_000, LocalDate.of(2026, 10, 31)), // Saturday, October
    )

    @Test fun weekdaysOnlyKnownDatesAndWeekendOnlyWhenUsed() {
        val days = StatsSummary.weekdays(events)
        assertEquals(DayOfWeek.MONDAY, days.first().day)
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY), days.map { it.day })
        assertEquals(3_100 + 4_400, days.first { it.day == DayOfWeek.THURSDAY }.spent)
        assertEquals(0, days.first { it.day == DayOfWeek.WEDNESDAY }.spent) // the unknown-date payment doesn't count
    }

    @Test fun totals() {
        val data = StatsData(events = events, scans = listOf(Scan(1, 1, thu, "h", 7_000, 3_100)), card = RegisteredCard("s", "h", 0))
        val t = m(data, thu)
        assertEquals(3_100 + 2_500, t.spent)
        assertEquals(20_000, t.toppedUp)
        assertEquals(2_000, t.pfandReturned)
        // Only this month's payments: October's three are another period.
        assertEquals((3_100 + 2_500) / 2, t.averagePerVisit)
        assertEquals(7_000, t.currentBalance)
        assertNull(m(StatsData(), thu).averagePerVisit)
    }

    @Test fun balanceOnlyOfTheCurrentCard() {
        val scans = listOf(Scan(1, 10, thu, "a", 100), Scan(2, 20, thu, "b", 200), Scan(3, 30, thu, "a", 50))
        assertEquals(listOf(100, 50), StatsSummary.balance(scans, "a").map { it.balance })
    }

    @Test fun averagesPerVisitAndPerDay() {
        val d = StatsData(events = listOf(
            CardEvent(1, 0, EventKind.PAYMENT, 3_000, thu, true),
            CardEvent(2, 0, EventKind.PAYMENT, 6_000, thu, true, payments = 2), // at least two payments
            CardEvent(3, 0, EventKind.PAYMENT, 3_000, thu.minusDays(1), true),
            CardEvent(4, 0, EventKind.TOP_UP, 50_000, thu, true),
        ))
        val t = m(d, thu)
        assertEquals(3_000, t.averagePerVisit) // 12 € over 4 visits
        assertEquals(6_000, t.averagePerPaymentDay) // 12 € over 2 days with a payment
        // No scan and no menu information: Mon 2. and Tue 3. count as estimated weekdays, plus the two payment days.
        assertEquals(3_000, t.averagePerDay)
        assertEquals(4, t.mensaDays)
        assertEquals(2, t.estimatedDays)
        assertEquals(4, t.payments)
    }

    /** Pfand paid with a drink is shown apart: not spending, not a visit when it is all the payment was. */
    @Test fun pfandPaidIsNotSpending() {
        val drink = CardEvent(1, 0, EventKind.PAYMENT, 1_050, thu, true, MealRecord(extras = listOf(ExtraItem(Extras.DRINK, 900), ExtraItem(Extras.PFAND, 150))))
        val onlyPfand = CardEvent(2, 0, EventKind.PAYMENT, 250, thu.plusDays(1), true, MealRecord(extras = listOf(ExtraItem(Extras.PFAND, 250))))
        val back = CardEvent(3, 0, EventKind.PFAND, 150, thu, true)
        val t = m(StatsData(events = listOf(drink, onlyPfand, back)), thu.plusDays(1))
        assertEquals(900, t.spent)
        assertEquals(400, t.pfandPaid)
        assertEquals(150, t.pfandReturned)
        assertEquals(1, t.payments)
        assertEquals(900, t.averagePerVisit)
        assertEquals(900, t.averagePerPaymentDay)
        assertEquals(900, StatsSummary.weekdays(listOf(drink, onlyPfand)).first { it.day == thu.dayOfWeek }.spent)
        assertEquals(900, StatsSummary.bars(listOf(drink, onlyPfand), StatsRange.month(thu), thu.plusDays(1)).periods.sumOf { it.spent })
    }

    // ---- "Ø pro Tag" (Mensa days) and "Ø pro Mensatag" (days with a payment), current month ----

    private val mon = LocalDate.of(2026, 11, 2)
    private fun pay(amount: Int, date: LocalDate) = ev(EventKind.PAYMENT, amount, date)
    private fun scan(date: LocalDate) = Scan(1, 1, date, "h", 0)
    private fun menu(vararg dates: LocalDate) = dates.map { MenuDay(it, listOf(dish())) }
    private fun dish() = Dish(LocalizedText("Gericht", "Dish"), emptyList(), emptyList(), emptyList(), emptyList(), null, null)

    /** A week of 5 weekdays with a menu on 3 of them: the open days are the divisor, the other two are not counted. */
    @Test fun weekWithThreeMensaDaysOutOfFive() {
        val cov = StatsSummary.coverage(menu(mon, mon.plusDays(2), mon.plusDays(4)), mon.plusDays(4))
        val data = StatsData(events = listOf(pay(3_000, mon), pay(3_000, mon.plusDays(2)), pay(3_000, mon.plusDays(4))), scans = listOf(scan(mon)))
        val t = m(data, mon.plusDays(4), cov)
        assertEquals(3, t.mensaDays)
        assertEquals(0, t.estimatedDays)
        assertEquals(3_000, t.averagePerDay)
        assertEquals(3_000, t.averagePerPaymentDay)
        // Only one payment: still 9 € / 3 days would be wrong, 3 € over 3 Mensa days = 1 €; per payment day 3 €.
        val one = m(StatsData(events = listOf(pay(3_000, mon)), scans = listOf(scan(mon))), mon.plusDays(4), cov)
        assertEquals(1_000, one.averagePerDay)
        assertEquals(3_000, one.averagePerPaymentDay)
    }

    /** A holiday inside the cached window is no Mensa day; the days after it still are. */
    @Test fun holidayWeek() {
        val holiday = mon.plusDays(3) // Thursday: no menu
        val cov = StatsSummary.coverage(menu(mon, mon.plusDays(1), mon.plusDays(2), mon.plusDays(4)), mon.plusDays(4))
        val data = StatsData(events = listOf(pay(2_000, mon), pay(2_000, mon.plusDays(1)), pay(2_000, mon.plusDays(2)), pay(2_000, mon.plusDays(4))), scans = listOf(scan(mon)))
        val t = m(data, mon.plusDays(4), cov)
        assertEquals(4, t.mensaDays)
        assertEquals(0, t.estimatedDays)
        assertEquals(2_000, t.averagePerDay)
        // Empty dishes on a listed day = closed as well.
        val closedListed = StatsSummary.coverage(listOf(MenuDay(holiday, emptyList())) + menu(mon), mon.plusDays(4))!!
        assertEquals(setOf(mon), closedListed.openDays)
    }

    /** A payment always counts, on a closed day or where nothing is cached; days without any menu information are estimated. */
    @Test fun paymentsOnDaysWithoutMenuInformation() {
        // The cache covers Mon-Tue only (Tue closed); Wed is not covered, Thu has a payment, Fri today.
        val cov = StatsSummary.coverage(menu(mon), mon.plusDays(1))
        val data = StatsData(
            events = listOf(pay(1_000, mon), pay(1_500, mon.plusDays(1)), pay(2_500, mon.plusDays(3))),
            scans = listOf(scan(mon)),
        )
        val t = m(data, mon.plusDays(4), cov)
        // Mon (menu + payment), Tue (closed, but paid), Wed (estimated), Thu (paid, not covered: no estimate), Fri (estimated).
        assertEquals(5, t.mensaDays)
        assertEquals(2, t.estimatedDays)
        assertEquals(1_000, t.averagePerDay)
        assertEquals(1_666, t.averagePerPaymentDay) // 5,00 € over 3 paid days, truncated
        // Nothing cached at all: every weekday is an estimate, the paid day is not.
        val none = m(data, mon.plusDays(4), null)
        assertEquals(5, none.mensaDays)
        assertEquals(2, none.estimatedDays)
        // A payment on a weekend counts as a day of its own.
        val sat = m(StatsData(events = listOf(pay(1_000, mon.plusDays(5))), scans = listOf(scan(mon.plusDays(5)))), mon.plusDays(5), cov)
        assertEquals(1, sat.mensaDays)
    }

    @Test fun periodBoundaries() {
        val dec1 = LocalDate.of(2026, 12, 1) // Tuesday
        val cov = StatsSummary.coverage(menu(dec1, dec1.minusDays(1)), dec1)
        // The scan before the month: the period starts on the 1st, last month's payments and days are left out.
        val old = StatsData(events = listOf(pay(9_000, LocalDate.of(2026, 11, 30))), scans = listOf(scan(LocalDate.of(2026, 11, 20))))
        val t0 = m(old, dec1, cov)
        assertEquals(1, t0.mensaDays) // only Dec 1 (open, today)
        assertEquals(0, t0.averagePerDay)
        assertNull(t0.averagePerPaymentDay)
        // Today is the first day of the month and has a payment.
        val first = StatsData(events = listOf(pay(2_400, dec1)), scans = listOf(scan(LocalDate.of(2026, 11, 20))))
        assertEquals(2_400, m(first, dec1, cov).averagePerDay)
        // The first scan inside the month: earlier weekdays of the month are not counted.
        val nov = LocalDate.of(2026, 11, 5)
        val late = StatsData(events = listOf(pay(3_000, nov)), scans = listOf(scan(LocalDate.of(2026, 11, 4))))
        val c = StatsSummary.coverage(menu(LocalDate.of(2026, 11, 4), nov), nov)
        val t = m(late, nov, c)
        assertEquals(2, t.mensaDays) // Wed 4 and Thu 5; Mon 2 and Tue 3 lie before the first scan
        assertEquals(1_500, t.averagePerDay)
        // Without any scan the month's start is the start.
        assertEquals(4, m(StatsData(events = listOf(pay(3_000, nov))), nov, null).mensaDays)
        // No payment, no day: nothing to divide by when today is a weekend before any weekday of the month... start of month Sunday.
        val sun = LocalDate.of(2026, 11, 1)
        assertNull(m(StatsData(), sun, null).averagePerDay)
    }

    @Test fun coverageFromTheCachedPage() {
        assertNull(StatsSummary.coverage(null, mon))
        // A closed Mensa fetched today: today is known, with no open day.
        val closed = StatsSummary.coverage(emptyList(), mon)!!
        assertEquals(emptySet<LocalDate>(), closed.openDays)
        assertEquals(true, closed.covers(mon))
        assertEquals(false, closed.covers(mon.minusDays(1)))
        // The fetch day extends the window past the last listed day.
        val c = StatsSummary.coverage(menu(mon), mon.plusDays(2))!!
        assertEquals(mon..mon.plusDays(2), c.first..c.last)
    }
}

class NiceMaxTest {
    @Test fun roundsUpToCleanEuros() {
        assertEquals(1_000, de.luwify.mensamd.ui.stats.niceMax(0))
        assertEquals(30_000, de.luwify.mensamd.ui.stats.niceMax(27_800))
        assertEquals(20_000, de.luwify.mensamd.ui.stats.niceMax(20_000))
        assertEquals(80_000, de.luwify.mensamd.ui.stats.niceMax(61_000))
        assertEquals(100_000, de.luwify.mensamd.ui.stats.niceMax(80_001))
    }
}
