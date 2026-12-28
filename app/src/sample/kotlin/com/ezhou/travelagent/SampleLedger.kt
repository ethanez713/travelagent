package com.ezhou.travelagent

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import ledger.BookingStatus
import ledger.ChecklistItem
import ledger.CustomItem
import ledger.EditableField
import ledger.Filing
import ledger.Holiday
import ledger.HolidayDate
import ledger.HolidayDrafts
import ledger.Ledger
import ledger.Mark
import ledger.MessageOrigin
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.PlaceAlias
import ledger.Region
import ledger.Reservation
import ledger.ReservationType
import ledger.ScanNews
import ledger.Settings
import ledger.Trip
import ledger.UnreadMail
import ledger.WallTime

/** Invented trips laid out from [today], with one of everything the app can show. */
object SampleLedger {

    fun full(today: LocalDate): Ledger = Builder(today).full()

    fun withoutTrips(today: LocalDate): Ledger = Builder(today).past()

    private class Builder(private val today: LocalDate) {
        private val trips = mutableListOf<Trip>()
        private val bookings = mutableListOf<Reservation>()
        private var mails = 0

        private val settings = Settings(
            homePlaces = listOf("ORD", "Chicago", "Evanston"),
            regions = listOf(Region("Pacific Northwest", listOf("SEA", "PDX", "PAE")), Region("Bay Area", listOf("SFO", "OAK", "SJC"))),
            placeAliases = listOf(PlaceAlias("Lisboa Oriente", "Lisbon"), PlaceAlias("Porto Campanha", "Porto")),
            exportSheetId = "sample",
            holidays = Holiday.builtIns + Holiday("labor-day", "Labor Day", HolidayDate.NthWeekday(9, 1, 1), on = false),
        )

        fun past(): Ledger {
            pastTrips()
            return Ledger(settings = settings, trips = trips, reservations = bookings, lastScan = ScanNews(scannedAt()))
        }

        fun full(): Ledger {
            underWay()
            savannah()
            northwest()
            iberia()
            minneapolis()
            gulf()
            capes()
            suggestion()
            pastTrips()
            trips += Trip("Canoe weekend", day(63), day(65), destination = "Ely", draft = true)
            val hidden = listOf(
                file(null, flight("UA", "9014", "ORD", "IAH", 12, "06:15", 12, "09:02", "HD21XK"), Filing.NOT_MINE),
                file(null, hotel("Bayou Suites", "Houston", 12, 14, null), Filing.NOT_MINE),
            )
            val skipped = HolidayDrafts.next(settings.holidays.first { it.id == "mid-autumn" }, today)
            val unread = unread()
            return Ledger(
                settings = settings,
                trips = trips,
                reservations = bookings,
                unread = unread,
                ignoredSenders = setOf("deals.example", "miles.example"),
                lastScan = ScanNews(
                    scannedAt(),
                    reservationIds = bookings.filter { it.tripId == null && it !in hidden }.take(2).map { it.reservationId },
                    unreadKeys = unread.filter { it.state == UnreadMail.State.NEW }.take(3).map { it.messageKey },
                ),
                skippedHolidays = setOfNotNull(skipped?.key),
            )
        }

        private fun underWay() {
            val trip = trip("Nashville", CustomItem("n1", "Return the borrowed tent", done = false))
            file(trip, flight("WN", "8187", "ORD", "BNA", -1, "09:10", -1, "10:45", "QK4T2B"))
            file(trip, hotel("Printers Row Inn", "Nashville", -1, 3, "PR-1180"))
            file(trip, car("Avis", "BNA", -1, "11:20", 3, "13:00", "7714-US-2"))
            file(trip, flight("WN", "8263", "BNA", "ORD", 3, "15:30", 3, "17:05", "QK4T2B"))
        }

        private fun savannah() {
            val trip = trip("Savannah")
            file(trip, flight("DL", "8169", "ORD", "SAV", 19, "07:40", 19, "11:20", "M3R7QW"))
            val back = file(trip, flight("DL", "8089", "SAV", "ORD", 22, "09:40", 22, "11:25", "T8LP4N"))
            file(null, hotel("Oglethorpe House", "Savannah", 19, 22, "OH-2207"))
            // The airline moved the flight home and mailed it as a new booking.
            file(null, flight("DL", "8095", "SAV", "ORD", 22, "11:15", 22, "13:00", back.parsed.confirmation))
        }

        private fun northwest() {
            val trip = trip("Northwest", CustomItem("p1", "Print the rail tickets", done = true))
            file(trip, flight("AS", "8021", "ORD", "SEA", 46, "08:00", 46, "10:45", "B5N9XA"))
            file(trip, hotel("Alder Inn", "Seattle", 46, 48, "AI-3391"))
            file(trip, ride(ReservationType.RAIL, "Amtrak", "9507", "Seattle", "Portland", 48, "10:20", "13:50", "7C21D0"))
            file(trip, hotel("Fern Hotel", "Portland", 48, 50, "FH-7702"))
            file(trip, car("Enterprise", "PDX", 48, "14:30", 50, "12:00", "ENT-55102"))
            file(trip, flight("AS", "8044", "PDX", "ORD", 50, "13:35", 50, "19:20", "B5N9XA"))
        }

