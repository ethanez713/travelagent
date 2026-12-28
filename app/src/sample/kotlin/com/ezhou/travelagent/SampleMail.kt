package com.ezhou.travelagent

import extract.MailPage
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import ledger.Ledger
import ledger.MessageOrigin
import ledger.Reservation
import ledger.ReservationType
import ledger.textWithZone

/** Invented confirmations, one for each booking of [SampleLedger] and laid out the way senders lay theirs out. */
object SampleMail {

    suspend fun read(state: String, ledger: Ledger, origin: MessageOrigin): MailReading {
        delay(500)
        val booking = ledger.reservations.firstOrNull { it.origin?.messageId == origin.messageId }
        return when {
            state == "offline" -> MailReading.Unread(MailReading.Why.OFFLINE, "Unable to resolve host")
            state == "expired" -> MailReading.Unread(MailReading.Why.ACCESS_EXPIRED, "Token has been expired or revoked.")
            state == "mail-gone" || booking == null -> MailReading.Unread(MailReading.Why.GONE, "message no longer exists")
            state == "mail-elsewhere" -> MailReading.Unread(MailReading.Why.OTHER_ACCOUNT, "it is in other@example.com")
            state == "mail-failed" -> MailReading.Unread(MailReading.Why.OTHER, "Gmail answered 503: backend error")
            booking.parsed.type == ReservationType.DINING -> MailReading.Read(plain(booking, origin))
            else -> MailReading.Read(MailPage.parse(message(booking, origin).toByteArray()))
        }
    }

    private fun plain(booking: Reservation, origin: MessageOrigin) = MailPage.parse(
        "From: tables@${origin.senderDomain}\r\nSubject: Your table\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n${booking.parsed.title}\r\n${booking.on()}\r\n\r\nChange it at https://tables.example/change.\r\n"
            .toByteArray(),
    )

    private fun message(booking: Reservation, origin: MessageOrigin): String {
        val rows = with(booking.parsed) {
            listOfNotNull(
                "From" to booking.on(),
                end?.let { "Until" to it.textWithZone(LocalDate.now(ZoneId.systemDefault())) },
                fromName?.let { "Where" to listOfNotNull(it, toName).joinToString(" to ") },
                "Price" to "€312.00, taxes included",
                "Cancellation" to "Free until three days before, then the first night",
                "Travelers" to "2 adults",
            )
        }.joinToString("") { (label, value) ->
            """<tr><td width="112" style="padding:6px 0;border-top:1px solid #dde3e8;color:#66727d">$label</td><td style="padding:6px 0;border-top:1px solid #dde3e8">$value</td></tr>"""
        }
        return """
            From: bookings@${origin.senderDomain}
            Subject: Your booking is confirmed: ${booking.parsed.title}
            MIME-Version: 1.0
            Content-Type: text/html; charset=utf-8

            <html><body style="margin:0"><table width="640" cellspacing="0" cellpadding="0" style="font-family:Arial,sans-serif;font-size:14px">
            <tr><td colspan="2" style="background:#234b63;color:#ffffff;padding:12px 14px;font-size:16px"><b>${origin.senderDomain}</b></td></tr>
            <tr><td colspan="2" style="padding:12px 0"><h2 style="margin:0 0 8px;font-size:18px">Your booking is confirmed</h2>
            <p style="margin:0">Booking <b>${booking.parsed.confirmation ?: "pending"}</b>. Payment is taken on the day.</p></td></tr>
            <tr><td width="112"><img src="https://raw.githubusercontent.com/ethanez713/travelagent/master/docs/screenshots/trip.png" alt="Photo" width="92" height="64"></td><td>Rua do Exemplo 14<br><a href="tel:+3515550142">+351 555 0142</a></td></tr>
            $rows
            <tr><td colspan="2" style="padding:12px 0"><a href="https://stays.example/manage">Manage this booking</a>
            <p>The door code is sent the day before.</p></td></tr></table>
            <img src="https://pictures.example/open.gif" width="1" height="1"></body></html>
        """.trimIndent().replace("\n", "\r\n")
    }

    private fun Reservation.on() = parsed.start?.textWithZone(LocalDate.now(ZoneId.systemDefault())).orEmpty()
}
