package io.github.jacquesfize.hikewithvertigo.position

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import io.github.jacquesfize.hikewithvertigo.core.Fix
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/* The phone's own satellite receiver, without Google services. Positions stay in memory: never store, send or log one. */

internal enum class Access { NONE, APPROXIMATE, EXACT }

private fun Context.granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal fun Context.locationAccess() = when {
    granted(Manifest.permission.ACCESS_FINE_LOCATION) -> Access.EXACT
    granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> Access.APPROXIMATE
    else -> Access.NONE
}

internal val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

internal fun Context.hasGps() = LocationManager.GPS_PROVIDER in getSystemService<LocationManager>()?.allProviders.orEmpty()

/** Some battery savers switch the receiver off with the screen: alerts would go silent in a pocket. */
internal fun Context.saverStopsGps(): Boolean {
    val power = getSystemService<PowerManager>() ?: return false
    if (!power.isPowerSaveMode) return false
    // Older versions do not tell what theirs does
    if (Build.VERSION.SDK_INT < 28) return true
    return power.locationPowerSaveMode !in listOf(PowerManager.LOCATION_MODE_NO_CHANGE, PowerManager.LOCATION_MODE_FOREGROUND_ONLY)
}

/** The clock of [Fix]: it goes on during sleep and never jumps. */
internal fun now() = SystemClock.elapsedRealtime()

internal sealed interface Reading {
    class At(val fix: Fix) : Reading
    /** Location switched off for the whole phone, or on again. */
    class Switched(val on: Boolean) : Reading
}

/** Positions until the collector stops. Throws a SecurityException without the permission. */
@SuppressLint("MissingPermission")
internal fun Context.readings(interval: Long): Flow<Reading> = callbackFlow {
    val manager = getSystemService<LocationManager>()
    if (manager == null || !hasGps()) {
        awaitClose()
        return@callbackFlow
    }
    val listener = object : LocationListenerCompat {
        override fun onLocationChanged(l: Location) {
            val accuracy = if (l.hasAccuracy()) l.accuracy.toDouble() else Double.NaN
            trySend(Reading.At(Fix(l.longitude, l.latitude, accuracy, l.elapsedRealtimeNanos / 1_000_000)))
        }
        override fun onProviderEnabled(provider: String) { trySend(Reading.Switched(true)) }
        override fun onProviderDisabled(provider: String) { trySend(Reading.Switched(false)) }
    }
    val request = LocationRequestCompat.Builder(interval).setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY).build()
    LocationManagerCompat.requestLocationUpdates(manager, LocationManager.GPS_PROVIDER, request, ContextCompat.getMainExecutor(this@readings), listener)
    if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) trySend(Reading.Switched(false))
    // Not manager.removeUpdates: before Android 12 it does not know the listener, and the receiver would stay on
    awaitClose { LocationManagerCompat.removeUpdates(manager, listener) }
}
