package com.akira.island.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.akira.island.core.IslandBus
import com.akira.island.data.ExtrasRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Hardware counter deltas; never presents the boot total as today's step count. */
internal class DailySteps(var day: String = "", var previous: Long = -1, var count: Long = 0) {
    fun sample(today: String, total: Long): Long {
        if (today != day) { day = today; count = 0; previous = -1 }
        if (previous >= 0 && total >= previous) count += total - previous
        previous = total
        return count
    }
}
internal fun shouldPersistSteps(
    nowMs: Long,
    lastPersistMs: Long,
    dayChanged: Boolean,
    minIntervalMs: Long = 30_000L,
): Boolean = dayChanged || lastPersistMs == 0L || nowMs - lastPersistMs >= minIntervalMs || nowMs < lastPersistMs

object StepRepo {
    val count = MutableStateFlow<Long?>(null)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)

    fun start(context: Context, scope: CoroutineScope) {
        scope.launch {
            ExtrasRepo.state.map { it.steps }.distinctUntilChanged().collectLatest { enabled ->
                count.value = null
                if (!enabled || Build.VERSION.SDK_INT >= 29 && ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return@collectLatest
                val manager = context.getSystemService(SensorManager::class.java) ?: return@collectLatest
                val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return@collectLatest
                val prefs = context.getSharedPreferences("island_steps", Context.MODE_PRIVATE)
                val tracker = DailySteps(prefs.getString("day", "").orEmpty(), prefs.getLong("last", -1), prefs.getLong("count", 0))
                var lastPersistMs = 0L
                var savedDay = tracker.day
                var savedCount = tracker.count
                var savedPrev = tracker.previous
                var cachedDay = ""
                var nextDayStartMs = 0L
                fun currentDay(): String {
                    val nowWall = System.currentTimeMillis()
                    if (nowWall >= nextDayStartMs || cachedDay.isEmpty()) {
                        val today = LocalDate.now()
                        cachedDay = today.toString()
                        nextDayStartMs = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }
                    return cachedDay
                }
                fun persistAsync(day: String, prev: Long, totalCount: Long) {
                    scope.launch(io) {
                        prefs.edit().putString("day", day).putLong("last", prev).putLong("count", totalCount).apply()
                    }
                }
                val listener = object : SensorEventListener {
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    override fun onSensorChanged(event: SensorEvent) {
                        val total = event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0 }?.toLong() ?: return
                        val today = currentDay()
                        val dayChanged = today != tracker.day
                        val updated = tracker.sample(today, total)
                        count.value = updated
                        val now = SystemClock.elapsedRealtime()
                        if (shouldPersistSteps(now, lastPersistMs, dayChanged)) {
                            lastPersistMs = now
                            savedDay = tracker.day
                            savedCount = tracker.count
                            savedPrev = tracker.previous
                            persistAsync(savedDay, savedPrev, savedCount)
                        }
                    }
                }
                val flushJob = scope.launch {
                    IslandBus.expanded.collect { exp ->
                        if (exp) runCatching { manager.flush(listener) }
                    }
                }
                try {
                    if (manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, 60_000_000)) awaitCancellation()
                } catch (_: SecurityException) {
                    // Access can be revoked after the permission check; keep the rest of the island alive.
                    count.value = null
                } catch (_: IllegalStateException) {
                    count.value = null
                } finally {
                    flushJob.cancel()
                    manager.unregisterListener(listener)
                    if (tracker.day != savedDay || tracker.count != savedCount || tracker.previous != savedPrev) {
                        prefs.edit().putString("day", tracker.day).putLong("last", tracker.previous).putLong("count", tracker.count).apply()
                    }
                }
            }
        }
    }
}
