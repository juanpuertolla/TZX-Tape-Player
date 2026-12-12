package com.example.zxtapeplayer

import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.Locale

data class ZxTape(val path: String, val size: Long, val release: Int, val comments: String?)
data class ZxGame(val id: String, val title: String, val year: Int?, val machine: String?, val tapes: List<ZxTape>, val publisher: String?, val authors: String?, val genre: String?, val runningScreen: String?, val distributionDenied: Boolean = false) {
    val canLoad: Boolean get() = !distributionDenied && tapes.isNotEmpty()
}
data class ZxPage(val games: List<ZxGame>, val total: Int, val rawCount: Int)

object ZxInfoClient {
    private const val BASE = "https://api.zxinfo.dk/v5/"
    private const val PAGE_SIZE = 50
    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    // Blocking network operation: call only from a worker thread.
    fun byLetter(letter: Char, request: ZxRequest, onProgress: (Int, Int) -> Unit = { _, _ -> }): List<ZxGame> {
        val upper = letter.uppercaseChar()
        require(upper in 'A'..'Z' || upper == '#')
        val segment = if (upper == '#') "%23" else upper.toString()
        return listing("entries/byletter/$segment", request, onProgress)
    }

    fun search(query: String, request: ZxRequest): List<ZxGame> = listing("search/titles/" + java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20"), request)

    fun byCredit(name: String, author: Boolean, request: ZxRequest): List<ZxGame> {
        val endpoint = if (author) "entries/byauthor/" else "entries/bypublisher/"
        val encoded = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return listing(endpoint + encoded, request, creditName = name, creditAuthor = author)
    }

    fun currentTape(game: ZxGame, tape: ZxTape, request: ZxRequest): ZxTape {
        // Use the already supported search response format; match the exact entry ID.
        val current = search(game.title, request).firstOrNull { it.id == game.id }
            ?: throw IOException("Game is no longer available in ZXInfo")
        if (current.distributionDenied) throw IOException("Distribution denied")
        return current.tapes.firstOrNull { it.path == tape.path }
            ?: throw IOException("Tape is no longer available. Open the game again from ZX Library.")
    }

    private fun listing(endpoint: String, request: ZxRequest, onProgress: (Int, Int) -> Unit = { _, _ -> }, creditName: String? = null, creditAuthor: Boolean = false): List<ZxGame> {
        val games = linkedMapOf<String, ZxGame>()
        var page = 0
        var scanned = 0
        do {
            request.check()
            val result = parsePage(get("$endpoint?contenttype=SOFTWARE&machinetype=ZXSPECTRUM&genretype=GAMES&sort=title_asc&mode=full&size=$PAGE_SIZE&offset=$page", request), creditName, creditAuthor)
            result.games.forEach { games[it.id] = it }
            scanned += result.rawCount
            onProgress(scanned, result.total)
            if (scanned >= result.total) break
            if (result.rawCount == 0) throw IOException("Incomplete ZXInfo listing")
            page++
            if (page >= 500) throw IOException("ZXInfo pagination limit reached")
        } while (true)
        request.check()
        return games.values.toList()
    }

    internal fun parsePage(json: String, creditName: String? = null, creditAuthor: Boolean = false): ZxPage {
        val hits = JSONObject(json).getJSONObject("hits")
        val entries = hits.getJSONArray("hits")
        val games = entries.objects().mapNotNull { hit ->
            val source = hit.getJSONObject("_source")
            if (creditName != null) {
                val credits = if (creditAuthor) source.optJSONArray("authors").objects()
                    else source.optJSONArray("publishers").objects() + source.optJSONArray("releases").objects().flatMap { it.optJSONArray("publishers").objects() }
                if (credits.none { it.optString("name").equals(creditName, true) || (creditAuthor && it.optString("groupName").equals(creditName, true)) }) return@mapNotNull null
            }
            val availability = source.optString("availability")
            val denied = availability.equals("Distribution denied", true)
            if ((!availability.equals("Available", true) && !denied) || source.optInt("xrated", -1) != 0) return@mapNotNull null
            val tapes = if (denied) emptyList() else source.optJSONArray("releases").objects().flatMap { release ->
                release.optJSONArray("files").objects().mapNotNull { file ->
                    val path = file.optString("path")
                    if (!TzxDownloader.isAllowedPath(path)) null
                    else ZxTape(path, file.optLong("size", -1), release.optInt("releaseSeq"), file.stringOrNull("comments"))
                }
            }.distinctBy { it.path }
            fun imagePath(items: List<JSONObject>, type: String, key: String): String? = items.filter { it.optString("type") == type }.mapNotNull { it.stringOrNull(key) }.firstOrNull { it.startsWith("/") && !it.startsWith("//") && !it.contains("/denied/", true) && it.substringAfterLast('.').lowercase(Locale.ROOT) in listOf("png", "gif", "jpg", "jpeg", "webp") }
            val screens = source.optJSONArray("screens").objects()
            ZxGame(hit.getString("_id"), source.getString("title"), source.optInt("originalYearOfRelease", -1).takeIf { it > 0 }, source.stringOrNull("machineType"), tapes, source.optJSONArray("publishers").objects().mapNotNull { it.stringOrNull("name") }.distinct().joinToString(" / ").takeIf { it.isNotBlank() }, source.optJSONArray("authors").objects().mapNotNull { it.stringOrNull("name") }.distinct().joinToString(" / ").takeIf { it.isNotBlank() }, source.stringOrNull("genre"), imagePath(screens, "Running screen", "url"), denied)
        }
        return ZxPage(games, hits.getJSONObject("total").getInt("value"), entries.length())
    }

    private fun get(path: String, request: ZxRequest): String {
        val connection = URL(BASE + path).openConnection() as HttpsURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", "ZX-Spectrum-Tape-Player/1.4.0")
        connection.setRequestProperty("Accept", "application/json")
        try {
            request.attach(connection)
            if (connection.responseCode != 200) throw IOException("ZXInfo HTTP ${connection.responseCode}")
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    request.check()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > 32 * 1024 * 1024) throw IOException("ZXInfo response too large")
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }
        } finally { request.detach(); connection.disconnect() }
    }
}
