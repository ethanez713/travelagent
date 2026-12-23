import net.iakovlev.timeshape.TimeZoneEngine
import java.io.File
import java.util.Locale
import java.util.zip.GZIPOutputStream

/**
 * OurAirports (public domain) carries lat/lon and IATA but no timezone; timeshape carries the
 * boundary polygons and is 23 MB. Resolving here means the polygons never ship.
 */
fun main(args: Array<String>) {
    val source = File(args[0])
    val target = File(args[1])
    val engine = TimeZoneEngine.initialize()

    var resolved = 0
    var unresolved = 0
    val rows = StringBuilder("iata,name,city,country,lat,lon,timezone\n")

    source.readLines().drop(1).forEach { line ->
        val f = splitCsv(line)
        if (f.size < 14) return@forEach
        val iata = f[13].trim()
        if (iata.length != 3) return@forEach
        val lat = f[4].toDoubleOrNull() ?: return@forEach
        val lon = f[5].toDoubleOrNull() ?: return@forEach
        val zone = engine.query(lat, lon).orElse(null)
        if (zone == null) { unresolved++; return@forEach }
        resolved++
        rows.append(listOf(iata, f[3], f[10], f[8], trim(lat), trim(lon), zone.id)
            .joinToString(",") { escape(it) }).append('\n')
    }

    GZIPOutputStream(target.outputStream()).use { it.write(rows.toString().toByteArray()) }
    println("resolved=$resolved unresolved=$unresolved bytes=${target.length()}")
}

private fun trim(value: Double) = String.format(Locale.ROOT, "%.4f", value).trimEnd('0').trimEnd('.')

private fun escape(value: String) =
    if (value.any { it == ',' || it == '"' || it == '\n' }) "\"" + value.replace("\"", "\"\"") + "\""
    else value

private fun splitCsv(line: String): List<String> {
    val fields = mutableListOf<String>()
    val current = StringBuilder()
    var quoted = false
    var index = 0
    while (index < line.length) {
        val c = line[index]
        when {
            quoted && c == '"' && index + 1 < line.length && line[index + 1] == '"' -> { current.append('"'); index++ }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> { fields += current.toString(); current.clear() }
            else -> current.append(c)
        }
        index++
    }
    fields += current.toString()
    return fields
}
