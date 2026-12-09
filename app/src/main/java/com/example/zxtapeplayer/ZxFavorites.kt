package com.example.zxtapeplayer

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject

class ZxFavorites(context: Context) {
    private val prefs = context.getSharedPreferences("zx_favorites", Context.MODE_PRIVATE)
    var games by mutableStateOf(read())
        private set
    fun contains(id: String) = games.any { it.id == id }
    fun toggle(game: ZxGame) {
        games = (if (contains(game.id)) games.filterNot { it.id == game.id } else games + game).sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
        val array = JSONArray()
        games.forEach { g ->
            val o = JSONObject().put("id", g.id).put("title", g.title).put("year", g.year).put("machine", g.machine).put("publisher", g.publisher).put("authors", g.authors).put("genre", g.genre).put("running", g.runningScreen).put("distributionDenied", g.distributionDenied)
            val tapes = JSONArray()
            g.tapes.forEach { t -> tapes.put(JSONObject().put("path", t.path).put("size", t.size).put("release", t.release).put("comments", t.comments)) }
            array.put(o.put("tapes", tapes))
        }
        prefs.edit().putString("games", array.toString()).putInt("schema_version", 2).apply()
    }
    private fun read(): List<ZxGame> = runCatching {
        val a = JSONArray(prefs.getString("games", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i -> runCatching {
            val o = a.getJSONObject(i)
            fun str(k: String) = o.optString(k).takeIf { !o.isNull(k) && it.isNotBlank() }
            val ts = o.optJSONArray("tapes") ?: JSONArray()
            val tapes = (0 until ts.length()).mapNotNull { j -> runCatching { val t = ts.getJSONObject(j); ZxTape(t.getString("path"), t.optLong("size", -1), t.optInt("release"), t.optString("comments").takeIf { !t.isNull("comments") }) }.getOrNull()?.takeIf { TzxDownloader.isAllowedPath(it.path) } }
            ZxGame(o.getString("id"), o.getString("title"), o.optInt("year", -1).takeIf { it > 0 }, str("machine"), if (o.optBoolean("distributionDenied")) emptyList() else tapes, str("publisher"), str("authors"), str("genre"), str("running"), o.optBoolean("distributionDenied"))
        }.getOrNull()?.takeIf { it.id.isNotBlank() && it.title.isNotBlank() } }.distinctBy { it.id }.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
    }.getOrDefault(emptyList())
}
