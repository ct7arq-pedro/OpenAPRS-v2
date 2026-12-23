package com.openaprs.app

import android.content.Context
import android.content.SharedPreferences

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("openaprs_settings", Context.MODE_PRIVATE)

    var callsign: String
        get() = prefs.getString("callsign", "CT1ABC-7") ?: "CT1ABC-7"
        set(v) = prefs.edit().putString("callsign", v).apply()

    var digiPath: String
        get() = prefs.getString("digiPath", "WIDE1-1,WIDE2-1") ?: "WIDE1-1,WIDE2-1"
        set(v) = prefs.edit().putString("digiPath", v).apply()

    var manualPasscode: String
        get() = prefs.getString("manualPasscode", "") ?: ""
        set(v) = prefs.edit().putString("manualPasscode", v).apply()

    var beaconFormat: BeaconFormat
        get() = runCatching {
            BeaconFormat.valueOf(prefs.getString("beaconFormat", BeaconFormat.PLAIN.name)!!)
        }.getOrDefault(BeaconFormat.PLAIN)
        set(v) = prefs.edit().putString("beaconFormat", v.name).apply()

    var beaconComment: String
        get() = prefs.getString("beaconComment", "") ?: ""
        set(v) = prefs.edit().putString("beaconComment", v).apply()

    var beaconIcon: String
        get() = prefs.getString("beaconIcon", "/>") ?: "/>"
        set(v) = prefs.edit().putString("beaconIcon", v).apply()

    var beaconAuto: BeaconAuto
        get() = runCatching {
            BeaconAuto.valueOf(prefs.getString("beaconAuto", BeaconAuto.OFF.name)!!)
        }.getOrDefault(BeaconAuto.OFF)
        set(v) = prefs.edit().putString("beaconAuto", v.name).apply()

    var retryWaitSec: Int
        get() = prefs.getInt("retryWaitSec", 30)
        set(v) = prefs.edit().putInt("retryWaitSec", v).apply()

    var retryCopies: Int
        get() = prefs.getInt("retryCopies", 6)
        set(v) = prefs.edit().putInt("retryCopies", v).apply()

    var longMessages: LongMessageMode
        get() = runCatching {
            LongMessageMode.valueOf(prefs.getString("longMessages", LongMessageMode.AUTOMATIC.name)!!)
        }.getOrDefault(LongMessageMode.AUTOMATIC)
        set(v) = prefs.edit().putString("longMessages", v.name).apply()

    var useManualPosition: Boolean
        get() = prefs.getBoolean("useManualPosition", false)
        set(v) = prefs.edit().putBoolean("useManualPosition", v).apply()

    var manualLat: Double
        get() = java.lang.Double.longBitsToDouble(prefs.getLong("manualLat", 0L))
        set(v) = prefs.edit().putLong("manualLat", java.lang.Double.doubleToLongBits(v)).apply()

    var manualLon: Double
        get() = java.lang.Double.longBitsToDouble(prefs.getLong("manualLon", 0L))
        set(v) = prefs.edit().putLong("manualLon", java.lang.Double.doubleToLongBits(v)).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keepScreenOn", false)
        set(v) = prefs.edit().putBoolean("keepScreenOn", v).apply()

    var forceBeaconNoTransport: Boolean
        get() = prefs.getBoolean("forceBeaconNoTransport", false)
        set(v) = prefs.edit().putBoolean("forceBeaconNoTransport", v).apply()
}
