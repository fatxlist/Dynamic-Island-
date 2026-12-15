package com.akira.island.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.akira.island.core.Controls
import com.akira.island.core.IslandBus
import com.akira.island.core.tr
import com.akira.island.data.GeminiPowerMode
import com.akira.island.data.SettingsRepo
import com.akira.island.service.GeminiAssistantMonitor
import com.akira.island.service.GeminiShizukuState
import com.akira.island.service.GeminiShizukuStatus
import com.akira.island.ui.ChoiceDialog
import com.akira.island.ui.Group
import com.akira.island.ui.GroupItem
import com.akira.island.ui.GroupToggle
import com.akira.island.ui.Page
import com.akira.island.ui.Pos
import com.akira.island.ui.SectionHeader
import com.akira.island.ui.SettingsDisclosure
import com.akira.island.ui.Tile
import rikka.shizuku.Shizuku

@Composable
fun GeminiScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val s by SettingsRepo.state.collectAsState()
    val service by IslandBus.serviceRunning.collectAsState()
    val shizukuStatus by GeminiShizukuState.status.collectAsState()
    val shizukuRev by GeminiShizukuState.revision.collectAsState()
    var powerModeDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val received = Shizuku.OnBinderReceivedListener { GeminiShizukuState.refresh() }
        val dead = Shizuku.OnBinderDeadListener { GeminiShizukuState.refresh() }
        val result = Shizuku.OnRequestPermissionResultListener { _, _ -> GeminiShizukuState.refresh() }
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(result)
        onDispose {
            Shizuku.removeBinderReceivedListener(received)
            Shizuku.removeBinderDeadListener(dead)
            Shizuku.removeRequestPermissionResultListener(result)
        }
    }

    val access = remember(shizukuRev, shizukuStatus, service, s.geminiShizuku, s.cardGemini) {
        if (s.cardGemini && s.geminiShizuku) GeminiShizukuState.access() else GeminiShizukuStatus.OFF
    }

    val shizukuHint = when {
        !s.cardGemini || !s.geminiShizuku -> tr("Выключено — используются окна и аудиосигналы", "Off — using window and audio signals")
        !service -> tr("Включите службу острова на Главной", "Enable the island service on Home")
        access == GeminiShizukuStatus.SHIZUKU_STOPPED -> tr("Shizuku не запущен", "Shizuku is not running")
        access == GeminiShizukuStatus.PERMISSION_NEEDED -> tr("Требуется разрешение Shizuku", "Shizuku permission required")
        access == GeminiShizukuStatus.BACKEND_UNSUPPORTED -> tr("Нужен Shizuku 13+ в режиме ADB", "Requires Shizuku 13+ in ADB mode")
        shizukuStatus == GeminiShizukuStatus.CONNECTED -> tr("Shizuku подключён · отслеживает VoiceInteraction", "Shizuku connected · tracking VoiceInteraction")
        shizukuStatus == GeminiShizukuStatus.FAILED -> tr("Не удалось подключить службу VoiceInteraction", "Failed to bind VoiceInteraction service")
        else -> tr("Подключение к Shizuku…", "Connecting to Shizuku…")
    }

    Page("Gemini", onBack) {
        Group {
            GroupToggle(
                if (s.cardGemini) Pos.First else Pos.Single,
                Icons.Rounded.AutoAwesome,
                tr("Интеграция Gemini", "Gemini integration"),
                tr("Реакция на кнопку питания, Live-сессии, задачи и быстрые действия без API-ключа", "Power-button activation, Live sessions, tasks and quick actions without an API key"),
                s.cardGemini,
                color = Tile.Blue,
            ) { SettingsRepo.update { copy(cardGemini = it) } }

            SettingsDisclosure(s.cardGemini, s.reduceEffects) {
                GroupToggle(
                    Pos.Middle,
                    Icons.Rounded.NotificationsActive,
                    tr("Реакция на вызов кнопкой питания", "React to power-button activation"),
                    tr("Ореол и капсула при появлении оверлея Gemini", "Aura and capsule when the Gemini overlay appears"),
                    s.geminiPowerReact,
                    color = Tile.Indigo,
                ) { SettingsRepo.update { copy(geminiPowerReact = it) } }

                GroupItem(
                    Pos.Middle,
                    Icons.Rounded.Tune,
                    tr("Стиль реакции", "Reaction style"),
                    s.geminiPowerMode.title,
                    color = Tile.Purple,
                    onClick = { powerModeDialog = true },
                ) { Arrow() }

                GroupToggle(
                    Pos.Middle,
                    Icons.Rounded.GraphicEq,
                    tr("Синхронизация фаз по аудио", "Audio phase sync"),
                    tr("Мгновенное «Слушает / Отвечает» для Live и оверлея", "Instant Listening / Speaking switch for Live & overlay"),
                    s.geminiAudioSync,
                    color = Tile.Teal,
                ) { SettingsRepo.update { copy(geminiAudioSync = it) } }

                GroupToggle(
                    Pos.Middle,
                    Icons.Rounded.Schedule,
                    tr("Фоновые задачи и Audio Overview", "Background tasks & Audio Overview"),
                    tr("Deep Research, генерация, озвучка и напоминания", "Deep Research, media generation, audio overviews & reminders"),
                    s.geminiTasks,
                    color = Tile.Orange,
                ) { SettingsRepo.update { copy(geminiTasks = it) } }

                GroupToggle(
                    Pos.Middle,
                    Icons.Rounded.ChatBubble,
                    tr("Кнопка «В Gemini» в уведомлениях", "\"To Gemini\" button in notifications"),
                    tr("Быстрая пересылка сообщения в приложение Gemini", "Quickly forward message text to the Gemini app"),
                    s.geminiMsgAction,
                    color = Tile.Blue,
                ) { SettingsRepo.update { copy(geminiMsgAction = it) } }

                GroupToggle(
                    Pos.Last,
                    Icons.Rounded.Alarm,
                    tr("Голосовые таймеры Gemini в острове", "Voice timers from Gemini in island"),
                    tr("Подтверждать и запускать таймеры, заданные голосом", "Confirm and run voice-triggered timers in the island"),
                    s.timerFromAssistant,
                    color = Tile.Green,
                ) { SettingsRepo.update { copy(timerFromAssistant = it) } }
            }
        }

        if (s.cardGemini) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        if (!service) {
                            Toast.makeText(context, tr("Включите остров на Главной", "Enable the island on Home"), Toast.LENGTH_SHORT).show()
                        } else {
                            GeminiAssistantMonitor.startPreview()
                        }
                    },
                ) {
                    Text(tr("Тест ореола", "Preview aura"))
                }
                TextButton(
                    onClick = {
                        if (!service) Controls.openGemini(context) else Controls.askGeminiAboutScreen()
                    },
                ) {
                    Text(tr("Спросить про экран", "Ask about screen"))
                }
            }

            SectionHeader(tr("Расширенный режим (Shizuku)", "Enhanced mode (Shizuku)"))
            Group {
                GroupToggle(
                    Pos.Single,
                    Icons.Rounded.Lock,
                    tr("Отслеживание VoiceInteraction", "VoiceInteraction tracking"),
                    tr("Надёжный детект вызова по кнопке питания даже с экрана блокировки и прямой запуск оверлея", "Reliable power-button detection even on lock screen plus direct overlay launch"),
                    s.geminiShizuku,
                    color = Tile.Indigo,
                ) { SettingsRepo.update { copy(geminiShizuku = it) } }
            }
            SettingsHint(shizukuHint)
            if (s.geminiShizuku) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            if (access == GeminiShizukuStatus.PERMISSION_NEEDED) {
                                runCatching { Shizuku.requestPermission(7462) }
                                    .onFailure {
                                        Toast.makeText(context, tr("Shizuku не отвечает", "Shizuku not responding"), Toast.LENGTH_SHORT).show()
                                    }
                            } else {
                                GeminiShizukuState.reconnect()
                            }
                        },
                    ) {
                        Text(if (access == GeminiShizukuStatus.PERMISSION_NEEDED) tr("Дать доступ", "Allow access") else tr("Проверить", "Check"))
                    }
                }
            }

            SettingsHint(
                tr(
                    "Жест «Спросить Gemini про экран» можно назначить в разделе Жесты, а кнопку быстрого доступа — в блоке Быстрые действия.",
                    "You can bind \"Ask Gemini about screen\" in Gestures or add the quick button under Quick actions.",
                ),
            )
        }
    }

    if (powerModeDialog) {
        ChoiceDialog(
            tr("Стиль реакции", "Reaction style"),
            GeminiPowerMode.entries,
            s.geminiPowerMode,
            { it.title },
            { v -> SettingsRepo.update { copy(geminiPowerMode = v) } },
        ) { powerModeDialog = false }
    }
}
