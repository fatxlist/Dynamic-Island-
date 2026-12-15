package com.akira.island.ui

import android.app.Activity
import android.os.Bundle
import android.provider.AlarmClock
import com.akira.island.R
import com.akira.island.core.Controls
import com.akira.island.core.IslandBus
import com.akira.island.core.Notice
import com.akira.island.core.NoticeStyle
import com.akira.island.core.formatDuration
import com.akira.island.core.tr
import com.akira.island.data.SettingsRepo
import com.akira.island.island.Ios
import com.akira.island.island.resolveGeminiPalette

/**
 * «Поставь таймер на 5 минут» от голосового помощника, виджета или другого приложения: если выбрать
 * «Динамический остров», таймер сразу запускается в острове — без «Часов» и без задержки, с его кнопками.
 */
class SetTimerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsRepo.init(this)
        // По правилам Android таймер — от 1 секунды до суток
        val seconds = (intent?.getIntExtra(AlarmClock.EXTRA_LENGTH, 0) ?: 0).coerceAtMost(86_400)
        val label = intent?.getStringExtra(AlarmClock.EXTRA_MESSAGE)?.trim().orEmpty()
        val effectiveSeconds = if (seconds > 0) seconds else SettingsRepo.current.timerMinutes.coerceIn(1, 99) * 60
        if (seconds > 0) Controls.startTimerSeconds(seconds) else Controls.startTimer(SettingsRepo.current.timerMinutes)
        if (SettingsRepo.current.cardGemini) {
            IslandBus.post(
                Notice(
                    title = label.ifBlank { tr("Таймер", "Timer") },
                    state = formatDuration(effectiveSeconds * 1000L),
                    icon = Ios.load(this, R.drawable.ic_gemini),
                    tint = resolveGeminiPalette(this).primary,
                    style = NoticeStyle.PILL,
                ),
            )
        }
        Controls.expand("timer")
        finish()
    }
}
