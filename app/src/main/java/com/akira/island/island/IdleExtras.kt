package com.akira.island.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akira.island.core.Controls
import com.akira.island.core.IslandBus
import com.akira.island.core.Tints
import com.akira.island.core.tr
import com.akira.island.data.ExtrasRepo
import com.akira.island.data.IslandSettings
import com.akira.island.service.WeatherInfo

@Composable
fun IdleExtras(s: IslandSettings) {
    val context = LocalContext.current
    val extras by ExtrasRepo.state.collectAsState()
    val locked by IslandBus.locked.collectAsState()
    val steps by com.akira.island.service.StepRepo.count.collectAsState()
    val standaloneInfo = !extras.briefEnabled && (extras.steps || extras.analogClock)
    if (!extras.controls && !standaloneInfo) return
    fun open(intent: Intent) {
        Controls.collapse()
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        if (extras.analogClock && !extras.briefEnabled) AnalogClock(rememberMinuteNow(), Modifier.fillMaxWidth().height(110.dp))
        if (extras.steps && !locked && !extras.briefEnabled) Text(tr("Шаги сегодня", "Steps today") + ": " + (steps?.toString() ?: "…"), color = Color.White, fontSize = 14.sp)
        if (extras.controls && !locked) {
            val audio = remember { context.getSystemService(AudioManager::class.java) }
            val maximum = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1
            var volume by remember { mutableFloatStateOf((audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat()) }
            var changingVolume by remember { mutableStateOf(false) }
            DisposableEffect(context, audio) {
                if (!changingVolume) volume = runCatching { audio?.getStreamVolume(AudioManager.STREAM_MUSIC)?.toFloat() ?: volume }.getOrDefault(volume)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, intent: Intent) {
                        if (!changingVolume) volume = runCatching { audio?.getStreamVolume(AudioManager.STREAM_MUSIC)?.toFloat() ?: volume }.getOrDefault(volume)
                    }
                }
                ContextCompat.registerReceiver(context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_EXPORTED)
                onDispose { runCatching { context.unregisterReceiver(receiver) } }
            }
            Text(tr("Громкость мультимедиа", "Media volume"), color = Color.White, fontSize = 13.sp)
            Slider(volume.coerceIn(0f, maximum.toFloat()), onValueChange = { v ->
                changingVolume = true
                if (runCatching { audio?.setStreamVolume(AudioManager.STREAM_MUSIC, v.toInt(), 0) }.isSuccess) volume = v
            }, onValueChangeFinished = { changingVolume = false }, valueRange = 0f..maximum.toFloat())
            var brightness by remember { mutableFloatStateOf(runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128).toFloat()) }
            if (Settings.System.canWrite(context)) {
                Text(tr("Яркость экрана", "Screen brightness"), color = Color.White, fontSize = 13.sp)
                Slider(brightness.coerceIn(1f, 255f), onValueChange = { v ->
                    val ok = runCatching {
                        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v.toInt())
                    }.getOrDefault(false)
                    if (ok) brightness = v
                }, valueRange = 1f..255f)
            } else TextButton(onClick = { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))) }) {
                Text(tr("Разрешить управление яркостью", "Allow brightness controls"))
            }
            Row {
                TextButton(onClick = { open(Intent(Intent.ACTION_VIEW, android.provider.CallLog.Calls.CONTENT_URI)) }) { Text(tr("Журнал звонков", "Call history")) }
                TextButton(onClick = { open(Intent(context, com.akira.island.ui.MainActivity::class.java)) }) { Text(tr("Настройки", "Settings")) }
            }
        }
    }
}

@Composable
internal fun WeatherGlyph(weather: WeatherInfo, modifier: Modifier, announce: Boolean = true) {
    val icon = when (weather.code) {
        0 -> if (weather.isDay == false) Ios.moon else Icons.Rounded.WbSunny
        45, 48 -> Icons.Rounded.Air
        in 51..67, in 80..82 -> Icons.Rounded.WaterDrop
        in 71..77, 85, 86 -> Icons.Rounded.AcUnit
        in 95..99 -> Icons.Rounded.Thunderstorm
        else -> Icons.Rounded.Cloud
    }
    val tint = when (weather.code) {
        0 -> if (weather.isDay == false) Tints.Lavender else Tints.Yellow
        in 51..67, in 80..82 -> Tints.Blue
        in 95..99 -> Tints.Purple
        else -> Color.LightGray
    }
    Icon(icon, if (announce) weather.summary() else null, tint = tint, modifier = modifier)
}

private val HourDotCos = FloatArray(12) { i -> kotlin.math.cos(Math.toRadians((i * 30 - 90).toDouble())).toFloat() }
private val HourDotSin = FloatArray(12) { i -> kotlin.math.sin(Math.toRadians((i * 30 - 90).toDouble())).toFloat() }

@Composable
internal fun AnalogClock(now: Long, modifier: Modifier) {
    val z = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
    val minute = z.minute
    val hourAngle = (z.hour % 12) * 30f + minute / 2f
    val minuteAngle = minute * 6f
    Spacer(modifier.drawWithCache {
        val radius = size.minDimension / 2f - 6.dp.toPx()
        val middle = Offset(size.width / 2f, size.height / 2f)
        val dotR = 1.5.dp.toPx()
        val hubR = 3.dp.toPx()
        val hourW = 3.dp.toPx()
        val minW = 2.dp.toPx()
        val dots = Array(12) { i ->
            Offset(middle.x + HourDotCos[i] * radius * 0.85f, middle.y + HourDotSin[i] * radius * 0.85f)
        }
        onDrawBehind {
            drawCircle(Color.White.copy(alpha = 0.15f), radius)
            for (i in 0 until 12) {
                drawCircle(Color.White, dotR, dots[i])
            }
            val ha = Math.toRadians((hourAngle - 90f).toDouble())
            drawLine(Color.White, middle, Offset(middle.x + kotlin.math.cos(ha).toFloat() * radius * 0.5f, middle.y + kotlin.math.sin(ha).toFloat() * radius * 0.5f), hourW, cap = StrokeCap.Round)
            val ma = Math.toRadians((minuteAngle - 90f).toDouble())
            drawLine(Color.White, middle, Offset(middle.x + kotlin.math.cos(ma).toFloat() * radius * 0.75f, middle.y + kotlin.math.sin(ma).toFloat() * radius * 0.75f), minW, cap = StrokeCap.Round)
            drawCircle(Color.White, hubR)
        }
    })
}
