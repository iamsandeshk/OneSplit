package com.onesplit.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onesplit.app.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class MoneyTest {
    @Test fun parsesWhatPeopleType() {
        assertEquals(123450L, Money.parse("1,234.50", "INR"))
        assertEquals(50L, Money.parse(".5", "INR"))
        assertEquals(1200L, Money.parse("12.", "INR"))
        assertEquals(1235L, Money.parse("12.345", "INR"))
        assertEquals(12L, Money.parse("12", "JPY"))
        assertEquals(12345L, Money.parse("12.345", "KWD"))
        for (bad in listOf("", ".", "-5", "1.2.3", "abc", "9".repeat(30))) assertNull(bad, Money.parse(bad, "INR"))
    }

    @Test fun formatsRupeesInLakhs() {
        assertEquals("₹1,00,000", Money.format(1_00_000_00, "INR"))
        assertEquals("₹10.50", Money.format(1050, "INR"))
        assertEquals("-₹10", Money.format(-1000, "INR"))
    }

    @Test fun plainTextParsesBackToTheSameAmount() {
        for (currency in listOf("INR", "JPY", "KWD")) for (amount in listOf(0L, 1, 10, 99, 100, 101, 12340, 100000)) {
            assertEquals("$amount $currency", amount, Money.parse(Money.plain(amount, currency), currency))
        }
    }

    @Test fun allocationAlwaysAddsUpAndIsWithinOneUnit() {
        val random = Random(1)
        repeat(2000) {
            val total = random.nextLong(0, 1_000_000)
            val weights = List(random.nextInt(1, 12)) { random.nextLong(0, 500) }
            if (weights.sum() == 0L) return@repeat
            val parts = Money.allocate(total, weights)
            assertEquals(total, parts.sum())
            parts.forEachIndexed { i, part -> assertTrue(kotlin.math.abs(part - total.toDouble() * weights[i] / weights.sum()) < 1.0) }
        }
        assertEquals(listOf(34L, 33L, 33L), Money.allocate(100, listOf(1, 1, 1)))
    }
}

class SplitTest {
    private val people = listOf(1L, 2L, 3L)

    @Test fun equal() = assertEquals(
        mapOf(1L to 3334L, 2L to 3333L, 3L to 3333L), SplitCalculator.split(SplitMode.EQUAL, 10000, people).owed,
    )

    @Test fun aShareCanBeGivenToSomeoneElse() {
        val result = SplitCalculator.split(SplitMode.EQUAL, 10000, people, charges = Charges(tax = Adjustment(true, 500)), gives = mapOf(3L to 2L))
        assertEquals(mapOf(1L to 3500L, 2L to 7000L, 3L to 0L), result.owed)
        assertEquals(mapOf(1L to 3500L, 2L to 3500L, 3L to 3500L), result.own)
        // To someone who was not part of it, and from two people at once.
        val outside = SplitCalculator.split(SplitMode.EXACT, 10000, people, mapOf(1L to 5000, 2L to 3000, 3L to 2000), gives = mapOf(1L to 9L, 3L to 9L))
        assertEquals(mapOf(1L to 0L, 2L to 3000L, 3L to 0L, 9L to 7000L), outside.owed)
    }

    @Test fun givenGoesToExactlyOnePerson() {
        val charges = Charges(tip = Adjustment(true, 1000))
        assertEquals(mapOf(2L to 11000L), SplitCalculator.split(SplitMode.GIVEN, 10000, listOf(2L), charges = charges).owed)
        for (wrong in listOf(emptyList(), people)) assertEquals(SplitError.NOT_ONE_PERSON, SplitCalculator.split(SplitMode.GIVEN, 10000, wrong).error)
    }

    @Test fun exactMustAddUp() {
        assertEquals(mapOf(1L to 5000L, 2L to 3000L, 3L to 2000L), SplitCalculator.split(SplitMode.EXACT, 10000, people, mapOf(1L to 5000, 2L to 3000, 3L to 2000)).owed)
        val short = SplitCalculator.split(SplitMode.EXACT, 10000, people, mapOf(1L to 5000, 2L to 3000))
        assertEquals(SplitError.EXACT_MISMATCH, short.error)
        assertEquals(2000L, short.remaining)
        assertEquals(-1000L, SplitCalculator.split(SplitMode.EXACT, 10000, people, mapOf(1L to 11000)).remaining)
    }

