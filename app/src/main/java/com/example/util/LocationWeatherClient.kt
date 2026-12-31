package com.example.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class WeatherLocationSnapshot(
    val available: Boolean,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val locationLabel: String = "Location unavailable",
    val temperatureC: Double = 0.0,
    val conditionText: String = "Grant GPS permission",
    val conditionIcon: String = "unknown",
    val humidityPercent: Int = 0,
    val windKmh: Double = 0.0,
    val updatedAtMs: Long = 0L,
    val error: String? = null
)

/**
 * Fetches real Android GPS coordinates, reverse-geocodes the place name, and retrieves
 * live weather telemetry from Open-Meteo (free, reliable, no API key required).
 */
class LocationWeatherClient(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    suspend fun fetchLiveWeather(): WeatherLocationSnapshot = withContext(Dispatchers.IO) {
        if (!hasLocationPermission()) {
            return@withContext WeatherLocationSnapshot(
                available = false,
                locationLabel = "GPS Offline",
                conditionText = "Location permission needed",
                error = "permission_denied"
            )
        }

        val location = getBestLocation()
            ?: return@withContext WeatherLocationSnapshot(
                available = false,
                locationLabel = "Searching GPS…",
                conditionText = "No GPS fix yet",
                error = "no_location_fix"
            )

        val placeLabel = reverseGeocode(location.latitude, location.longitude)
        val weatherResult = fetchOpenMeteo(location.latitude, location.longitude)
            ?: return@withContext WeatherLocationSnapshot(
                available = true,
                latitude = location.latitude,
                longitude = location.longitude,
                locationLabel = placeLabel,
                conditionText = "Weather offline",
                conditionIcon = "unknown",
                updatedAtMs = System.currentTimeMillis(),
                error = "weather_network_error"
            )

        weatherResult.copy(
            available = true,
            latitude = location.latitude,
            longitude = location.longitude,
            locationLabel = placeLabel,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun getBestLocation(): Location? {
        if (!hasLocationPermission()) return null

        // Try FusedLocationProviderClient current location first
        val fused = runCatching {
            val client = LocationServices.getFusedLocationProviderClient(context)
            suspendCancellableCoroutine<Location?> { cont ->
                val cts = CancellationTokenSource()
                cont.invokeOnCancellation { cts.cancel() }
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnSuccessListener { loc ->
                        if (cont.isActive) {
                            if (loc != null) {
                                cont.resume(loc)
                            } else {
                                client.lastLocation
                                    .addOnSuccessListener { last -> if (cont.isActive) cont.resume(last) }
                                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                            }
                        }
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }
        }.getOrNull()

        if (fused != null) return fused

        // Fallback to Android LocationManager last known location
        return runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return@runCatching null
            val providers = listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            providers.mapNotNull { provider ->
                runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            }.maxByOrNull { it.time }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocode(lat: Double, lon: Double): String {
        return runCatching {
            if (!Geocoder.isPresent()) return@runCatching formatCoords(lat, lon)
            val geocoder = Geocoder(context, Locale.getDefault())
            val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                var result: List<android.location.Address>? = null
                val lock = Object()
                geocoder.getFromLocation(lat, lon, 1) { list ->
                    result = list
                    synchronized(lock) { lock.notifyAll() }
                }
                synchronized(lock) { lock.wait(2500L) }
                result
            } else {
                geocoder.getFromLocation(lat, lon, 1)
            }
            val addr = addresses?.firstOrNull() ?: return@runCatching formatCoords(lat, lon)
            val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea
            val country = addr.countryCode ?: addr.countryName
            listOfNotNull(city, country).joinToString(", ").ifBlank { formatCoords(lat, lon) }
        }.getOrDefault(formatCoords(lat, lon))
    }

    private fun formatCoords(lat: Double, lon: Double): String {
        return String.format(Locale.US, "%.2f, %.2f", lat, lon)
    }

    private fun fetchOpenMeteo(lat: Double, lon: Double): WeatherLocationSnapshot? {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m,is_day",
            lat,
            lon
        )
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "NOVEX-Android/1.0")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body?.string() ?: return@runCatching null
                val current = JSONObject(body).getJSONObject("current")
                val temp = current.optDouble("temperature_2m", 0.0)
                val humidity = current.optInt("relative_humidity_2m", 0)
                val wind = current.optDouble("wind_speed_10m", 0.0)
                val code = current.optInt("weather_code", 0)
                val isDay = current.optInt("is_day", 1) == 1
                val (text, icon) = mapWmoCode(code, isDay)
                WeatherLocationSnapshot(
                    available = true,
                    temperatureC = temp,
                    humidityPercent = humidity,
                    windKmh = wind,
                    conditionText = text,
                    conditionIcon = icon
                )
            }
        }.getOrNull()
    }

    private fun mapWmoCode(code: Int, isDay: Boolean): Pair<String, String> = when (code) {
        0 -> (if (isDay) "Clear Sky" else "Clear Night") to (if (isDay) "sun" else "moon")
        1, 2 -> "Partly Cloudy" to "partly_cloudy"
        3 -> "Overcast" to "cloud"
        45, 48 -> "Foggy" to "fog"
        51, 53, 55, 56, 57 -> "Drizzle" to "rain"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Rain" to "rain"
        71, 73, 75, 77, 85, 86 -> "Snow" to "snow"
        95, 96, 99 -> "Thunderstorm" to "storm"
        else -> "Fair" to "cloud"
    }
}
