package dev.piyush.paisa.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HttpsURLConnection

/**
 * Fetches one exchange rate into rupees, for the day a transaction happened.
 *
 * The app's second and last network path, beside UpdateChecker. It runs only for a
 * charge made in another currency - when one is recorded, on app open while one is
 * still unpriced, and in the change-currency dialog - and it sends a currency code
 * and a date: never an amount, an account, a merchant or any part of a message.
 *
 * Frankfurter serves the European Central Bank's daily reference rates, needs no
 * key, and answers for any past date. On a weekend or holiday it answers with the
 * last working day's rate and says which day that was, so the dialog can too.
 */
/**
 * The User-Agent both of the app's network requests send, in place of Android's
 * default. The default reads like "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 7
 * Build/...)" - the phone model and OS version, handed to every server asked.
 * Neither server needs to know either, so neither is told.
 */
const val PAISA_USER_AGENT = "Paisa"

object FxRates {

    private const val BASE = "https://api.frankfurter.dev/v1/"

    /** A rate in rupees per one unit, and the day (yyyy-MM-dd) it was published for. */
    data class RateQuote(val rate: Double, val date: String)

    /** The request for [code] on the day [ts] falls on. A future day asks for the latest. */
    fun url(code: String, ts: Long, now: Long = System.currentTimeMillis(),
            zone: TimeZone = TimeZone.getDefault()): String {
        val f = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).apply { timeZone = zone }
        val day = f.format(Date(ts))
        val path = if (day > f.format(Date(now))) "latest" else day
        return "$BASE$path?base=${code.uppercase(Locale.ENGLISH)}&symbols=INR"
    }

    /** Reads `{"base":"USD","date":"2026-09-18","rates":{"INR":95.88}}`. Null on anything else. */
    fun parse(body: String): RateQuote? = try {
        val json = JSONObject(body)
        val rate = json.getJSONObject("rates").getDouble("INR")
        val date = json.getString("date")
        if (rate > 0 && !rate.isNaN() && !rate.isInfinite()) RateQuote(rate, date) else null
    } catch (e: Exception) {
        null
    }

    /** Null on any failure - offline, timeout, bad answer. The dialog then asks for a rate. */
    suspend fun fetch(code: String, ts: Long): RateQuote? = withContext(Dispatchers.IO) {
        try {
            val connection = (URL(url(code, ts)).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", PAISA_USER_AGENT)
            }
            val body = try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            parse(body)
        } catch (e: Exception) {
            null
        }
    }
}