    @Test fun percentMustReachAHundred() {
        assertEquals(mapOf(1L to 5000L, 2L to 2500L, 3L to 2500L), SplitCalculator.split(SplitMode.PERCENT, 10000, people, mapOf(1L to 5000, 2L to 2500, 3L to 2500)).owed)
        assertEquals(1000L, SplitCalculator.split(SplitMode.PERCENT, 10000, people, mapOf(1L to 9000)).remaining)
    }

    @Test fun shares() {
        assertEquals(mapOf(1L to 5000L, 2L to 2500L, 3L to 2500L), SplitCalculator.split(SplitMode.SHARES, 10000, people, mapOf(1L to 200, 2L to 100, 3L to 100)).owed)
        assertEquals(SplitError.NO_SHARES, SplitCalculator.split(SplitMode.SHARES, 10000, people).error)
    }

    @Test fun discountTaxAndServiceFollowWhatEachPersonAte() {
        // 1 had 600, 2 had 300, both shared 100. 10% off, 10% service, 5% GST on both, tip 5%.
        val items = listOf(BillItem("Steak", 1, 60000, setOf(1)), BillItem("Beer", 2, 15000, setOf(2)), BillItem("Fries", 1, 10000, setOf(1, 2)))
        val charges = Charges(Adjustment(true, 1000), Adjustment(true, 1000), Adjustment(true, 500), Adjustment(true, 500))
        val result = SplitCalculator.split(SplitMode.ITEMS, 0, listOf(1, 2), items = items, charges = charges)
        assertEquals(BillTotals(100000, 10000, 9000, 4950, 4500), result.totals)
        assertEquals(108450L, result.totals.total)
        assertEquals(mapOf(1L to 65000L, 2L to 35000L), result.base)
        assertEquals(mapOf(1L to 70493L, 2L to 37957L), result.owed)
    }

    @Test fun discountIsCappedAtTheBill() {
        assertEquals(0L, SplitCalculator.totals(5000, Charges(discount = Adjustment(false, 9000))).total)
    }

    @Test fun incompleteItemisedBills() {
        assertEquals(SplitError.NO_ITEMS, SplitCalculator.split(SplitMode.ITEMS, 0, people).error)
        assertEquals(SplitError.ITEM_UNASSIGNED, SplitCalculator.split(SplitMode.ITEMS, 0, people, items = listOf(BillItem("A", 1, 100, setOf(9)))).error)
        assertEquals(SplitError.NO_AMOUNT, SplitCalculator.split(SplitMode.EQUAL, 0, people).error)
        assertEquals(SplitError.NO_PEOPLE, SplitCalculator.split(SplitMode.EQUAL, 100, emptyList()).error)
    }
}

class BalancesTest {
    @Test fun simplifyingSettlesEveryoneInFewerPayments() {
        // 1 paid for 2, 2 paid for 3: 3 should pay 1 directly.
        val entries = listOf(LedgerEntry(mapOf(1L to 100L), mapOf(2L to 100L)), LedgerEntry(mapOf(2L to 100L), mapOf(3L to 100L)))
        assertEquals(listOf(Transfer(3, 1, 100)), Balances.simplify(Balances.net(entries)))
        assertEquals(setOf(Transfer(2, 1, 100), Transfer(3, 2, 100)), Balances.direct(entries).toSet())
    }

    @Test fun bothMethodsAlwaysLeaveEveryoneEven() {
        val random = Random(2)
        repeat(300) {
            val people = (1L..random.nextLong(2, 9)).toList()
            val entries = List(random.nextInt(1, 15)) {
                val total = random.nextLong(1, 100_000)
                LedgerEntry(mapOf(people.random(random) to total), people.zip(Money.allocate(total, people.map { random.nextLong(1, 5) })).toMap())
            }
            val net = Balances.net(entries)
            assertEquals(0L, net.values.sum())
            for (transfers in listOf(Balances.simplify(net), Balances.direct(entries))) {
                val after = Balances.net(entries + transfers.map { LedgerEntry.settlement(it.from, it.to, it.amount) })
                assertTrue(after.values.all { it == 0L })
                assertTrue(transfers.all { it.amount > 0 && it.from != it.to })
            }
            assertTrue(Balances.simplify(net).size <= maxOf(0, net.values.count { it != 0L } - 1))
        }
    }
}