        private fun iberia() {
            val trip = trip(
                "Iberia",
                CustomItem("i1", "Book Sintra tickets"),
                CustomItem("i2", "Passport valid 6 months", done = true),
            )
            file(trip, flight("TP", "8218", "ORD", "LIS", 75, "17:20", 76, "07:05", "K7Q2ZD"))
            file(trip, hotel("Casa do Miradouro", "Lisbon", 76, 80, "CM-5521", checkIn = "15:00"))
            file(trip, ride(ReservationType.RAIL, "CP", "8125", "Lisboa Oriente", "Porto Campanha", 80, "10:09", "12:55", "9XK4T"))
            val rooms = file(trip, hotel("Ribeira Rooms", "Porto", 80, 84, "RB-40817", checkIn = "14:00", checkOut = "11:00", guests = 2))
            edit(rooms, EditableField.END, "${day(83)}T11:00")
            file(trip, car("Sixt", "OPO", 81, "09:00", 82, "18:00", "SX-90211"))
            file(trip, flight("TP", "8215", "OPO", "ORD", 84, "11:15", 84, "17:40", "K7Q2ZD"))
            file(trip, hotel("Pensao Velha", "Lisbon", 76, 80, "PV-118").copy(bookingStatus = BookingStatus.CANCELLED))
            val old = file(trip, flight("TP", "8201", "ORD", "LIS", 75, "12:05", 76, "01:50", "OLD7PX"))
            bookings[bookings.indexOf(old)] = old.copy(supersededBy = bookings.first { it.tripId == trip.id }.reservationId)
            file(null, visit(ReservationType.DINING, "Taberna do Largo", "Lisbon", 76, "20:30"), Filing.BACKGROUND)
            file(null, visit(ReservationType.EVENT, "Tile Museum", "Lisbon", 78, "11:00"), Filing.BACKGROUND)
            file(null, ride(ReservationType.FERRY, "Tejo Ferries", null, "Lisbon", "Cacilhas", 77, null, null, null))
            file(null, hotel("Hotel Douro", "Porto", 83, 84, "HD-0442"))
        }

        private fun minneapolis() {
            trips += Trip("Minneapolis", day(111), day(119), destination = "Minneapolis")
        }

        /** A name that does not fit, two legs that do not meet, a stay with no end and one still on hold. */
        private fun gulf() {
            val trip = trip("Great Lakes to the Gulf with everyone from the old apartment")
            file(trip, flight("UA", "8650", "ORD", "MSY", 160, "08:30", 160, "11:00", "W2JH6C"))
            file(trip, hotel("Maison Bienville and Garden Courtyard Suites", "New Orleans", 160, 163, "MB-4"))
            file(trip, hotel("Beale Street Lodge", "Memphis", 163, 164, null).copy(end = null, bookingStatus = BookingStatus.HELD))
            file(trip, flight("UA", "8651", "MEM", "ORD", 166, "18:10", 166, "19:55", "W2JH6C"))
        }

        private fun capes() {
            val nights = (251L..255L).map { day(it).toString() }
            trips += Trip(
                "Cape May", day(251), day(258), destination = "Cape May",
                marks = mapOf(
                    ChecklistItem.BEDS to Mark(Mark.Kind.HANDLED, "with family", covers = nights),
                    ChecklistItem.GETTING_AROUND to Mark(Mark.Kind.NOT_NEEDED),
                ),
            )
        }

        private fun suggestion() {
            file(null, flight("AA", "8311", "ORD", "SAN", 130, "09:00", 130, "11:25", "S0LD7R"))
            file(null, hotel("Canal House", "San Diego", 130, 133, "CH-1009"))
            file(null, flight("AA", "8340", "SAN", "ORD", 133, "12:40", 133, "18:35", "S0LD7R"))
        }

        private fun pastTrips() {
            for ((name, code, stay, ago) in listOf(
                Quad("Austin", "AUS", "Pecan Street Hotel", 40L),
                Quad("Montreal", "YUL", "Auberge Plateau", 120L),
                Quad("Santa Fe", "SAF", "Adobe Rooms", 210L),
            )) {
                val trip = trip(name)
                file(trip, flight("UA", "7${ago}", "ORD", code, -ago, "08:00", -ago, "11:00", "P${ago}AA"))
                file(trip, hotel(stay, name, -ago, 4 - ago, "ST-$ago"))
                file(trip, flight("UA", "8${ago}", code, "ORD", 4 - ago, "16:00", 4 - ago, "19:00", "P${ago}AA"))
            }
        }

