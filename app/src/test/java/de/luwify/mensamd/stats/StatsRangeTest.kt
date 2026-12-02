package de.luwify.mensamd.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The overview's periods (Monat / Semester / Gesamt) and the numbers, comparison and bars computed for them. */
class StatsRangeTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private var id = 0L
    private fun pay(amount: Int, date: LocalDate, payments: Int = 1) = CardEvent(++id, 0, EventKind.PAYMENT, amount, date, true, payments = payments)
    private fun topUp(amount: Int, date: LocalDate) = CardEvent(++id, 0, EventKind.TOP_UP, amount, date, true)
    private fun scan(date: LocalDate, balance: Int = 0) = Scan(++id, id * 1000, date, "h", balance)

    private val today = d(2026, 12, 2) // Wednesday

    @Test fun monthBoundsAndSteps() {
        val dec = StatsRange.month(today)
        assertEquals(d(2026, 12, 1) to d(2026, 12, 31), dec.start to dec.end)
        assertEquals(d(2026, 11, 1) to d(2026, 11, 30), dec.previous()!!.start to dec.previous()!!.end)
        assertEquals(StatsRange.month(d(2027, 1, 15)), dec.next())
        // February in a leap year.
        assertEquals(d(2028, 2, 29), StatsRange.month(d(2028, 2, 3)).end)
        // Forward never past the current month; back only while the month before has data.
        assertFalse(dec.canGoForward(today))
        assertTrue(dec.previous()!!.canGoForward(today))
        assertTrue(dec.canGoBack(d(2026, 11, 30)))
        assertFalse(dec.canGoBack(d(2026, 12, 1)))
        assertFalse(dec.canGoBack(null))
    }

    @Test fun semestersRunOctoberToMarchAndAprilToSeptember() {
        val winter = StatsRange.semester(today)
        assertEquals(d(2026, 10, 1) to d(2027, 3, 31), winter.start to winter.end)
        assertTrue(winter.isWinter)
        // January and March still belong to the winter semester that started the October before.
        assertEquals(winter, StatsRange.semester(d(2027, 1, 10)))
        assertEquals(winter, StatsRange.semester(d(2027, 3, 31)))
        val summer = StatsRange.semester(d(2027, 4, 1))
        assertEquals(d(2027, 4, 1) to d(2027, 9, 30), summer.start to summer.end)
        assertFalse(summer.isWinter)
        assertEquals(summer, winter.next())
        assertEquals(StatsRange.semester(d(2026, 6, 1)), winter.previous())
        assertTrue(winter.canGoBack(d(2026, 9, 30)))
        assertFalse(winter.canGoBack(d(2026, 10, 1)))
    }

    @Test fun totalStartsAtTheFirstEventOrScan() {
        val data = StatsData(events = listOf(pay(3_000, d(2026, 10, 5))), scans = listOf(scan(d(2026, 9, 28))))
        val total = StatsRange.total(data, today)
        assertEquals(d(2026, 9, 28) to today, total.start to total.end)
        assertNull(total.previous())
        assertFalse(total.canGoBack(d(2020, 1, 1)))
        assertFalse(total.canGoForward(today))
        assertEquals(today, StatsRange.total(StatsData(), today).start)
        assertEquals(StatsRange.Kind.MONTH, StatsRange.kindOf(null))
        assertEquals(StatsRange.Kind.MONTH, StatsRange.kindOf("WEEK"))
        assertEquals(StatsRange.Kind.TOTAL, StatsRange.kindOf("TOTAL"))
    }

    private val data = StatsData(
        events = listOf(
            pay(3_000, d(2026, 9, 30)), // summer semester, September
            topUp(20_000, d(2026, 10, 1)),
            pay(4_000, d(2026, 10, 1)),
            pay(5_000, d(2026, 11, 2)),
            pay(6_000, d(2026, 11, 3), payments = 2),
            pay(2_000, d(2026, 12, 1)),
            pay(9_000, d(2026, 12, 7)), // after today: never counted
        ),
        scans = listOf(scan(d(2026, 9, 28), 50_000), scan(d(2026, 12, 1), 12_340)),
    )

    @Test fun totalsFollowTheRange() {
        val nov = StatsSummary.totals(data, StatsRange.month(d(2026, 11, 1)), today)
        assertEquals(11_000, nov.spent)
        assertEquals(0, nov.toppedUp)
        assertEquals(3, nov.payments)
        assertEquals(11_000 / 3, nov.averagePerVisit)
        assertEquals(11_000 / 2, nov.averagePerPaymentDay)
        // No menu information: all 21 weekdays of November are counted (2 with a payment, 19 estimated).
        assertEquals(21, nov.mensaDays)
        assertEquals(19, nov.estimatedDays)
        // The balance is always the latest scan, whatever the period.
        assertEquals(12_340, nov.currentBalance)

        val winter = StatsSummary.totals(data, StatsRange.semester(today), today)
        assertEquals(4_000 + 5_000 + 6_000 + 2_000, winter.spent)
        assertEquals(20_000, winter.toppedUp)
        // Oct 1 to Dec 2: 22 + 21 + 2 weekdays; days after today are not counted.
        assertEquals(45, winter.mensaDays)

        val total = StatsSummary.totals(data, StatsRange.total(data, today), today)
        assertEquals(3_000 + 4_000 + 5_000 + 6_000 + 2_000, total.spent)
        assertEquals(20_000 / 5, total.averagePerPaymentDay)
        // From the first scan (Mon Sep 28): Sep 28-30 + the 45 weekdays above.
        assertEquals(48, total.mensaDays)
    }

    @Test fun comparisonWithThePeriodBefore() {
        // December is running (today Dec 2): against Nov 1-2 only (5,00 €), not the whole November (11,00 €).
        assertEquals(2_000 - 5_000, StatsSummary.change(data, StatsRange.month(today), today))
        assertEquals(2_000 - 0, StatsSummary.change(data, StatsRange.month(today), d(2026, 12, 1)))
        // Past months are compared whole.
        assertEquals(11_000 - 4_000, StatsSummary.change(data, StatsRange.month(d(2026, 11, 1)), today))
        // September has data (a scan and a payment): October compares to it.
        assertEquals(4_000 - 3_000, StatsSummary.change(data, StatsRange.month(d(2026, 10, 1)), today))
        // August lies before the first data: no comparison for September.
        assertNull(StatsSummary.change(data, StatsRange.month(d(2026, 9, 1)), today))
        // The running winter semester against the summer semester up to June 2 (nothing then).
        assertEquals(17_000, StatsSummary.change(data, StatsRange.semester(today), today))
        // On the 31st, the month before (30 days) counts to its end.
        val mar31 = d(2027, 3, 31)
        val spring = StatsData(events = listOf(pay(1_000, d(2027, 2, 28)), pay(500, mar31)))
        assertEquals(500 - 1_000, StatsSummary.change(spring, StatsRange.month(mar31), mar31))
        assertNull(StatsSummary.change(data, StatsRange.total(data, today), today))
        assertNull(StatsSummary.change(StatsData(), StatsRange.month(today), today))
    }

    @Test fun monthBarsAreItsWeeksClippedToTheMonth() {
        val nov = StatsSummary.bars(data.events, StatsRange.month(d(2026, 11, 1)), today)
        assertEquals(StatsSummary.BarUnit.WEEK, nov.unit)
        // The weeks from Nov 2, 9, 16, 23 and 30 (only the 30th); Sun Nov 1 alone is a weekend without payments: no bar.
        assertEquals(listOf(2, 9, 16, 23, 30).map { d(2026, 11, it) }, nov.periods.map { it.start })
        assertEquals(listOf(11_000, 0, 0, 0, 0), nov.periods.map { it.spent })
        // Paid on that Sunday: it gets its bar.
        val sunday = StatsSummary.bars(listOf(pay(1_500, d(2026, 11, 1))), StatsRange.month(d(2026, 11, 1)), today)
        assertEquals(d(2026, 11, 1), sunday.periods.first().start)
        assertEquals(1_500, sunday.periods.first().spent)
        // The week of Nov 30 ends with the month: Dec 1's payment is December's.
        val dec = StatsSummary.bars(data.events, StatsRange.month(today), today)
        assertEquals(listOf(d(2026, 12, 1)), dec.periods.map { it.start })
        assertEquals(listOf(2_000), dec.periods.map { it.spent })
    }

    @Test fun semesterBarsAreMonthsUpToToday() {
        val winter = StatsSummary.bars(data.events, StatsRange.semester(today), today)
        assertEquals(StatsSummary.BarUnit.MONTH, winter.unit)
        assertEquals(listOf(10, 11, 12).map { d(2026, it, 1) }, winter.periods.map { it.start })
        assertEquals(listOf(4_000, 11_000, 2_000), winter.periods.map { it.spent })
        assertEquals(listOf(20_000, 0, 0), winter.periods.map { it.toppedUp })
    }

    @Test fun totalBarsAreMonthsOrSemestersWhenLong() {
        val total = StatsSummary.bars(data.events, StatsRange.total(data, today), today)
        assertEquals(StatsSummary.BarUnit.MONTH, total.unit)
        assertEquals(listOf(3_000, 4_000, 11_000, 2_000), total.periods.map { it.spent })
        // Two years of data: more than 12 months, so one bar per semester.
        val long = StatsData(events = listOf(pay(1_000, d(2024, 11, 4)), pay(2_000, d(2025, 5, 5))) + data.events)
        val bars = StatsSummary.bars(long.events, StatsRange.total(long, today), today)
        assertEquals(StatsSummary.BarUnit.SEMESTER, bars.unit)
        assertEquals(listOf(d(2024, 10, 1), d(2025, 4, 1), d(2025, 10, 1), d(2026, 4, 1), d(2026, 10, 1)), bars.periods.map { it.start })
        assertEquals(listOf(1_000, 2_000, 0, 3_000, 17_000), bars.periods.map { it.spent })
    }

    @Test fun eventsAndBalanceOfTheRange() {
        val nov = StatsRange.month(d(2026, 11, 1))
        assertEquals(listOf(5_000, 6_000), StatsSummary.eventsIn(data.events, nov, today).map { it.amount })
        assertEquals(listOf(12_340), StatsSummary.balance(data.scans, null, StatsRange.month(today)).map { it.balance })
        assertEquals(2, StatsSummary.balance(data.scans, "h", StatsRange.total(data, today)).size)
    }
}