class RecurrenceTest {
    @Test fun monthEndDoesNotDrift() {
        val start = LocalDate.of(2026, 1, 31)
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"), (0..3).map { Recurrence.occurrence(start, Frequency.MONTHLY, 1, it).toString() })
        assertEquals("2028-02-29", Recurrence.occurrence(LocalDate.of(2024, 2, 29), Frequency.YEARLY, 1, 4).toString())
        assertEquals("2026-02-14", Recurrence.occurrence(start, Frequency.WEEKLY, 2, 1).toString())
    }
}

class UpiTest {
    @Test fun link() {
        assertEquals("upi://pay?pa=asha@okaxis&pn=Asha%20Rao&am=1200.05&cu=INR&tn=Goa%20%26%20back", Upi.link("asha@okaxis", "Asha Rao", 120005, "Goa & back"))
        assertThrows(IllegalArgumentException::class.java) { Upi.link("nope", "x", 1, "") }
    }

    @Test fun ids() {
        assertTrue(Upi.isValidId("98765.43210@ybl"))
        for (bad in listOf("", "a@b", "asha", "asha@ok axis", "asha@ok&am=1", "a?b@bank")) assertFalse(bad, Upi.isValidId(bad))
    }
}

class CsvTest {
    @Test fun quotesAndDefusesFormulas() {
        assertEquals("\"a,\"\"b\"\"\",'=1+1,-5,,'-cmd\r\n", Csv.row("a,\"b\"", "=1+1", "-5", null, "-cmd"))
    }
}

class StatisticsTest {
    @Test fun months() {
        val spending = listOf(LocalDate.of(2026, 1, 5) to 10L, LocalDate.of(2026, 1, 31) to 5L, LocalDate.of(2025, 11, 1) to 7L, LocalDate.of(2025, 1, 1) to 99L)
        assertEquals(listOf(7L, 0L, 15L), Statistics.byMonth(spending, YearMonth.of(2026, 1), 3).map { it.second })
        assertEquals(listOf("b" to 5L, "a" to 3L), Statistics.ranked(listOf("a" to 1L, "b" to 5L, "a" to 2L, "c" to 0L)))
    }
}

class ReceiptParserTest {
    @Test fun indianRestaurantBill() {
        val r = ReceiptParser.parse(
            """
            HOTEL SARAVANA BHAVAN
            12 Residency Road, Bengaluru 560025
            GSTIN: 29ABCDE1234F1Z5
            Bill No: 4521   Date: 14/11/2026
            Item Qty Rate Amount
            Masala Dosa 2 120.00 240.00
            Filter Coffee 3 40.00 120.00
            Paneer Butter Masala 1 260.00 260.00
            Sub Total 620.00
            Discount 10% 62.00
            Service Charge 5% 27.90
            CGST @2.5% 14.65
            SGST @2.5% 14.65
            Round Off 0.20
            Grand Total 615.00
            Thank you visit again
            """.trimIndent().lines()
        )
        assertEquals("HOTEL SARAVANA BHAVAN", r.merchant)
        assertEquals(LocalDate.of(2026, 11, 14), r.date)
        assertEquals(listOf(ReceiptItem("Masala Dosa", 2, 12000), ReceiptItem("Filter Coffee", 3, 4000), ReceiptItem("Paneer Butter Masala", 1, 26000)), r.items)
        assertEquals(listOf(6200L, 2790L, 2930L, 0L), listOf(r.discount, r.service, r.tax, r.tip))
        assertEquals(61500L, r.total)
    }

    @Test fun columnsReadAsSeparateBlocksAreJoined() {
        fun word(text: String, x: Int, y: Int) = OcrWord(text, x, y, x + 100, y + 20)
        assertEquals(listOf("Tea 20.00", "Samosa 30.00"), ReceiptParser.rows(listOf(word("Tea", 0, 0), word("Samosa", 0, 40), word("20.00", 300, 3), word("30.00", 300, 44))))
    }

    @Test fun nonsenseFindsNothing() {
        val r = ReceiptParser.parse(listOf("", "hello", "???"))
        assertTrue(r.items.isEmpty())
        assertNull(r.total)
    }
}
