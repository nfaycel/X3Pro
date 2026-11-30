package app.x3pro.radio

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A country in the Radio-Browser catalogue. [code] is ISO 3166-1 alpha-2. */
data class RadioCountry(val name: String, val code: String, val stationCount: Int) {
    /** Flag image for the list logo (free, no key). */
    val flagUrl get() = "https://flagcdn.com/w160/${code.lowercase()}.png"
}

/** A playable radio station. [url] is the resolved stream URL. */
data class RadioStation(
    val name: String,
    val url: String,
    val favicon: String,
    val codec: String,
    val bitrate: Int,
)

/**
 * Client for the community Radio-Browser API (https://api.radio-browser.info),
 * which is free and needs no key. The API is mirrored across several servers;
 * we try them in turn so one being down doesn't break radio. Only read
 * endpoints are used -- the country list and a country's stations.
 */
object RadioApi {
    private val SERVERS = listOf(
        "https://de2.api.radio-browser.info",
        "https://de1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
    )
    private const val UA = "X3Pro/1.0"

    private fun get(path: String): String {
        var last: Exception? = null
        for (base in SERVERS) {
            try {
                val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 12000
                    setRequestProperty("User-Agent", UA)
                    setRequestProperty("Accept", "application/json")
                }
                conn.inputStream.use { return it.readBytes().toString(Charsets.UTF_8) }
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("no radio-browser server reachable")
    }

    /** All countries that have stations, A->Z by name. */
    fun countries(): List<RadioCountry> {
        val arr = JSONArray(get("/json/countries?hidebroken=true"))
        val out = ArrayList<RadioCountry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.optString("name").trim()
            val code = o.optString("iso_3166_1").trim()
            val count = o.optInt("stationcount")
            if (name.isNotEmpty() && code.length == 2 && count > 0) {
                out.add(RadioCountry(name, code.uppercase(), count))
            }
        }
        return out.sortedBy { it.name.lowercase() }
    }

    /** Stations in [countryCode] (ISO alpha-2), most-played first, de-duplicated by name. */
    fun stations(countryCode: String): List<RadioStation> {
        val arr = JSONArray(
            get("/json/stations/bycountrycodeexact/${countryCode.uppercase()}?hidebroken=true&order=clickcount&reverse=true&limit=500"),
        )
        val out = ArrayList<RadioStation>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.optString("name").trim()
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
            if (name.isEmpty() || url.isEmpty()) continue
            if (!seen.add(name.lowercase())) continue
            out.add(RadioStation(name, url, o.optString("favicon").trim(), o.optString("codec").trim(), o.optInt("bitrate")))
        }
        return out
    }
}

/** In-memory catalogue cache so re-opening the radio screen is instant. */
object RadioCache {
    @Volatile var countries: List<RadioCountry>? = null
    val stationsByCountry = HashMap<String, List<RadioStation>>()
}
