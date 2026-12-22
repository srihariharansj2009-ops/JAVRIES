package com.example.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

data class HubStatusResult(
    val status: String, // "CONNECTED", "OFFLINE", "NOT CONFIGURED"
    val tempReading: String? = null,
    val doorReading: String? = null,
    val detail: String = "",
)

data class DeviceTelemetry(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempC: Float = 0f,
    val ramUsedPercent: Int = 0,
    val storageFreeGb: Int = 0,
    val networkStatus: String = "ONLINE",
    val isConnected: Boolean = true,
    val volumePercent: Int = 50,
    val brightnessPercent: Int = 70,
    val flashlightOn: Boolean = false,
    val accelMagnitude: Float = 9.8f,
    val lightLux: Float = -1f,
)

class DeviceController(private val context: Context) {
    private val tag = "DeviceController"
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val iotPrefs = context.getSharedPreferences("javries_iot_prefs", Context.MODE_PRIVATE)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    private val _telemetry = MutableStateFlow(DeviceTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private var flashlightOn = false
    private var lastAccel = 9.8f
    private var lastLux = -1f
    private var lastBrightness = 70
    private var torchCallbackRegistered = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            flashlightOn = enabled
            refreshTelemetry()
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    lastAccel = sqrt(x * x + y * y + z * z)
                }
                Sensor.TYPE_LIGHT -> {
                    lastLux = event.values[0]
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun startSensors() {
        try {
            if (!torchCallbackRegistered) {
                cameraManager.registerTorchCallback(torchCallback, null)
                torchCallbackRegistered = true
            }
            sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
                sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        } catch (e: Exception) {
            Log.w(tag, "Unable to register all sensors", e)
        }
        refreshTelemetry()
    }

    fun stopSensors() {
        try {
            if (torchCallbackRegistered) {
                cameraManager.unregisterTorchCallback(torchCallback)
                torchCallbackRegistered = false
            }
            sensorManager.unregisterListener(sensorListener)
        } catch (e: Exception) {
            Log.w(tag, "Error unregistering sensors", e)
        }
    }

    fun refreshTelemetry(): DeviceTelemetry {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0

        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val ramPct = if (memInfo.totalMem > 0) {
            (((memInfo.totalMem - memInfo.availMem).toDouble() / memInfo.totalMem.toDouble()) * 100).toInt()
        } else 0

        val storageFreeGb = try {
            val stat = StatFs(Environment.getDataDirectory().path)
            (stat.availableBytes / (1024L * 1024L * 1024L)).toInt()
        } catch (_: Exception) {
            0
        }

        val (connected, netLabel) = readNetworkState()

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val volPct = ((curVol.toFloat() / maxVol) * 100f).toInt()

        val snapshot = DeviceTelemetry(
            batteryPercent = batteryPct,
            isCharging = isCharging,
            batteryTempC = tempTenths / 10f,
            ramUsedPercent = ramPct,
            storageFreeGb = storageFreeGb,
            networkStatus = netLabel,
            isConnected = connected,
            volumePercent = volPct,
            brightnessPercent = lastBrightness,
            flashlightOn = flashlightOn,
            accelMagnitude = lastAccel,
            lightLux = lastLux,
        )
        _telemetry.value = snapshot
        return snapshot
    }

    private fun readNetworkState(): Pair<Boolean, String> {
        return try {
            val network = connectivityManager.activeNetwork ?: return false to "OFFLINE"
            val caps = connectivityManager.getNetworkCapabilities(network) ?: return false to "OFFLINE"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> true to "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true to "MOBILE"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> true to "LAN"
                else -> false to "OFFLINE"
            }
        } catch (_: Exception) {
            false to "OFFLINE"
        }
    }

