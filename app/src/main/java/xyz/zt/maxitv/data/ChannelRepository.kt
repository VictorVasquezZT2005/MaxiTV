package xyz.zt.maxitv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.zt.maxitv.model.Channel
import java.net.HttpURLConnection
import java.net.URL

// Equivalente al valor por defecto de tu main.brs
private const val DEFAULT_FEED_URL =
    "https://raw.githubusercontent.com/VictorVasquezZT2005/IPTV/refs/heads/main/index.m3u"

suspend fun loadChannels(
    feedUrl: String? = null
): List<Channel> = withContext(Dispatchers.IO) {
    val url = feedUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_FEED_URL

    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10000
    conn.readTimeout = 10000

    val raw = conn.inputStream.bufferedReader().use { it.readText() }
    parseM3U(raw)
}

private fun parseM3U(raw: String): List<Channel> {
    val lines = raw
        .replace("\r", "")
        .split("\n")

    val result = mutableListOf<Channel>()
    var tempTitle = ""

    for (line in lines) {
        val ln = line.trim()
        if (ln.startsWith("#EXTINF")) {
            val parts = ln.split(",")
            if (parts.size > 1) {
                tempTitle = parts.last().trim()
            }
        } else if (ln.startsWith("http")) {
            val title = if (tempTitle.isBlank()) {
                "Canal ${result.size + 1}"
            } else tempTitle
            result += Channel(title = title, url = ln)
            tempTitle = ""
        }
    }
    return result
}
