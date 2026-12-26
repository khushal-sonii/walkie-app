package com.walkielink.app.data.sos

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.walkielink.app.data.model.SosLocation

class SosLocationHelper(private val appContext: Context) {

    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun getBestCachedLocation(): SosLocation {
        if (!hasLocationPermission()) {
            return SosLocation(statusLabel = "Location permission not granted")
        }

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        var best: Location? = null
        for (provider in providers) {
            try {
                if (!locationManager.isProviderEnabled(provider)) continue
                val loc = locationManager.getLastKnownLocation(provider) ?: continue
                if (best == null || isBetterLocation(loc, best)) {
                    best = loc
                }
            } catch (_: Exception) {
            }
        }

        return if (best != null) {
            toSosLocation(best, prefix = "Cached fix")
        } else {
            SosLocation(statusLabel = "GPS unavailable (offline/indoors)")
        }
    }

    /**
     * Requests a quick single GPS fix without ever blocking the caller.
     * Immediately emits the best cached fix if available, then updates once if a fresher fix arrives within 2.5s.
     */
    @SuppressLint("MissingPermission")
    fun captureNonBlockingLocation(onUpdate: (SosLocation) -> Unit) {
        val cached = getBestCachedLocation()
        onUpdate(cached)

        if (!hasLocationPermission()) return

        val gpsEnabled = try {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) {
            false
        }

        if (!gpsEnabled) {
            if (!cached.hasCoordinates) {
                onUpdate(SosLocation(statusLabel = "GPS disabled on device"))
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signal = CancellationSignal()
            mainHandler.postDelayed({ signal.cancel() }, FIX_TIMEOUT_MS)
            try {
                locationManager.getCurrentLocation(
                    LocationManager.GPS_PROVIDER,
                    signal,
                    appContext.mainExecutor
                ) { fresh ->
                    if (fresh != null) {
                        onUpdate(toSosLocation(fresh, prefix = "GPS fix"))
                    }
                }
            } catch (ex: Exception) {
                Log.w(TAG, "getCurrentLocation failed: ${ex.message}")
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    onUpdate(toSosLocation(location, prefix = "GPS fix"))
                    try {
                        locationManager.removeUpdates(this)
                    } catch (_: Exception) {
                    }
                }

                @Deprecated("Deprecated in Android API")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            try {
                @Suppress("DEPRECATION")
                locationManager.requestSingleUpdate(
                    LocationManager.GPS_PROVIDER,
                    listener,
                    Looper.getMainLooper()
                )
                mainHandler.postDelayed({
                    try {
                        locationManager.removeUpdates(listener)
                    } catch (_: Exception) {
                    }
                }, FIX_TIMEOUT_MS)
            } catch (ex: Exception) {
                Log.w(TAG, "requestSingleUpdate failed: ${ex.message}")
            }
        }
    }

    private fun toSosLocation(loc: Location, prefix: String): SosLocation {
        val acc = if (loc.hasAccuracy()) loc.accuracy else null
        val accText = if (acc != null) "±${acc.toInt()}m" else "accuracy unknown"
        val label = if (acc != null && acc > 50f) {
            "Inaccurate $prefix ($accText)"
        } else {
            "$prefix ($accText)"
        }
        return SosLocation(
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = acc,
            capturedAt = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
            statusLabel = label
        )
    }

    private fun isBetterLocation(candidate: Location, currentBest: Location): Boolean {
        val timeDelta = candidate.time - currentBest.time
        if (timeDelta > 60_000L) return true
        if (timeDelta < -60_000L) return false
        return candidate.accuracy <= currentBest.accuracy
    }

    companion object {
        private const val TAG = "WALKIE_SOS"
        private const val FIX_TIMEOUT_MS = 2500L
    }
}