    fun setFlashlight(enable: Boolean): Result<String> {
        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Result.failure(IllegalStateException("No flashlight hardware detected."))
            cameraManager.setTorchMode(cameraId, enable)
            flashlightOn = enable
            refreshTelemetry()
            hapticPulse()
            Result.success(if (enable) "Flashlight engaged." else "Flashlight powered down.")
        } catch (e: Exception) {
            Log.e(tag, "Flashlight toggle failed", e)
            Result.failure(e)
        }
    }

    fun setVolumePercent(percent: Int): String {
        val clamped = percent.coerceIn(0, 100)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = (max * clamped / 100f).toInt().coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        refreshTelemetry()
        return "Volume set to $clamped percent."
    }

    fun adjustVolume(deltaPercent: Int): String {
        val current = refreshTelemetry().volumePercent
        return setVolumePercent(current + deltaPercent)
    }

    fun recordBrightnessPercent(percent: Int) {
        lastBrightness = percent.coerceIn(5, 100)
        refreshTelemetry()
    }

    fun openAppByName(rawName: String): Result<String> {
        val query = rawName.trim().lowercase()
        val knownPackages = mapOf(
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "chrome" to "com.android.chrome",
            "browser" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm",
            "email" to "com.google.android.gm",
            "spotify" to "com.spotify.music",
            "instagram" to "com.instagram.android",
            "telegram" to "org.telegram.messenger",
            "play store" to "com.android.vending",
            "calculator" to "com.google.android.calculator",
            "calendar" to "com.google.android.calendar",
            "clock" to "com.google.android.deskclock",
            "alarm" to "com.google.android.deskclock",
            "camera" to "android.media.action.STILL_IMAGE_CAMERA",
            "settings" to "SETTINGS",
            "phone" to "DIAL",
            "dialer" to "DIAL",
            "messages" to "SMS",
            "sms" to "SMS",
        )

        return try {
            val mapped = knownPackages.entries.firstOrNull { query.contains(it.key) }?.value
            when (mapped) {
                "SETTINGS" -> {
                    launchIntent(Intent(Settings.ACTION_SETTINGS))
                    return Result.success("Opening system settings.")
                }
                "DIAL" -> {
                    launchIntent(Intent(Intent.ACTION_DIAL))
                    return Result.success("Opening phone dialer.")
                }
                "SMS" -> {
                    launchIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING))
                    return Result.success("Opening messages.")
                }
                "android.media.action.STILL_IMAGE_CAMERA" -> {
                    launchIntent(Intent(mapped))
                    return Result.success("Launching camera.")
                }
                null -> Unit
                else -> {
                    val intent = context.packageManager.getLaunchIntentForPackage(mapped)
                    if (intent != null) {
                        launchIntent(intent)
                        return Result.success("Launching $rawName.")
                    }
                }
            }

            // Fallback: scan installed launcher apps by label
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
            val match = apps.firstOrNull {
                it.loadLabel(pm).toString().lowercase().contains(query)
            }
            if (match != null) {
                val pkg = match.activityInfo.packageName
                val launch = pm.getLaunchIntentForPackage(pkg)
                if (launch != null) {
                    launchIntent(launch)
                    return Result.success("Launching ${match.loadLabel(pm)}.")
                }
            }
            Result.failure(IllegalStateException("I could not find $rawName installed on this device."))
        } catch (e: Exception) {
            Log.e(tag, "Open app failed for $rawName", e)
            Result.failure(e)
        }
    }

    fun openSystemPanel(panel: String): String {
        return try {
            when (panel.lowercase()) {
                "wifi", "wi-fi", "internet" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        launchIntent(Intent(Settings.Panel.ACTION_WIFI))
                    } else {
                        launchIntent(Intent(Settings.ACTION_WIFI_SETTINGS))
                    }
                    "Opening Wi-Fi controls."
                }
                "bluetooth" -> {
                    launchIntent(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    "Opening Bluetooth controls."
                }
                "brightness", "display" -> {
                    launchIntent(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                    "Opening display settings."
                }
                "location", "gps" -> {
                    launchIntent(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    "Opening location controls."
                }
                "permissions", "privacy" -> {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    launchIntent(intent)
                    "Opening JAVRIES permission controls."
                }
                else -> {
                    launchIntent(Intent(Settings.ACTION_SETTINGS))
                    "Opening device settings."
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "System panel failed", e)
            "Unable to open $panel controls."
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String = "JAVRIES Alarm"): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            String.format("Alarm set for %02d:%02d.", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        } catch (e: Exception) {
            Log.e(tag, "Alarm failed", e)
            "Could not set alarm on this device."
        }
    }

    fun setTimer(seconds: Int, label: String = "JAVRIES Timer"): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            if (seconds >= 60) {
                "Timer set for ${seconds / 60} minutes."
            } else {
                "Timer set for $seconds seconds."
            }
        } catch (e: Exception) {
            Log.e(tag, "Timer failed", e)
            "Could not start timer on this device."
        }
    }

    fun webSearch(query: String): String {
        return try {
            val encoded = Uri.encode(query)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
            launchIntent(intent)
            "Searching the web for $query."
        } catch (e: Exception) {
            "Unable to launch browser search."
        }
    }

    fun openUrl(url: String): String {
        return try {
            val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
            launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
            "Opening $normalized."
        } catch (e: Exception) {
            "Unable to open link."
        }
    }

    fun openMaps(destination: String): String {
        return try {
            val uri = Uri.parse("geo:0,0?q=${Uri.encode(destination)}")
            launchIntent(Intent(Intent.ACTION_VIEW, uri))
            "Opening navigation for $destination."
        } catch (e: Exception) {
            "Unable to open Maps."
        }
    }

    fun draftSms(recipient: String, body: String): String {
        return try {
            val uri = Uri.parse("smsto:${Uri.encode(recipient)}")
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                putExtra("sms_body", body)
            }
            launchIntent(intent)
            "SMS draft prepared for your approval."
        } catch (e: Exception) {
            "Unable to open SMS composer."
        }
    }

    fun draftEmail(recipient: String, subject: String, body: String): String {
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(recipient)}")).apply {
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
            }
            launchIntent(intent)
            "Email draft opened for your review."
        } catch (e: Exception) {
            "Unable to open email composer."
        }
    }

    fun dialNumber(number: String): String {
        return try {
            val cleaned = number.filter { it.isDigit() || it == '+' }
            launchIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned")))
            "Dialer ready for $cleaned."
        } catch (e: Exception) {
            "Unable to open phone dialer."
        }
    }

    fun getHubBaseUrl(): String = iotPrefs.getString("smart_home_hub_url", "") ?: ""

    fun normalizeHubUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun setHubBaseUrl(rawUrl: String): String {
        val normalized = normalizeHubUrl(rawUrl)
        iotPrefs.edit().putString("smart_home_hub_url", normalized).apply()
        return normalized
    }

    fun relayUrlForChannel(baseUrl: String, channel: Int): String {
        val normalized = normalizeHubUrl(baseUrl)
        if (normalized.isBlank()) return ""
        return "$normalized/relay/$channel"
    }

    fun openSecuritySettings(): String {
        return try {
            launchIntent(Intent(Settings.ACTION_SECURITY_SETTINGS))
            "Opening Android security and screen lock settings."
        } catch (e: Exception) {
            Log.e(tag, "Security settings launch failed", e)
            "Unable to open security settings."
        }
    }

    suspend fun probeAndReadHub(rawBaseUrl: String): HubStatusResult = withContext(Dispatchers.IO) {
        val baseUrl = normalizeHubUrl(rawBaseUrl)
        if (baseUrl.isBlank()) {
            return@withContext HubStatusResult(
                status = "NOT CONFIGURED",
                detail = "Enter your ESP32 / Raspberry Pi hub IP to auto-connect.",
            )
        }
        val endpoints = listOf("$baseUrl/sensors", "$baseUrl/status", baseUrl)
        for (url in endpoints) {
            try {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty().trim()
                        var tempReading: String? = null
                        var doorReading: String? = null
                        if (body.startsWith("{")) {
                            try {
                                val json = JSONObject(body)
                                val tempVal = when {
                                    json.has("tempC") -> json.optDouble("tempC", Double.NaN)
                                    json.has("temperature") -> json.optDouble("temperature", Double.NaN)
                                    json.has("temp") -> json.optDouble("temp", Double.NaN)
                                    else -> Double.NaN
                                }
                                val humVal = when {
                                    json.has("humidity") -> json.optDouble("humidity", Double.NaN)
                                    json.has("hum") -> json.optDouble("hum", Double.NaN)
                                    else -> Double.NaN
                                }
                                if (!tempVal.isNaN()) {
                                    tempReading = if (!humVal.isNaN()) {
                                        String.format("%.1f°C • %.0f%% RH", tempVal, humVal)
                                    } else {
                                        String.format("%.1f°C", tempVal)
                                    }
                                }
                                val doorRaw = json.optString("doorState", json.optString("door", ""))
                                if (doorRaw.isNotBlank()) {
                                    doorReading = doorRaw.uppercase()
                                }
                            } catch (_: Exception) {
                                // Non-standard JSON; hub is still reachable.
                            }
                        }
                        return@withContext HubStatusResult(
                            status = "CONNECTED",
                            tempReading = tempReading,
                            doorReading = doorReading,
                            detail = "Auto-connected to $baseUrl",
                        )
                    }
                }
            } catch (_: Exception) {
                // Try next fallback endpoint
            }
        }
        HubStatusResult(
            status = "OFFLINE",
            detail = "Cannot reach $baseUrl on this Wi-Fi network.",
        )
    }

    suspend fun triggerIotRelay(endpointUrl: String, turnOn: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            if (endpointUrl.isBlank()) {
                return@withContext Result.success("Local relay state updated. Add hub IP to drive physical hardware.")
            }
            try {
                val target = if (endpointUrl.contains("?")) {
                    "$endpointUrl&state=${if (turnOn) "on" else "off"}"
                } else {
                    "$endpointUrl?state=${if (turnOn) "on" else "off"}"
                }
                val request = Request.Builder().url(target).get().build()
                httpClient.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        Result.success("Hardware relay confirmed (${resp.code}).")
                    } else {
                        Result.failure(IllegalStateException("Relay endpoint returned HTTP ${resp.code}."))
                    }
                }
            } catch (e: Exception) {
                Log.w(tag, "IoT relay request failed", e)
                Result.failure(e)
            }
        }

    fun hapticPulse() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                mgr.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }

    private fun launchIntent(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
