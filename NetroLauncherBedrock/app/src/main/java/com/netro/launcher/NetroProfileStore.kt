package com.netro.launcher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Persists independent HUD layouts, control mappings and joystick calibration per profile. */
object NetroProfileStore {
    const val KEY_PROFILES = "hud_profiles_v2"
    const val KEY_ACTIVE_PROFILE = "hud_active_profile_v2"
    const val KEY_LAYOUT = "hud_layout_v2"
    const val KEY_JOYSTICK_ENABLED = "joystick_enabled_v2"
    const val KEY_JOYSTICK_POSITION_X = "joystick_position_x"
    const val KEY_JOYSTICK_POSITION_Y = "joystick_position_y"
    const val KEY_JOYSTICK_TARGET_X = "joystick_target_x"
    const val KEY_JOYSTICK_TARGET_Y = "joystick_target_y"

    data class Layout(val id: String, val title: String, val description: String)
    data class Profile(val id: String, val name: String, val layout: String, val active: Boolean)

    val layouts = listOf(
        Layout("classic", "CLASSIC", "12 tombol di kanan bawah, joystick di kiri bawah."),
        Layout("compact", "COMPACT", "Tombol lebih kecil dengan grid 4 × 3."),
        Layout("left_handed", "LEFT-HANDED", "Tombol di kiri dan joystick di kanan."),
        Layout("split", "SPLIT", "Kontrol dibagi ke area atas dan bawah sisi kanan.")
    )

    fun ensureInitialized(prefs: SharedPreferences) {
        val stored = readProfiles(prefs)
        if (stored.isNotEmpty()) {
            if (stored.none { it.first.optString("id") == prefs.getString(KEY_ACTIVE_PROFILE, "") }) {
                prefs.edit().putString(KEY_ACTIVE_PROFILE, stored.first().first.optString("id")).putString(KEY_LAYOUT, stored.first().first.optString("layout", "classic")).apply()
                applySnapshot(prefs, stored.first().second)
            }
            return
        }
        val profile = JSONObject().apply {
            put("id", "default")
            put("name", "Standard")
            put("layout", "classic")
            put("snapshot", captureSnapshot(prefs))
        }
        prefs.edit()
            .putString(KEY_PROFILES, JSONArray().put(profile).toString())
            .putString(KEY_ACTIVE_PROFILE, "default")
            .putString(KEY_LAYOUT, "classic")
            .putBoolean(KEY_JOYSTICK_ENABLED, true)
            .apply()
    }

    fun all(prefs: SharedPreferences): List<Profile> {
        ensureInitialized(prefs)
        val activeId = prefs.getString(KEY_ACTIVE_PROFILE, "default")
        return readProfiles(prefs).map { (profile, _) ->
            Profile(
                profile.optString("id"),
                profile.optString("name", "HUD Profile"),
                profile.optString("layout", "classic"),
                profile.optString("id") == activeId
            )
        }
    }

    fun activeName(prefs: SharedPreferences): String = all(prefs).firstOrNull { it.active }?.name ?: "Standard"

    fun saveCurrent(prefs: SharedPreferences) {
        ensureInitialized(prefs)
        val profiles = readProfiles(prefs)
        val activeId = prefs.getString(KEY_ACTIVE_PROFILE, "default")
        val updated = JSONArray()
        profiles.forEach { (profile, _) ->
            if (profile.optString("id") == activeId) {
                profile.put("layout", prefs.getString(KEY_LAYOUT, "classic") ?: "classic")
                profile.put("snapshot", captureSnapshot(prefs))
            }
            updated.put(profile)
        }
        prefs.edit().putString(KEY_PROFILES, updated.toString()).apply()
    }

    fun create(prefs: SharedPreferences, name: String): Boolean {
        val safeName = name.trim().take(28)
        if (safeName.isBlank()) return false
        ensureInitialized(prefs)
        saveCurrent(prefs)
        val profiles = readProfiles(prefs)
        if (profiles.any { it.first.optString("name").equals(safeName, true) }) return false
        val id = UUID.randomUUID().toString()
        val profile = JSONObject().apply {
            put("id", id)
            put("name", safeName)
            put("layout", prefs.getString(KEY_LAYOUT, "classic") ?: "classic")
            put("snapshot", captureSnapshot(prefs))
        }
        val array = JSONArray()
        profiles.forEach { array.put(it.first) }
        array.put(profile)
        prefs.edit().putString(KEY_PROFILES, array.toString()).putString(KEY_ACTIVE_PROFILE, id).apply()
        return true
    }

    fun activate(prefs: SharedPreferences, id: String): Boolean {
        ensureInitialized(prefs)
        saveCurrent(prefs)
        val selected = readProfiles(prefs).firstOrNull { it.first.optString("id") == id } ?: return false
        val layout = selected.first.optString("layout", "classic")
        prefs.edit().putString(KEY_ACTIVE_PROFILE, id).putString(KEY_LAYOUT, layout).apply()
        applySnapshot(prefs, selected.second)
        return true
    }

