package ledger

/** `[a-z0-9_]+`, so `;` and `:` can delimit id lists. */
internal fun slug(text: String) = text.lowercase()
    .map { if (it in 'a'..'z' || it in '0'..'9') it else '_' }
    .joinToString("")
    .replace(Regex("_+"), "_")
    .trim('_')

/**
 * ULIDs. Ten characters of millisecond timestamp then sixteen of randomness, Crockford base32 —
 * so ids sort by creation time and `ORDER BY id` needs no sequence column beside it.
 *
 * An id is minted once and never derived from row content: a content-derived id changes when a
 * flight number is corrected or a parser is fixed, orphaning the row it was identifying — which
 * is the duplicate the key scheme exists to prevent.
 */
object Ulid {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = java.security.SecureRandom()

    fun next(now: java.time.Instant = java.time.Instant.now()): String {
        val characters = CharArray(26)
        var remaining = now.toEpochMilli()
        for (position in 9 downTo 0) {
            characters[position] = ALPHABET[(remaining and 0x1FL).toInt()]
            remaining = remaining ushr 5
        }
        for (position in 10..25) characters[position] = ALPHABET[random.nextInt(ALPHABET.length)]
        return String(characters)
    }

    fun reservationId(now: java.time.Instant = java.time.Instant.now()) = "reservation_" + next(now)

    fun tripId(now: java.time.Instant = java.time.Instant.now()) = "trip_" + next(now)
}
