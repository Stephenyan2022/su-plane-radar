package com.stmac.planeradar

import com.stmac.radarui.Fetch
import com.stmac.radarui.HttpText
import com.stmac.radarui.RetryAfter
import com.stmac.radarui.arr
import com.stmac.radarui.dbl
import com.stmac.radarui.str
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

data class Aircraft(
    val hex: String,
    val callsign: String,
    val registration: String,
    val typeCode: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeFeet: Int?,
    val onGround: Boolean,
    val trackDeg: Float?,
    val groundSpeedKt: Double?,
)

object AdsbEndpoints {
    const val DIST_NM = 150

    fun primary(lat: Double, lon: Double, distNm: Int = DIST_NM): String =
        "https://opendata.adsb.fi/api/v3/lat/${fmt(lat)}/lon/${fmt(lon)}/dist/$distNm"

    fun fallback(lat: Double, lon: Double, distNm: Int = DIST_NM): String =
        "https://api.adsb.lol/v2/lat/${fmt(lat)}/lon/${fmt(lon)}/dist/$distNm"

    private fun fmt(value: Double): String = String.format(Locale.US, "%.5f", value)
}

object AdsbJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): List<Aircraft> {
        val root = json.parseToJsonElement(body).jsonObject
        val array = root.arr("ac") ?: return emptyList()
        val aircraft = ArrayList<Aircraft>()
        for (element in array) {
            val obj = element.jsonObject
            val lat = obj.dbl("lat") ?: continue
            val lon = obj.dbl("lon") ?: continue
            val alt = obj["alt_baro"]
            val onGround = alt is JsonPrimitive && alt.isString &&
                alt.contentOrNull.equals("ground", ignoreCase = true)
            val altitude = obj.dbl("alt_baro")?.toInt()
            val hex = obj.str("hex").orEmpty()
            val flight = obj.str("flight").orEmpty().trim().ifBlank { hex }
            val registration = obj.str("r").orEmpty().trim()
            val type = obj.str("t").orEmpty().trim()
            val track = obj.dbl("track")?.toFloat()
            aircraft.add(
                Aircraft(
                    hex = hex,
                    callsign = flight,
                    registration = registration,
                    typeCode = type,
                    latitude = lat,
                    longitude = lon,
                    altitudeFeet = altitude,
                    onGround = onGround,
                    trackDeg = track,
                    groundSpeedKt = obj.dbl("gs"),
                ),
            )
        }
        return aircraft
    }
}

class AdsbClient {
    fun fetch(lat: Double, lon: Double, distNm: Int = AdsbEndpoints.DIST_NM): Fetch<List<Aircraft>> {
        val primary = once(AdsbEndpoints.primary(lat, lon, distNm), "adsb.fi")
        if (primary is Fetch.Ok) return primary
        val fallback = once(AdsbEndpoints.fallback(lat, lon, distNm), "adsb.lol")
        if (fallback is Fetch.Ok) return fallback
        if (primary is Fetch.Cooling && fallback is Fetch.Cooling) {
            return Fetch.Cooling(maxOf(primary.waitMs, fallback.waitMs))
        }
        if (primary is Fetch.Cooling) return primary
        return fallback
    }

    private fun once(url: String, source: String): Fetch<List<Aircraft>> {
        return try {
            val result = HttpText.get(url, 20_000)
            when (result.code) {
                200 -> Fetch.Ok(AdsbJson.parse(result.body), source, System.currentTimeMillis())
                429 -> Fetch.Cooling(RetryAfter.millis(result.retryAfter))
                else -> Fetch.Failed("$source ${result.code}")
            }
        } catch (error: Exception) {
            Fetch.Failed(error.message ?: source)
        }
    }
}
