package com.example.agent

import com.example.device.DeviceTelemetry

/**
 * Real anomaly detected by the continuous hardware watchdog.
 */
data class WatchdogAlert(
    val code: String,
    val message: String,
    val severity: String, // "WARN" or "INFO"
)

/**
 * Continuously inspects real Android DeviceTelemetry and emits deduplicated alerts
 * with cooldowns so JAVRIES behaves proactively without spamming logs.
 */
class UltronWatchdog(
    private val cooldownMs: Long = 10 * 60 * 1000L, // 10 min per alert code
) {
    private val lastAlertTime = mutableMapOf<String, Long>()
    private var previousConnected: Boolean? = null

    fun evaluate(
        telemetry: DeviceTelemetry,
        nowMs: Long = System.currentTimeMillis(),
    ): List<WatchdogAlert> {
        val alerts = mutableListOf<WatchdogAlert>()

        // 1. Critical battery check
        if (!telemetry.isCharging && telemetry.batteryPercent in 1..15) {
            maybeEmit(
                alerts,
                code = "BATTERY_LOW",
                message = "HI BOSS — Battery critical at ${telemetry.batteryPercent}%. Recommend charging.",
                severity = "WARN",
                nowMs = nowMs,
            )
        }

        // 2. Thermal warning
        if (telemetry.batteryTempC >= 42.0f) {
            maybeEmit(
                alerts,
                code = "THERMAL_HIGH",
                message = "HI BOSS — Thermal alert: battery at ${String.format("%.1f", telemetry.batteryTempC)}°C.",
                severity = "WARN",
                nowMs = nowMs,
            )
        }

        // 3. RAM pressure warning
        if (telemetry.ramUsedPercent >= 88) {
            maybeEmit(
                alerts,
                code = "RAM_HIGH",
                message = "HI BOSS — Memory load elevated at ${telemetry.ramUsedPercent}%.",
                severity = "WARN",
                nowMs = nowMs,
            )
        }

        // 4. Low storage warning
        if (telemetry.storageFreeGb in 1..2) {
            maybeEmit(
                alerts,
                code = "STORAGE_LOW",
                message = "HI BOSS — Free storage low (${telemetry.storageFreeGb} GB left).",
                severity = "WARN",
                nowMs = nowMs,
            )
        }

        // 5. Real network drop / recovery transition
        val prev = previousConnected
        if (prev != null && prev != telemetry.isConnected) {
            if (!telemetry.isConnected) {
                alerts.add(
                    WatchdogAlert(
                        code = "NET_OFFLINE",
                        message = "HI BOSS — Connection lost. Switching to autonomous offline core.",
                        severity = "WARN",
                    )
                )
            } else {
                alerts.add(
                    WatchdogAlert(
                        code = "NET_ONLINE",
                        message = "HI BOSS — Connection restored (${telemetry.networkStatus}). AI core online.",
                        severity = "INFO",
                    )
                )
            }
        }
        previousConnected = telemetry.isConnected

        return alerts
    }

    private fun maybeEmit(
        out: MutableList<WatchdogAlert>,
        code: String,
        message: String,
        severity: String,
        nowMs: Long,
    ) {
        val last = lastAlertTime[code]
        if (last == null || nowMs - last >= cooldownMs) {
            lastAlertTime[code] = nowMs
            out.add(WatchdogAlert(code = code, message = message, severity = severity))
        }
    }
}