        private fun unread(): List<UnreadMail> {
            fun mail(subject: String, sender: String?, ago: Long, flagged: Boolean = false, state: UnreadMail.State = UnreadMail.State.NEW) =
                UnreadMail("sample|u${mails++}", subject, sender, received(ago), link("u$mails"), state, flagged)
            return listOf(
                mail("Your cabin reservation", "lakecabins.example", 5, flagged = true),
                mail("Ribeira Rooms: change request", "stays.example", 9),
                mail("Rate your stay", "stays.example", 8),
                mail("Your receipt", "stays.example", 21),
                mail("Things to do in Porto", "airline-news.example", 12),
                mail("Seat sale ends tonight", "airline-news.example", 15),
                mail("Timetable changes this spring", "rail.example", 27),
                mail("(no subject)", null, 30),
                mail("Museum newsletter", "museum.example", 14, state = UnreadMail.State.DISMISSED),
                mail("Parking receipt", "parking.example", 33, state = UnreadMail.State.DISMISSED),
            )
        }

        private data class Quad(val name: String, val code: String, val stay: String, val ago: Long)

        private fun day(offset: Long): LocalDate = today.plusDays(offset)

        private fun scannedAt(): Instant = minOf(Instant.now(), at(today, LocalTime.of(9, 0)))

        private fun at(day: LocalDate, time: LocalTime) = day.atTime(time).atZone(ZoneId.systemDefault()).toInstant()

        private fun received(daysAgo: Long): Instant = at(today.minusDays(daysAgo), LocalTime.of(8, 30))

        private fun link(id: String) = "https://mail.example.com/$id"

        private fun trip(name: String, vararg items: CustomItem) = Trip(name, customItems = items.toList()).also { trips += it }

        private fun file(trip: Trip?, parsed: ParsedReservation, filing: Filing = if (trip == null) Filing.INBOX else Filing.FILED): Reservation {
            val mail = MessageOrigin("traveler@example.com", "m${mails++}", received(60L - mails), parsed.sender)
            return Reservation.of(parsed, mail).copy(tripId = trip?.id, filing = filing).also { bookings += it }
        }

        private fun edit(booking: Reservation, field: EditableField, value: String) {
            bookings[bookings.indexOf(booking)] = booking.copy(edits = booking.edits + (field to value))
        }

        private val ParsedReservation.sender: String
            get() = (provider ?: title).lowercase().filter { it.isLetterOrDigit() } + ".example"

        private fun time(offset: Long, clock: String?): WallTime =
            if (clock == null) WallTime.date(day(offset)) else WallTime.dateTime(day(offset).atTime(LocalTime.parse(clock)))

        private fun flight(
            carrier: String, number: String, from: String, to: String,
            out: Long, leaves: String, back: Long, lands: String, code: String?,
        ) = ParsedReservation(
            type = ReservationType.FLIGHT, bookingStatus = BookingStatus.CONFIRMED, title = "$carrier $number",
            provider = "$carrier Airlines", carrierCode = carrier, serviceNumber = number, confirmation = code,
            start = time(out, leaves), end = time(back, lands), fromName = from, toName = to,
        )

        private fun ride(
            type: ReservationType, provider: String, number: String?, from: String, to: String,
            on: Long, leaves: String?, lands: String?, code: String?,
        ) = ParsedReservation(
            type = type, bookingStatus = BookingStatus.CONFIRMED, title = provider, provider = provider, serviceNumber = number,
            confirmation = code, start = time(on, leaves), end = lands?.let { time(on, it) }, fromName = from, toName = to,
            parseConfidence = if (code == null) ParseConfidence.REVIEW else ParseConfidence.CONFIRMED,
        )

        private fun hotel(
            name: String, city: String, from: Long, to: Long, code: String?,
            checkIn: String? = null, checkOut: String? = null, guests: Int = 0,
        ) = ParsedReservation(
            type = ReservationType.LODGING, bookingStatus = BookingStatus.CONFIRMED, title = name, provider = "Booking.com",
            confirmation = code, start = time(from, checkIn), end = time(to, checkOut), fromName = "$name, $city",
            travelers = List(guests) { listOf("First Traveler", "Second Traveler")[it % 2] },
        )

        private fun car(company: String, at: String, from: Long, out: String, to: Long, back: String, code: String) = ParsedReservation(
            type = ReservationType.CAR, bookingStatus = BookingStatus.CONFIRMED, title = company, provider = company,
            confirmation = code, start = time(from, out), end = time(to, back), fromName = at, toName = at,
        )

        private fun visit(type: ReservationType, name: String, city: String, on: Long, clock: String) = ParsedReservation(
            type = type, bookingStatus = BookingStatus.CONFIRMED, title = name, provider = name,
            start = time(on, clock), fromName = "$name, $city",
        )
    }
}
