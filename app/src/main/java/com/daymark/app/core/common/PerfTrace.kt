package com.daymark.app.core.common

import android.util.Log
import java.util.Locale

internal object PerfTrace {
    fun formatMs(elapsedNs: Long): String =
        String.format(Locale.US, "%.2f", elapsedNs / 1_000_000.0)

    fun toMs(elapsedNs: Long): Double = elapsedNs / 1_000_000.0

    fun logPerf(stage: String, detail: String) {
        try {
            Log.i("DaymarkPerf", "[$stage] $detail")
        } catch (_: Throwable) {
            // Ignored under pure JVM unit tests where android.util.Log is stubbed.
        }
    }
}
