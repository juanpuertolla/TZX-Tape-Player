package com.example.zxtapeplayer

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** A named snapshot of both EQ profiles and the EQ switch, independent of the built-in presets. */
internal data class DspSavedProfile(
    val general: DspProfile,
    val special: DspProfile,
    val enabled: Boolean
)

internal object DspSavedProfiles {
    private const val KEY = "named_profiles_v1"

    fun validName(name: String): Boolean =
        name.isNotBlank() && name.length <= 64 && name.none { Character.isISOControl(it) }

    fun read(prefs: SharedPreferences): Map<String, DspSavedProfile> {
        val raw = runCatching { prefs.getString(KEY, null) }.getOrNull() ?: return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val profiles = linkedMapOf<String, DspSavedProfile>()
        val names = json.keys()
        while (names.hasNext()) {
            val name = names.next()
            // A damaged record must not prevent other profiles from being loaded.
            if (!validName(name)) continue
            val profile = runCatching {
                val entry = json.getJSONObject(name)
                DspSavedProfile(
                    general = decode(entry.getJSONObject("general")),
                    special = decode(entry.getJSONObject("special")),
                    enabled = entry.getBoolean("enabled")
                )
            }.getOrNull() ?: continue
            profiles[name] = profile
        }
        return profiles
    }

    fun write(editor: SharedPreferences.Editor, profiles: Map<String, DspSavedProfile>): SharedPreferences.Editor {
        val json = JSONObject()
        for ((name, profile) in profiles) {
            json.put(name, JSONObject()
                .put("general", encode(profile.general))
                .put("special", encode(profile.special))
                .put("enabled", profile.enabled))
        }
        return editor.putString(KEY, json.toString())
    }

    private fun encode(profile: DspProfile): JSONObject {
        val bands = JSONArray()
        profile.bands.forEach { bands.put(it) }
        return JSONObject()
            .put("preamp", profile.preamp)
            .put("bands", bands)
            .put("q", profile.q)
            .put("limiter", profile.limiter)
            .put("silence", profile.silence)
    }

    private fun decode(json: JSONObject): DspProfile {
        val array = json.getJSONArray("bands")
        require(array.length() == AudioDsp.frequencies.size)
        val bands = List(array.length()) { array.getInt(it) }
        val preamp = json.getInt("preamp")
        val q = json.getDouble("q")
        require(preamp in -12..12 && bands.all { it in -12..12 } && q in 0.5..5.0)
        return DspProfile(
            mode = "Custom",
            preamp = preamp,
            bands = bands,
            q = q,
            limiter = json.getBoolean("limiter"),
            silence = json.getBoolean("silence")
        )
    }
}
