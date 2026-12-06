package com.stmac.planeradar

import android.graphics.Color
import android.text.format.DateFormat
import com.stmac.radarui.Blip
import com.stmac.radarui.BlipKind
import com.stmac.radarui.Fetch
import com.stmac.radarui.Geo
import com.stmac.radarui.Place
import com.stmac.radarui.RadarActivity
import com.stmac.radarui.RadarScene
import com.stmac.radarui.TextFile
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.withContext

class MainActivity : RadarActivity() {
    override val screenTitle = "飞机雷达"
    override val legend = "小飞机沿航迹指向 · 空中为绿色，地面为浅色"

    private val client = AdsbClient()
    private var job: Job? = null
    private var last: List<Aircraft> = emptyList()
    private var usingFallback = false

    override fun onPlaceSelected(place: Place) {
        if (sameFix(place) && job?.isActive == true) return
        last = loadSnapshot()
        if (last.isEmpty()) {
            showEmpty("正在向 adsb.fi 询问这片天空")
            showStatus("正在获取飞机…", false)
        } else {
            bind(place, last, stale = true, note = "正在刷新")
        }
        job?.cancel()
        job = lifecycleScope.launch {
            while (isActive) {
                val wait = coolDownRemaining()
                if (wait > 0) delay(wait)
                if (!isActive) return@launch
                val fetched = withContext(Dispatchers.IO) { client.fetch(place.latitude, place.longitude) }
                when (fetched) {
                    is Fetch.Ok -> {
                        usingFallback = fetched.source != "adsb.fi"
                        last = fetched.value
                        saveSnapshot(last)
                        bind(place, last, stale = false, note = null, source = fetched.source, at = fetched.atMillis)
                        delay(if (usingFallback) FALLBACK_MS else PRIMARY_MS)
                    }
                    is Fetch.Cooling -> {
                        bind(place, last, stale = true, note = "数据源要求稍后再问")
                        delay(fetched.waitMs)
                    }
                    is Fetch.Failed -> {
                        usingFallback = true
                        bind(place, last, stale = true, note = "暂时连不上，仍显示上次收到的飞机")
                        delay(FALLBACK_MS)
                    }
                }
            }
        }
    }

    private fun bind(
        place: Place,
        aircraft: List<Aircraft>,
        stale: Boolean,
        note: String?,
        source: String = if (usingFallback) "adsb.lol" else "adsb.fi",
        at: Long = System.currentTimeMillis(),
    ) {
        val sorted = aircraft.sortedBy {
            Geo.distanceMeters(place.latitude, place.longitude, it.latitude, it.longitude)
        }
        val blips = sorted.map {
            Blip(
                latitude = it.latitude,
                longitude = it.longitude,
                heading = it.trackDeg,
                kind = BlipKind.Plane,
                color = Color.parseColor(if (it.onGround) "#E6E2D6" else "#B6FF4A"),
                caption = it.callsign,
            )
        }
        showScene(RadarScene(place.latitude, place.longitude, 277_800.0, blips))
        showEmpty(if (sorted.isEmpty()) "这个范围里现在没有收到飞机" else null)
        val status = "$source · ${sorted.size} 架 · ${DateFormat.format("HH:mm", at)}"
        showStatus(if (note.isNullOrBlank()) status else "$status · $note", stale || note != null)
        showList(renderList(place, sorted))
        setCredits("飞机 $source · https://adsb.fi/  · 地名 Nominatim · © OpenStreetMap contributors")
    }

    private fun renderList(place: Place, aircraft: List<Aircraft>): String {
        if (aircraft.isEmpty()) return "附近暂时没有飞机。"
        val shown = aircraft.take(80)
        val lines = shown.joinToString("\n") { craft ->
            val meters = Geo.distanceMeters(place.latitude, place.longitude, craft.latitude, craft.longitude)
            val alt = when {
                craft.onGround -> "地面"
                craft.altitudeFeet == null -> "高度未知"
                craft.altitudeFeet >= 18_000 -> "FL${craft.altitudeFeet / 100}"
                else -> "${craft.altitudeFeet} ft"
            }
            val track = craft.trackDeg?.let { String.format(Locale.US, "%03.0f°", it) } ?: "—"
            val type = craft.typeCode.ifBlank { "—" }
            val registration = if (craft.registration.isBlank()) "" else "  ${craft.registration}"
            "${craft.callsign}  $type$registration  ${Geo.formatDistance(meters)}  $alt  $track"
        }
        val extra = aircraft.size - shown.size
        return if (extra > 0) "$lines\n还有 $extra 架较远的没有列在这里。" else lines
    }

    private fun coolDownRemaining(): Long {
        val interval = if (usingFallback) FALLBACK_MS else PRIMARY_MS
        val fetchedAt = getSharedPreferences("feed", MODE_PRIVATE).getLong("fetched_at", 0L)
        return (interval - (System.currentTimeMillis() - fetchedAt)).coerceAtLeast(0L)
    }

    private fun loadSnapshot(): List<Aircraft> {
        val text = TextFile.read(snapshotFile()) ?: return emptyList()
        return try {
            AdsbJson.parse(text)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveSnapshot(aircraft: List<Aircraft>) {
        val body = buildString {
            append("{\"ac\":[")
            aircraft.forEachIndexed { index, craft ->
                if (index > 0) append(',')
                append("{\"hex\":").append(json(craft.hex))
                append(",\"flight\":").append(json(craft.callsign))
                append(",\"r\":").append(json(craft.registration))
                append(",\"t\":").append(json(craft.typeCode))
                append(",\"lat\":").append(craft.latitude)
                append(",\"lon\":").append(craft.longitude)
                if (craft.onGround) append(",\"alt_baro\":\"ground\"")
                else if (craft.altitudeFeet != null) append(",\"alt_baro\":").append(craft.altitudeFeet)
                if (craft.trackDeg != null) append(",\"track\":").append(craft.trackDeg)
                if (craft.groundSpeedKt != null) append(",\"gs\":").append(craft.groundSpeedKt)
                append('}')
            }
            append("]}")
        }
        TextFile.write(snapshotFile(), body)
        getSharedPreferences("feed", MODE_PRIVATE).edit().putLong("fetched_at", System.currentTimeMillis()).apply()
    }

    private fun snapshotFile() = File(filesDir, "last-adsb.json")

    private fun json(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }

    companion object {
        private const val PRIMARY_MS = 30_000L
        private const val FALLBACK_MS = 180_000L
    }
}
