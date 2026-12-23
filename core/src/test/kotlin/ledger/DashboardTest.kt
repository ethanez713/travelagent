package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashboardTest {
    @Test
    fun `upcoming past inbox and a rebooking then replace`() {
        val today = LocalDate.parse("2026-11-01")
        val upcoming = trip(name = "Portland", start = "2026-11-10", end = "2026-11-20")
        val past = trip(name = "October", start = "2026-10-01", end = "2026-10-05")
        val going = reservation(
            flight(number = "200", departure = "2026-11-10T08:00", confirmation = "UP1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "up",
            "2026-08-01T00:00:00Z",
        ).copy(tripId = upcoming.id, filing = Filing.FILED)
        val older = reservation(
            flight(number = "100", departure = "2026-11-12T09:00", confirmation = "CHG1",
                from = "Portland (PDX)", to = "Denver (DEN)"),
            "old",
            "2026-09-01T00:00:00Z",
        ).copy(tripId = upcoming.id, filing = Filing.FILED)
        val newer = reservation(
            flight(number = "100", departure = "2026-11-13T09:00", confirmation = "CHG1",
                from = "Portland (PDX)", to = "Denver (DEN)"),
            "new",
            "2026-09-15T00:00:00Z",
        ).copy(tripId = upcoming.id, filing = Filing.FILED)
        val inbox = reservation(
            flight(number = "300", departure = "2026-11-15T08:00", confirmation = "IN1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "in",
            "2026-08-02T00:00:00Z",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(upcoming, past),
            reservations = listOf(going, older, newer, inbox),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertEquals(1, dashboard.upcoming.size)
        assertEquals(upcoming.id, dashboard.upcoming.single().trip.id)
        assertEquals(ChecklistItem.GETTING_BACK, dashboard.upcoming.single().checklist.items.first { it.state == ItemResult.State.MISSING }.item)
        assertEquals(1, dashboard.past.size)
        assertEquals(past.id, dashboard.past.single().trip.id)
        val file = dashboard.inbox.filterIsInstance<InboxItem.File>().single()
        assertEquals(inbox.reservationId, file.reservation.reservationId)
        assertEquals(upcoming.id, file.proposed?.id)
        assertFalse(file.proposed!!.suggested)
        assertFalse(file.proposed!!.draft)
        assertEquals(listOf(inbox.reservationId), dashboard.upcoming.single().pending.map { it.reservationId })
        assertTrue(dashboard.toSort.all { it is InboxItem.Change })
        val change = dashboard.inbox.filterIsInstance<InboxItem.Change>().single()
        assertEquals(older.reservationId, change.older.reservationId)
        assertEquals(newer.reservationId, change.newer.reservationId)

        val replaced = Dashboard.of(
            Actions.replace(ledger, older.reservationId, newer.reservationId),
            today,
            PlaceDirectory.airports,
        )
        assertTrue(replaced.inbox.none { it is InboxItem.Change })
        val evidence = (replaced.upcoming + replaced.past).flatMap { view -> view.checklist.items.flatMap { it.evidence } }
        assertTrue(evidence.none { it.reservationId == older.reservationId })
    }

    @Test
    fun `a one way trip is past from its flight date when it has no end`() {
        val today = LocalDate.parse("2026-09-30")
        val march = trip(name = "March", start = null, end = null)
        val november = trip(name = "November", start = null, end = null)
        val oldFlight = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Denver (DEN)",
                departure = "2026-03-05T08:00", number = "1", confirmation = "OLD"),
            "old",
        ).copy(tripId = march.id, filing = Filing.FILED)
        val laterFlight = reservation(
            flight(from = "Chicago O'Hare (ORD)", to = "Portland (PDX)",
                departure = "2026-11-21T08:00", number = "2", confirmation = "LATER"),
            "later",
        ).copy(tripId = november.id, filing = Filing.FILED)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(march, november),
            reservations = listOf(oldFlight, laterFlight),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertEquals(listOf(march.id), dashboard.past.map { it.trip.id })
        assertEquals(listOf(november.id), dashboard.upcoming.map { it.trip.id })
    }

    @Test
    fun `a booking proposed for a past trip, or for none, is left to sort`() {
        val today = LocalDate.parse("2026-09-28")
        val august = trip(name = "August", start = null, end = null)
        val out = reservation(
            flight(number = "1", departure = "2026-08-23T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        ).copy(tripId = august.id, filing = Filing.FILED)
        val back = reservation(
            flight(number = "2", departure = "2026-09-28T18:00", confirmation = "BACK",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "back",
        )
        val undated = reservation(
            flight(number = "3", confirmation = "UNDATED", from = "Verona", to = "Trieste").copy(start = null),
            "undated",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(august),
            reservations = listOf(out, back, undated),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.upcoming.isEmpty())
        val sorted = dashboard.toSort.filterIsInstance<InboxItem.File>()
        assertEquals(setOf(back.reservationId, undated.reservationId), sorted.map { it.reservation.reservationId }.toSet())
        assertEquals(august.id, sorted.single { it.reservation.reservationId == back.reservationId }.proposed?.id)
        assertEquals(listOf(back.reservationId), dashboard.past.single().pending.map { it.reservationId })
    }

    @Test
    fun `a finished booking is not surfaced, but one ending today or with no date is`() {
        val today = LocalDate.parse("2026-10-02")
        fun inbox(number: String, departure: String) = reservation(
            flight(number = number, departure = departure, confirmation = "C$number",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "m$number",
        )
        val yesterday = inbox("1", "2026-08-01T18:00")
        val ending = inbox("2", "2026-10-02T18:00")
        val undated = reservation(
            flight(number = "3", confirmation = "C3", from = "Verona", to = "Trieste").copy(start = null),
            "m3",
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            reservations = listOf(yesterday, ending, undated),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        val sorted = dashboard.toSort.filterIsInstance<InboxItem.File>().map { it.reservation.reservationId }.toSet()
        val suggested = dashboard.upcoming.flatMap { it.pending }.map { it.reservationId }.toSet()
        assertFalse(yesterday.reservationId in sorted + suggested)
        assertTrue(ending.reservationId in suggested)
        assertTrue(undated.reservationId in sorted)
    }

    @Test
    fun `a suggestion made only of finished bookings is shown nowhere`() {
        val today = LocalDate.parse("2026-10-02")
        val out = reservation(
            flight(number = "1", departure = "2026-09-10T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        )
        val back = reservation(
            flight(number = "2", departure = "2026-09-14T08:00", confirmation = "BACK",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "back",
        )
        val ledger = Ledger(settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()), reservations = listOf(out, back))

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.upcoming.isEmpty())
        assertTrue(dashboard.past.isEmpty())
        assertTrue(dashboard.toSort.isEmpty())
    }

    @Test
    fun `a change between two bookings that are both over is not left to sort`() {
        val today = LocalDate.parse("2026-10-02")
        fun filed(departure: String, message: String, received: String) = reservation(
            flight(number = "100", departure = departure, confirmation = "CHG1",
                from = "Portland (PDX)", to = "Denver (DEN)"),
            message,
            received,
        )
        val older = filed("2026-10-01T09:00", "old", "2026-08-01T00:00:00Z")
        val newer = filed("2026-10-01T10:00", "new", "2026-09-01T00:00:00Z")
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            reservations = listOf(older, newer),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.toSort.none { it is InboxItem.Change })
    }

    @Test
    fun `a suggested trip's members are its pending bookings and are not left to sort`() {
        val today = LocalDate.parse("2026-10-02")
        val out = reservation(
            flight(number = "1", departure = "2026-11-21T08:00", confirmation = "OUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "out",
        )
        val ledger = Ledger(settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()), reservations = listOf(out))

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        val suggested = dashboard.upcoming.single()
        assertTrue(suggested.suggested)
        assertEquals(listOf(out.reservationId), suggested.pending.map { it.reservationId })
        assertTrue(dashboard.toSort.isEmpty())
    }

    @Test
    fun `unread mail is new, from a sender not ignored, newest first`() {
        fun mail(key: String, sender: String, at: String, state: UnreadMail.State = UnreadMail.State.NEW) =
            UnreadMail(key, "subject $key", sender, java.time.Instant.parse(at), "link", state)
        val ledger = Actions.ignoreSender(
            Ledger(unread = listOf(
                mail("a", "airline.example", "2026-09-01T00:00:00Z"),
                mail("b", "Noise.example", "2026-09-02T00:00:00Z"),
                mail("c", "airline.example", "2026-09-03T00:00:00Z"),
                mail("d", "airline.example", "2026-09-04T00:00:00Z", UnreadMail.State.DISMISSED),
                mail("e", "notification.capitalone.com", "2026-09-05T00:00:00Z"),
            )),
            "noise.example",
        )

        val dashboard = Dashboard.of(ledger, LocalDate.parse("2026-10-02"), PlaceDirectory.airports)

        assertEquals(listOf("c", "a"), dashboard.unread.map { it.messageKey })
        assertEquals(2, dashboard.unreadCount)
    }

    @Test
    fun `flagged mail is listed first and is not hidden by an ignored or non-travel sender`() {
        fun mail(key: String, sender: String, at: String, flagged: Boolean = false, state: UnreadMail.State = UnreadMail.State.NEW) =
            UnreadMail(key, "subject $key", sender, java.time.Instant.parse(at), "link", state, flagged)
        val ledger = Actions.ignoreSender(
            Ledger(unread = listOf(
                mail("plain-new", "airline.example", "2026-09-03T00:00:00Z"),
                mail("plain-old", "airline.example", "2026-09-01T00:00:00Z"),
                mail("flagged-old", "noise.example", "2026-08-01T00:00:00Z", flagged = true),
                mail("flagged-card", "notification.capitalone.com", "2026-08-02T00:00:00Z", flagged = true),
                mail("card", "notification.capitalone.com", "2026-09-05T00:00:00Z"),
                mail("dismissed", "airline.example", "2026-09-06T00:00:00Z", flagged = true, state = UnreadMail.State.DISMISSED),
            )),
            "noise.example",
        )

        val dashboard = Dashboard.of(ledger, LocalDate.parse("2026-10-02"), PlaceDirectory.airports)

        assertEquals(
            listOf("flagged-card", "flagged-old", "plain-new", "plain-old"),
            dashboard.unread.map { it.messageKey },
        )
    }

    @Test
    fun `a missing bed carries the nights it leaves uncovered`() {
        val planned = trip(name = "Portland", start = "2026-11-10", end = "2026-11-13")
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(holidays = emptyList()), trips = listOf(planned)),
            LocalDate.parse("2026-10-02"),
            PlaceDirectory.airports,
        )
        val beds = dashboard.upcoming.single().checklist.items.single { it.item == ChecklistItem.BEDS }
        assertEquals(listOf("2026-11-10", "2026-11-11", "2026-11-12").map(LocalDate::parse), beds.nights)
    }

    @Test
    fun `a loose booking is not suggested, and one already over still waits to be sorted`() {
        val today = LocalDate.parse("2026-10-02")
        val future = reservation(
            flight(number = "1", departure = "2026-11-21T08:00", confirmation = "FUT",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "future",
        ).copy(loose = true)
        val over = reservation(
            flight(number = "2", departure = "2026-09-01T08:00", confirmation = "OLD",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "over",
        ).copy(loose = true)
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()), reservations = listOf(future, over)),
            today,
            PlaceDirectory.airports,
        )

        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val sorted = dashboard.toSort.filterIsInstance<InboxItem.File>()
        assertEquals(setOf(future.reservationId, over.reservationId), sorted.map { it.reservation.reservationId }.toSet())
        assertTrue(sorted.all { it.proposed == null })
    }

    @Test
    fun `a loose booking is still proposed to an existing trip`() {
        val today = LocalDate.parse("2026-10-02")
        val planned = trip(name = "Portland", start = "2026-11-10", end = "2026-11-20")
        val row = reservation(
            flight(number = "200", departure = "2026-11-10T08:00", confirmation = "UP1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "up",
        ).copy(loose = true)
        val dashboard = Dashboard.of(
            Ledger(
                settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
                trips = listOf(planned),
                reservations = listOf(row),
            ),
            today,
            PlaceDirectory.airports,
        )

        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val file = dashboard.inbox.filterIsInstance<InboxItem.File>().single()
        assertEquals(planned.id, file.proposed?.id)
        assertFalse(file.proposed!!.suggested)
        assertEquals(listOf(row.reservationId), dashboard.upcoming.single().pending.map { it.reservationId })
    }

    @Test
    fun `a car rental on its own is left to sort with no proposed trip`() {
        val today = LocalDate.parse("2026-10-02")
        val rental = reservation(car(), "car")
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()), reservations = listOf(rental)),
            today,
            PlaceDirectory.airports,
        )

        assertTrue((dashboard.upcoming + dashboard.past).none { it.suggested })
        val file = dashboard.toSort.filterIsInstance<InboxItem.File>().single()
        assertEquals(rental.reservationId, file.reservation.reservationId)
        assertNull(file.proposed)
    }

    @Test
    fun `news from the last scan says where each new booking stands, and clearing it empties the list`() {
        val today = LocalDate.parse("2026-11-01")
        val at = Instant.parse("2026-11-01T06:00:00Z")
        val planned = trip(name = "Portland", start = "2026-11-10", end = "2026-11-20")
        val filed = reservation(
            flight(number = "200", departure = "2026-11-10T08:00", confirmation = "UP1",
                from = "Chicago O'Hare (ORD)", to = "Portland (PDX)"),
            "filed",
        ).copy(tripId = planned.id, filing = Filing.FILED)
        val proposed = reservation(
            flight(number = "300", departure = "2026-11-20T08:00", confirmation = "IN1",
                from = "Portland (PDX)", to = "Chicago O'Hare (ORD)"),
            "proposed",
        )
        val unplaced = reservation(flight(number = "9", confirmation = "NOPE").copy(start = null), "undated")
        val dinner = reservation(
            ParsedReservation(
                ReservationType.DINING, BookingStatus.CONFIRMED, "Al Forno",
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-12T19:30")),
            ),
            "dinner",
        ).copy(filing = Filing.BACKGROUND)
        val rows = listOf(filed, proposed, unplaced, dinner)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()),
            trips = listOf(planned),
            reservations = rows,
            unread = listOf(UnreadMail("a@example.com|m9", "Trip", "hotel.example", at, "https://example.com")),
            lastScan = ScanNews(at, rows.map { it.reservationId } + "gone", listOf("a@example.com|m9")),
        )

        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertEquals(
            listOf("on trip Portland", "waiting to be added to trip Portland", "to sort", "during trip Portland"),
            dashboard.news.map { it.where },
        )
        assertEquals(listOf("a@example.com|m9"), dashboard.newsUnread)

        val cleared = Actions.clearScanNews(ledger)
        assertEquals(ScanNews(at), cleared.lastScan)
        assertTrue(Dashboard.of(cleared, today, PlaceDirectory.airports).news.isEmpty())
    }

    @Test
    fun `each enabled holiday's next occurrence is a draft trip`() {
        val dashboard = Dashboard.of(Ledger(), LocalDate.parse("2026-11-02"), PlaceDirectory.airports)

        assertEquals(
            listOf("thanksgiving:2026", "christmas:2026", "lunar-new-year:2027", "mid-autumn:2027"),
            dashboard.upcoming.map { it.trip.holiday },
        )
        assertTrue(dashboard.past.isEmpty())
        assertEquals(
            listOf(
                "Thanksgiving" to ("2026-11-21" to "2026-11-29"),
                "Christmas" to ("2026-12-19" to "2026-12-27"),
                "Lunar New Year" to ("2027-01-30" to "2027-02-07"),
                "Mid-Autumn Festival" to ("2027-09-11" to "2027-09-19"),
            ),
            dashboard.upcoming.map { view ->
                view.trip.name to (view.start.toString() to view.end.toString())
            },
        )
        assertEquals(
            listOf(
                "trip_thanksgiving_2026",
                "trip_christmas_2026",
                "trip_lunar_new_year_2027",
                "trip_mid_autumn_2027",
            ),
            dashboard.upcoming.map { it.trip.id },
        )
        assertTrue(dashboard.upcoming.all { it.draft && !it.suggested && it.members.isEmpty() && it.trip.destination == null })
    }

    @Test
    fun `a draft sorts among the other trips by its start`() {
        val between = trip(name = "Early December", start = "2026-12-01", end = "2026-12-04")
        val names = Dashboard.of(Ledger(trips = listOf(between)), LocalDate.parse("2026-11-02"), PlaceDirectory.airports)
            .upcoming.map { it.trip.name }

        assertEquals(
            listOf("Thanksgiving", "Early December", "Christmas", "Lunar New Year", "Mid-Autumn Festival"),
            names,
        )
    }

    @Test
    fun `a holiday that is off has no draft`() {
        val holidays = Holiday.builtIns.map { if (it.id == "thanksgiving") it.copy(on = false) else it }
        val dashboard = Dashboard.of(
            Actions.setHolidays(Ledger(), holidays),
            LocalDate.parse("2026-11-02"),
            PlaceDirectory.airports,
        )

        assertEquals(
            listOf("christmas:2026", "lunar-new-year:2027", "mid-autumn:2027"),
            dashboard.upcoming.map { it.trip.holiday },
        )
    }

    @Test
    fun `a draft uses the holiday destination`() {
        val holidays = Holiday.builtIns.map {
            if (it.id == "thanksgiving") it.copy(destination = "Seattle") else it.copy(on = false)
        }
        val draft = Dashboard.of(
            Ledger(settings = Settings(holidays = holidays)),
            LocalDate.parse("2026-11-02"),
            PlaceDirectory.airports,
        ).upcoming.single()

        assertEquals("Seattle", draft.trip.destination)
        assertEquals("Thanksgiving", draft.trip.name)
        assertTrue(draft.draft)
    }

    @Test
    fun `a stored draft shows as one, replaces the holiday draft it covers, and is not exported`() {
        val manual = trip(name = "Maybe Lisbon", start = "2026-11-21", end = "2026-11-29").copy(draft = true)
        val ledger = Ledger(trips = listOf(manual))
        val today = LocalDate.parse("2026-11-02")
        val dashboard = Dashboard.of(ledger, today, PlaceDirectory.airports)

        assertTrue(dashboard.upcoming.single { it.trip.id == manual.id }.draft)
        assertTrue(dashboard.upcoming.none { it.trip.holiday == "thanksgiving:2026" })
        assertTrue("Maybe Lisbon" !in SheetPages.of(ledger, today, PlaceDirectory.airports).toString())
    }

    @Test
    fun `a skipped holiday has no draft until it is restored`() {
        val today = LocalDate.parse("2026-11-02")
        val skipped = Actions.skipHoliday(Ledger(), "christmas:2026")
        assertEquals(
            listOf("thanksgiving:2026", "lunar-new-year:2027", "mid-autumn:2027"),
            Dashboard.of(skipped, today, PlaceDirectory.airports).upcoming.map { it.trip.holiday },
        )

        val restored = Actions.restoreHoliday(skipped, "christmas:2026")
        assertTrue(restored.skippedHolidays.isEmpty())
        assertEquals(
            listOf("thanksgiving:2026", "christmas:2026", "lunar-new-year:2027", "mid-autumn:2027"),
            Dashboard.of(restored, today, PlaceDirectory.airports).upcoming.map { it.trip.holiday },
        )
    }

    @Test
    fun `a trip that carries a holiday key has no draft even when its dates have moved`() {
        val planned = trip(name = "Somewhere warm", start = "2027-03-01", end = "2027-03-06")
            .copy(holiday = "christmas:2026")
        val dashboard = Dashboard.of(Ledger(trips = listOf(planned)), LocalDate.parse("2026-11-02"), PlaceDirectory.airports)

        assertTrue(dashboard.upcoming.none { it.draft && it.trip.holiday == "christmas:2026" })
        val stored = dashboard.upcoming.single { it.trip.id == planned.id }
        assertFalse(stored.draft)
        assertEquals("christmas:2026", stored.trip.holiday)
    }

    @Test
    fun `a real trip suppresses a draft only when its span contains the holiday date`() {
        val today = LocalDate.parse("2026-11-02")
        fun keys(vararg trips: Trip) = Dashboard.of(Ledger(trips = trips.toList()), today, PlaceDirectory.airports)
            .upcoming.mapNotNull { it.trip.holiday }

        val covering = trip(name = "Family", start = "2026-11-24", end = "2026-11-28")
        assertFalse("thanksgiving:2026" in keys(covering))

        val missesTheDate = trip(name = "Early", start = "2026-11-21", end = "2026-11-25")
        assertTrue("thanksgiving:2026" in keys(missesTheDate))

        val thatDay = trip(name = "Thursday", start = "2026-11-26", end = null)
        assertFalse("thanksgiving:2026" in keys(thatDay))

        val anotherDay = trip(name = "Saturday", start = "2026-11-21", end = null)
        assertTrue("thanksgiving:2026" in keys(anotherDay))

        val noStart = trip(name = "Someday", start = null, end = "2026-11-26")
        assertTrue("thanksgiving:2026" in keys(noStart))
    }

    @Test
    fun `a flight over Thanksgiving is proposed to the draft and not suggested`() {
        val row = reservation(
            flight(number = "100", departure = "2026-11-26T08:00", confirmation = "TG",
                from = "Chicago O'Hare (ORD)", to = "Seattle (SEA)"),
            "tg",
        )
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago")), reservations = listOf(row)),
            LocalDate.parse("2026-11-02"),
            PlaceDirectory.airports,
        )

        val thanksgiving = dashboard.upcoming.single { it.trip.holiday == "thanksgiving:2026" }
        assertTrue(thanksgiving.draft)
        assertEquals(listOf(row.reservationId), thanksgiving.pending.map { it.reservationId })
        assertTrue(dashboard.upcoming.none { it.suggested })
        val file = dashboard.inbox.filterIsInstance<InboxItem.File>().single()
        assertTrue(file.proposed!!.draft)
        assertFalse(file.proposed!!.suggested)
        assertEquals(thanksgiving.trip.id, file.proposed?.id)
    }

    @Test
    fun `a trip a week before a holiday is its own suggestion, not the draft's booking`() {
        val row = reservation(
            flight(number = "101", departure = "2026-11-14T08:00", confirmation = "EARLY",
                from = "Chicago O'Hare (ORD)", to = "Seattle (SEA)"),
            "early",
        )
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago")), reservations = listOf(row)),
            LocalDate.parse("2026-11-02"),
            PlaceDirectory.airports,
        )

        assertTrue(dashboard.upcoming.single { it.trip.holiday == "thanksgiving:2026" }.pending.isEmpty())
        val file = dashboard.inbox.filterIsInstance<InboxItem.File>().single()
        assertFalse(file.proposed!!.draft)
        assertTrue(file.proposed!!.suggested)
    }

    @Test
    fun `a date you typed onto an undated booking puts it in a suggested trip`() {
        val undated = reservation(
            flight(number = "3", confirmation = "U", from = "Chicago O'Hare (ORD)", to = "Lisbon (LIS)").copy(start = null),
            "undated",
        ).copy(edits = mapOf(EditableField.START to "2026-12-01T09:00"))
        val dashboard = Dashboard.of(
            Ledger(settings = Settings(homePlaces = listOf("Chicago"), holidays = emptyList()), reservations = listOf(undated)),
            LocalDate.parse("2026-11-01"),
            PlaceDirectory.airports,
        )

        assertEquals("Lisbon", dashboard.upcoming.single { it.suggested }.title)
    }

    @Test
    fun `a corrected reference no longer reads as a change to another booking`() {
        val was = reservation(flight(number = "1", departure = "2026-12-01T09:00"), "m1")
        val now = reservation(flight(number = "2", departure = "2026-12-01T12:00"), "m2")
        fun changes(vararg rows: Reservation) = Dashboard.of(
            Ledger(reservations = rows.toList()), LocalDate.parse("2026-11-01"), PlaceDirectory.airports,
        ).inbox.count { it is InboxItem.Change }

        assertEquals(1, changes(was, now))
        assertEquals(0, changes(was, now.copy(edits = mapOf(EditableField.CONFIRMATION to "OTHER1"))))
    }

    @Test
    fun `mail you have dealt with stops being news`() {
        fun mail(id: String, state: UnreadMail.State) = UnreadMail(
            "a@example.com|$id", "Trip", "hotel.example", Instant.parse("2026-10-01T00:00:00Z"), "https://example.com", state,
        )
        val ledger = Ledger(
            unread = listOf(mail("m1", UnreadMail.State.NEW), mail("m2", UnreadMail.State.DISMISSED)),
            lastScan = ScanNews(Instant.parse("2026-10-01T00:00:00Z"), unreadKeys = listOf("a@example.com|m1", "a@example.com|m2")),
        )
        val dashboard = Dashboard.of(ledger, LocalDate.parse("2026-10-02"), PlaceDirectory.airports)
        assertEquals(listOf("a@example.com|m1"), dashboard.newsUnread)
    }
}
