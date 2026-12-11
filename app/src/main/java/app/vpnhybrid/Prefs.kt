package app.vpnhybrid

import android.content.Context

class Prefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("hybrid", Context.MODE_PRIVATE)

    var selectedTag: String
        get() = prefs.getString("selected", "auto") ?: "auto"
        set(value) { prefs.edit().putString("selected", value).commit() }

    var smoothHandover: Boolean
        get() = prefs.getBoolean("smooth", true)
        set(value) = prefs.edit().putBoolean("smooth", value).apply()

    var bypassLan: Boolean
        get() = prefs.getBoolean("lan", true)
        set(value) = prefs.edit().putBoolean("lan", value).apply()

    var secureScreen: Boolean
        get() = prefs.getBoolean("secure", true)
        set(value) = prefs.edit().putBoolean("secure", value).apply()

    var excludedApps: Set<String>
        get() = prefs.getStringSet("excluded", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("excluded", value).apply()

    var wantedTunnel: Boolean
        get() = prefs.getBoolean("wanted", false)
        set(value) { prefs.edit().putBoolean("wanted", value).commit() }

    var holdWithoutVpn: Boolean
        get() = prefs.getBoolean("hold", false)
        set(value) = prefs.edit().putBoolean("hold", value).apply()

    var splitApps: Boolean
        get() = if (prefs.contains("split")) prefs.getBoolean("split", false) else excludedApps.isNotEmpty()
        set(value) = prefs.edit().putBoolean("split", value).apply()

    var autoReconnect: Boolean
        get() = if (prefs.contains("retry")) prefs.getBoolean("retry", true) else true
        set(value) = prefs.edit().putBoolean("retry", value).apply()

    var keepAwake: Boolean
        get() = if (prefs.contains("awake")) prefs.getBoolean("awake", true) else true
        set(value) = prefs.edit().putBoolean("awake", value).apply()

    var noticeSpeed: Boolean
        get() = if (prefs.contains("nspeed")) prefs.getBoolean("nspeed", true) else true
        set(value) = prefs.edit().putBoolean("nspeed", value).apply()

    var pingShow: String
        get() = prefs.getString("pingshow", "both") ?: "both"
        set(value) = prefs.edit().putString("pingshow", value).apply()

    var sniffEnabled: Boolean
        get() = if (prefs.contains("sniff")) prefs.getBoolean("sniff", true) else true
        set(value) = prefs.edit().putBoolean("sniff", value).apply()

    var remoteDns: Boolean
        get() = if (prefs.contains("rdns")) prefs.getBoolean("rdns", true) else true
        set(value) = prefs.edit().putBoolean("rdns", value).apply()

    var tlsRecordFragment: Boolean
        get() = prefs.getBoolean("tlsfrag", false)
        set(value) = prefs.edit().putBoolean("tlsfrag", value).apply()

    var spyWatch: Boolean
        get() = if (prefs.contains("spywatch")) prefs.getBoolean("spywatch", true) else true
        set(value) = prefs.edit().putBoolean("spywatch", value).apply()

    var blockQuic: Boolean
        get() = if (prefs.contains("blockquic")) prefs.getBoolean("blockquic", true) else true
        set(value) = prefs.edit().putBoolean("blockquic", value).apply()

    var lastGoodTag: String
        get() = prefs.getString("last_good", "") ?: ""
        set(value) = prefs.edit().putString("last_good", value).apply()

    var speedsMeasuredAt: Long
        get() = prefs.getLong("speeds_at", 0L)
        set(value) = prefs.edit().putLong("speeds_at", value).apply()

    fun refreshedAt(id: String): Long = prefs.getLong("refresh_$id", 0L)

    fun markRefreshed(id: String, at: Long) {
        prefs.edit().putLong("refresh_$id", at).apply()
    }

    fun speedsFresh(now: Long = System.currentTimeMillis()): Boolean {
        return SpeedRank.speedsFresh(nodeSpeeds.isNotEmpty(), speedsMeasuredAt, now)
    }

    var nodeSpeeds: Map<String, Int>
        get() {
            val raw = prefs.getString("speeds", "").orEmpty()
            if (raw.isBlank()) return emptyMap()
            return raw.split('|').mapNotNull { part ->
                val tag = part.substringBefore('=', missingDelimiterValue = "").trim()
                val rate = part.substringAfter('=', missingDelimiterValue = "").toIntOrNull()
                if (tag.isBlank() || rate == null || rate <= 0) null else tag to rate
            }.toMap()
        }
        set(value) {
            val packed = value.filterValues { it > 0 }.entries.joinToString("|") { "${it.key}=${it.value}" }
            val edit = prefs.edit().putString("speeds", packed)
            if (packed.isNotBlank()) edit.putLong("speeds_at", System.currentTimeMillis()) else edit.putLong("speeds_at", 0L)
            edit.apply()
        }
}
