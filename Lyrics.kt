package com.example.lyricaod

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Fetches time-synced lyrics (LRC) from LRCLIB and parses them. */
object Lyrics {
    private val ts = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\]")
    private val brackets = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
    private val tail = Regex("(?i)\\s*[-–|]\\s*(topic|official.*|lyrics?.*|remaster.*|audio.*|video.*)$")
    private val feat = Regex("(?i)\\s+(feat|ft)\\.?\\s.*$")

    private fun clean(s: String) = s.replace(brackets, "").replace(feat, "").replace(tail, "").trim()

    private fun firstArtist(s: String) =
        s.replace(" - Topic", "")
            .split(",", "&", ";", " x ", " feat", " ft.", ignoreCase = true)
            .first().trim()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun http(u: String): String? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "LyricAod/1.0 (personal use)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: Exception) {
        null
    }

    fun fetch(title: String, artist: String, durMs: Long): List<Pair<Long, String>>? {
        val t = clean(title)
        val a = firstArtist(artist)
        val queries = listOf(
            "track_name=${enc(t)}&artist_name=${enc(a)}",
            "q=${enc("$t $a")}",
            "q=${enc(t)}"
        )
        for (q in queries) {
            val body = http("https://lrclib.net/api/search?$q") ?: continue
            val arr = try { JSONArray(body) } catch (e: Exception) { continue }
            var best: String? = null
            var bestDiff = Double.MAX_VALUE
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val s = o.optString("syncedLyrics", "")
                if (s.isBlank() || s == "null") continue
                val diff = if (durMs > 0) Math.abs(o.optDouble("duration", 0.0) - durMs / 1000.0) else 0.0
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = s
                }
            }
            if (best != null && (durMs <= 0 || bestDiff <= 12.0)) {
                val parsed = parse(best)
                if (parsed.isNotEmpty()) return parsed
            }
        }
        return null
    }

    fun parse(lrc: String): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        for (line in lrc.lines()) {
            val ms = ts.findAll(line).toList()
            if (ms.isEmpty()) continue
            val text = line.substring(ms.last().range.last + 1).trim()
            for (m in ms) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val f = m.groupValues[3]
                val frac = if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong()
                out.add(Pair(min * 60000 + sec * 1000 + frac, text))
            }
        }
        out.sortBy { it.first }
        return out
    }
}
