package com.openaprs.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.abs

@SuppressLint("MissingPermission")
class GpsManager(private val context: Context) {
    private val client: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
        .setMinUpdateIntervalMillis(2_000L)
        .build()

    val locationFlow: Flow<Location> = callbackFlow {
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it) }
            }
        }
        client.requestLocationUpdates(request, callback, context.mainLooper)
        awaitClose { client.removeLocationUpdates(callback) }
    }

    companion object {
        fun formatAprsPosition(location: Location, comment: String = ""): String {
            val lat = location.latitude
            val lon = location.longitude
            val latDir = if (lat >= 0) "N" else "S"
            val lonDir = if (lon >= 0) "E" else "W"
            val absLat = abs(lat)
            val absLon = abs(lon)
            val latDeg = absLat.toInt()
            val latMin = (absLat - latDeg) * 60.0
            val lonDeg = absLon.toInt()
            val lonMin = (absLon - lonDeg) * 60.0
            return "!%02d%05.2f%s/%03d%05.2f%s%s".format(
                latDeg, latMin, latDir, lonDeg, lonMin, lonDir, comment
            )
        }
    }
}
