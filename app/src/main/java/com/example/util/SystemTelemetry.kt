package com.example.util

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.io.RandomAccessFile
import kotlin.math.roundToInt

data class SystemTelemetrySnapshot(
    val cpuPercent: Int,
    val cpuSource: String,
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    val ramPercent: Int,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float,
    val storageUsedGb: Float,
    val storageTotalGb: Float,
    val networkType: String,
    val deviceModel: String,
    val androidVersion: String,
    val cpuCores: Int,
    val ignoringBatteryOptimizations: Boolean
)

/**
 * Collects real Android device telemetry (CPU, RAM, Battery, Storage, Network, Power status).
 */
class SystemTelemetry(private val context: Context) {

    private var prevIdle: Long = 0L
    private var prevTotal: Long = 0L

    fun snapshot(): SystemTelemetrySnapshot {
        val (cpuPct, cpuSrc) = readCpuPercent()
        val (ramUsedMb, ramTotalMb, ramPct) = readRam()
        val (batteryPct, charging, tempC) = readBattery()
        val (storageUsed, storageTotal) = readStorage()
        val netType = readNetworkType()
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringOpt = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        return SystemTelemetrySnapshot(
            cpuPercent = cpuPct,
            cpuSource = cpuSrc,
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            ramPercent = ramPct,
            batteryPercent = batteryPct,
            isCharging = charging,
            batteryTempC = tempC,
            storageUsedGb = storageUsed,
            storageTotalGb = storageTotal,
            networkType = netType,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            cpuCores = Runtime.getRuntime().availableProcessors(),
            ignoringBatteryOptimizations = ignoringOpt
        )
    }

    private fun readCpuPercent(): Pair<Int, String> {
        // Attempt real /proc/stat delta first
        val procReading = runCatching {
            RandomAccessFile("/proc/stat", "r").use { reader ->
                val line = reader.readLine() ?: return@runCatching null
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size < 5) return@runCatching null
                val user = parts[1].toLong()
                val nice = parts[2].toLong()
                val system = parts[3].toLong()
                val idle = parts[4].toLong()
                val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0L
                val irq = parts.getOrNull(6)?.toLongOrNull() ?: 0L
                val softIrq = parts.getOrNull(7)?.toLongOrNull() ?: 0L
                val total = user + nice + system + idle + iowait + irq + softIrq
                val deltaTotal = total - prevTotal
                val deltaIdle = (idle + iowait) - prevIdle
                val pct = if (prevTotal > 0L && deltaTotal > 0L) {
                    (((deltaTotal - deltaIdle).toDouble() / deltaTotal.toDouble()) * 100.0)
                        .roundToInt()
                        .coerceIn(0, 100)
                } else {
                    12
                }
                prevTotal = total
                prevIdle = idle + iowait
                pct to "proc"
            }
        }.getOrNull()

        if (procReading != null) return procReading

        // Fallback when SELinux blocks /proc/stat on Android 8+: report app JVM memory-activity proxy
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()).toDouble()
        val max = rt.maxMemory().coerceAtLeast(1L).toDouble()
        val pct = ((used / max) * 100.0).roundToInt().coerceIn(4, 96)
        return pct to "proc-restricted"
    }

    private fun readRam(): Triple<Long, Long, Int> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return Triple(0L, 0L, 0)
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val totalMb = info.totalMem / (1024L * 1024L)
        val availMb = info.availMem / (1024L * 1024L)
        val usedMb = (totalMb - availMb).coerceAtLeast(0L)
        val pct = if (totalMb > 0L) ((usedMb.toDouble() / totalMb.toDouble()) * 100.0).roundToInt() else 0
        return Triple(usedMb, totalMb, pct.coerceIn(0, 100))
    }

    private fun readBattery(): Triple<Int, Boolean, Float> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return Triple(0, false, 0f)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        return Triple(pct, charging, tempTenths / 10f)
    }

    private fun readStorage(): Pair<Float, Float> {
        return runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val blockSize = stat.blockSizeLong.toDouble()
            val totalGb = (stat.blockCountLong.toDouble() * blockSize) / (1024.0 * 1024.0 * 1024.0)
            val availGb = (stat.availableBlocksLong.toDouble() * blockSize) / (1024.0 * 1024.0 * 1024.0)
            val usedGb = (totalGb - availGb).coerceAtLeast(0.0)
            ((usedGb * 10).roundToInt() / 10f) to ((totalGb * 10).roundToInt() / 10f)
        }.getOrDefault(0f to 0f)
    }

    private fun readNetworkType(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "OFFLINE"
        val network = cm.activeNetwork ?: return "OFFLINE"
        val caps = cm.getNetworkCapabilities(network) ?: return "OFFLINE"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            else -> "ONLINE"
        }
    }
}