    fun rename(prefs: SharedPreferences, id: String, newName: String): Boolean {
        val safeName = newName.trim().take(28)
        if (safeName.isBlank()) return false
        val profiles = readProfiles(prefs)
        if (profiles.any { it.first.optString("id") != id && it.first.optString("name").equals(safeName, true) }) return false
        val array = JSONArray()
        var found = false
        profiles.forEach { (profile, _) ->
            if (profile.optString("id") == id) {
                profile.put("name", safeName)
                found = true
            }
            array.put(profile)
        }
        if (found) prefs.edit().putString(KEY_PROFILES, array.toString()).apply()
        return found
    }

    fun delete(prefs: SharedPreferences, id: String): Boolean {
        val profiles = readProfiles(prefs)
        if (profiles.size <= 1 || profiles.none { it.first.optString("id") == id }) return false
        val wasActive = prefs.getString(KEY_ACTIVE_PROFILE, "default") == id
        val kept = profiles.filterNot { it.first.optString("id") == id }
        val array = JSONArray()
        kept.forEach { array.put(it.first) }
        val editor = prefs.edit().putString(KEY_PROFILES, array.toString())
        if (wasActive) {
            val replacement = kept.first()
            editor.putString(KEY_ACTIVE_PROFILE, replacement.first.optString("id"))
                .putString(KEY_LAYOUT, replacement.first.optString("layout", "classic"))
            applySnapshot(prefs, replacement.second)
        }
        editor.apply()
        return true
    }

    fun setLayout(prefs: SharedPreferences, layout: String): Boolean {
        if (layouts.none { it.id == layout }) return false
        ensureInitialized(prefs)
        // Choosing a preset resets only HUD positions; per-control calibration targets remain intact.
        val editor = prefs.edit().putString(KEY_LAYOUT, layout)
        NetroControls.allItems(prefs).forEach {
            editor.putFloat(NetroControls.positionX(it.id), -1f)
                .putFloat(NetroControls.positionY(it.id), -1f)
        }
        editor.putFloat(KEY_JOYSTICK_POSITION_X, -1f).putFloat(KEY_JOYSTICK_POSITION_Y, -1f)
        editor.apply()
        saveCurrent(prefs)
        return true
    }

    private fun readProfiles(prefs: SharedPreferences): List<Pair<JSONObject, JSONObject>> {
        return try {
            val array = JSONArray(prefs.getString(KEY_PROFILES, "[]") ?: "[]")
            (0 until array.length()).mapNotNull { index ->
                val profile = array.optJSONObject(index) ?: return@mapNotNull null
                profile to (profile.optJSONObject("snapshot") ?: JSONObject())
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun captureSnapshot(prefs: SharedPreferences): JSONObject {
        val snapshot = JSONObject()
        NetroControls.allItems(prefs).forEach { control ->
            snapshot.put(NetroControls.positionX(control.id), prefs.getFloat(NetroControls.positionX(control.id), -1f))
            snapshot.put(NetroControls.positionY(control.id), prefs.getFloat(NetroControls.positionY(control.id), -1f))
            snapshot.put(NetroControls.targetX(control.id), prefs.getFloat(NetroControls.targetX(control.id), -1f))
            snapshot.put(NetroControls.targetY(control.id), prefs.getFloat(NetroControls.targetY(control.id), -1f))
        }
        listOf(KEY_JOYSTICK_POSITION_X, KEY_JOYSTICK_POSITION_Y, KEY_JOYSTICK_TARGET_X, KEY_JOYSTICK_TARGET_Y).forEach { key ->
            snapshot.put(key, prefs.getFloat(key, -1f))
        }
        snapshot.put(KEY_JOYSTICK_ENABLED, prefs.getBoolean(KEY_JOYSTICK_ENABLED, true))
        return snapshot
    }

    private fun applySnapshot(prefs: SharedPreferences, snapshot: JSONObject) {
        val editor = prefs.edit()
        NetroControls.allItems(prefs).forEach { control ->
            listOf(
                NetroControls.positionX(control.id), NetroControls.positionY(control.id),
                NetroControls.targetX(control.id), NetroControls.targetY(control.id)
            ).forEach { key -> editor.putFloat(key, snapshot.optDouble(key, -1.0).toFloat()) }
        }
        listOf(KEY_JOYSTICK_POSITION_X, KEY_JOYSTICK_POSITION_Y, KEY_JOYSTICK_TARGET_X, KEY_JOYSTICK_TARGET_Y).forEach { key ->
            editor.putFloat(key, snapshot.optDouble(key, -1.0).toFloat())
        }
        editor.putBoolean(KEY_JOYSTICK_ENABLED, snapshot.optBoolean(KEY_JOYSTICK_ENABLED, true))
        editor.apply()
    }
}
