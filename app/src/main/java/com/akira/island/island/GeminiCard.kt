package com.akira.island.island

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akira.island.core.Controls
import com.akira.island.core.GeminiChatState
import com.akira.island.core.GeminiChatStatus
import com.akira.island.core.GeminiLiveState
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.IslandBus
import com.akira.island.core.Tints
import com.akira.island.core.formatDuration
import com.akira.island.core.tr
import com.akira.island.data.IslandSettings
import com.akira.island.gemini.GeminiController
import kotlinx.coroutines.delay

internal val GeminiBlue = Color(0xFF4285F4)
internal val GeminiPurple = Color(0xFF9B72CB)

@Composable
fun GeminiLiveCompact(g: GeminiLiveState, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val paused = g.status == GeminiLiveStatus.PAUSED
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            Icon(Icons.Rounded.AutoAwesome, "Gemini Live", tint = GeminiBlue, modifier = Modifier.size(h * 0.54f))
        },
        right = {
            if (paused) {
                Icon(Ios.pause, tr("Пауза", "Paused"), tint = GeminiPurple, modifier = Modifier.size(h * 0.46f))
            } else {
                Equalizer(GeminiBlue, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiLiveExpanded(g: GeminiLiveState, s: IslandSettings) {
    val context = LocalContext.current
    val now = rememberAlignedWallNow(g.startedAt, countDown = false, active = g.status != GeminiLiveStatus.PAUSED)
    val statusText = when (g.status) {
        GeminiLiveStatus.LISTENING -> tr("Слушает…", "Listening…")
        GeminiLiveStatus.SPEAKING -> tr("Отвечает…", "Speaking…")
        GeminiLiveStatus.PAUSED -> tr("На паузе", "Paused")
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(GeminiBlue.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = GeminiBlue, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold.island,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    g.subtitle.ifBlank { statusText },
                    color = GeminiPurple,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatDuration((now - g.startedAt).coerceAtLeast(0L)),
                color = GeminiBlue,
                fontSize = 16.sp,
                style = Digits,
            )
        }
        Spacer(Modifier.height(14.dp))
        Equalizer(
            color = GeminiBlue,
            playing = g.status != GeminiLiveStatus.PAUSED,
            animate = s.liveEqualizer && !s.reduceEffects,
            modifier = Modifier.fillMaxWidth().height(26.dp),
            bars = 11,
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            g.pauseOrMute?.let { action ->
                PillButton(
                    icon = if (g.status == GeminiLiveStatus.PAUSED) Ios.play else Ios.pause,
                    text = if (g.status == GeminiLiveStatus.PAUSED) tr("Продолжить", "Resume") else tr("Пауза", "Pause"),
                    modifier = Modifier.weight(1f),
                    bg = GeminiBlue.copy(alpha = 0.22f),
                    fg = Color.White,
                    compact = true,
                ) { Controls.send(context, action) }
            }
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = tr("Открыть", "Open"),
                modifier = Modifier.weight(1f),
                compact = true,
            ) {
                if (!Controls.send(context, g.open)) Controls.openGemini(context) else Controls.collapse()
            }
            g.stop?.let { stopAction ->
                PillButton(
                    icon = Ios.stop,
                    text = tr("Завершить", "End"),
                    modifier = Modifier.weight(1f),
                    bg = Tints.Red.copy(alpha = 0.24f),
                    fg = Tints.Red,
                    compact = true,
                ) {
                    Controls.send(context, stopAction)
                    Controls.collapse()
                }
            }
        }
    }
}

@Composable
fun GeminiChatCompact(c: GeminiChatState, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val busy = c.status == GeminiChatStatus.THINKING || c.status == GeminiChatStatus.STREAMING
    CompactRow(
        h, gap, side * 1.5f,
        left = {
            Icon(Icons.Rounded.AutoAwesome, "Gemini", tint = GeminiBlue, modifier = Modifier.size(h * 0.54f))
        },
        right = {
            if (busy) {
                ProgressRing(null, GeminiBlue, Modifier.size(h * 0.5f), stroke = 2.5.dp, animate = !s.reduceEffects)
            } else {
                Text(
                    if (c.status == GeminiChatStatus.DONE) tr("Ответ", "Reply") else "Gemini",
                    color = if (c.status == GeminiChatStatus.ERROR) Tints.Red else GeminiBlue,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold.island,
                    maxLines = 1,
                )
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiChatExpanded(c: GeminiChatState, s: IslandSettings) {
    val context = LocalContext.current
    val locked by IslandBus.locked.collectAsState()
    var draft by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(c.inputActive, locked) {
        if (c.inputActive && !locked) {
            repeat(3) {
                delay(180)
                runCatching { focusRequester.requestFocus() }
                keyboard?.show()
            }
        }
    }

    val busy = c.status == GeminiChatStatus.THINKING || c.status == GeminiChatStatus.STREAMING
    val statusChip = when (c.status) {
        GeminiChatStatus.IDLE -> tr("Готов", "Ready")
        GeminiChatStatus.THINKING -> tr("Думает…", "Thinking…")
        GeminiChatStatus.STREAMING -> tr("Пишет…", "Streaming…")
        GeminiChatStatus.DONE -> tr("Готово", "Done")
        GeminiChatStatus.ERROR -> tr("Ошибка", "Error")
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = GeminiBlue, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Gemini", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold.island)
            Spacer(Modifier.width(8.dp))
            Text(
                statusChip,
                color = if (c.status == GeminiChatStatus.ERROR) Tints.Red else GeminiPurple,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium.island,
                modifier = Modifier.weight(1f),
            )
            RoundButton(Icons.Rounded.OpenInNew, size = 32.dp, iconScale = 0.54f, label = tr("Открыть", "Open")) {
                Controls.openGemini(context)
            }
            Spacer(Modifier.width(6.dp))
            RoundButton(Ios.close, size = 32.dp, iconScale = 0.54f, label = tr("Закрыть", "Close")) {
                GeminiController.dismissChat()
            }
        }

        if (c.prompt.isNotBlank() || c.response.isNotBlank() || c.error != null) {
            Spacer(Modifier.height(10.dp))
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = (s.expandedMaxHeight - 165).coerceIn(80, 260).dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .verticalScroll(scroll)
                    .padding(12.dp),
            ) {
                if (c.prompt.isNotBlank()) {
                    Text(
                        c.prompt,
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                when {
                    c.error != null -> Text(c.error, color = Tints.Red, fontSize = 14.sp)
                    c.response.isNotBlank() -> Text(
                        c.response,
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.clickable {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("Gemini", c.response))
                            Toast.makeText(context, tr("Скопировано", "Copied"), Toast.LENGTH_SHORT).show()
                        },
                    )
                    busy -> Text(tr("Генерирую ответ…", "Generating reply…"), color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp)
                }
            }
            if (c.response.isNotBlank() && !busy) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        icon = Icons.Rounded.AutoAwesome,
                        text = tr("Уточнить", "Follow up"),
                        modifier = Modifier.weight(1f),
                        compact = true,
                    ) {
                        draft = ""
                        GeminiController.openChat(focusInput = true)
                    }
                    PillButton(
                        icon = Ios.refresh,
                        text = tr("Очистить", "Clear"),
                        compact = true,
                    ) {
                        draft = ""
                        GeminiController.clearChat()
                    }
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Спросите что угодно — ответ появится прямо в острове.", "Ask anything — the reply appears right in the island."),
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(10.dp))
        if (locked) {
            Text(
                tr("Разблокируйте телефон для ввода", "Unlock to ask Gemini"),
                color = Tints.Gray,
                fontSize = 13.sp,
            )
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            if (!c.inputActive) GeminiController.openChat(focusInput = true)
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (c.inputActive) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontFamily = IslandType.family),
                            cursorBrush = SolidColor(GeminiBlue),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                val text = draft
                                draft = ""
                                GeminiController.submit(context, text)
                            }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (draft.isEmpty()) {
                                        Text(tr("Спросить Gemini…", "Ask Gemini…"), color = Tints.Gray, fontSize = 15.sp, maxLines = 1)
                                    }
                                    inner()
                                }
                            },
                        )
                    } else {
                        Text(
                            tr("Спросить Gemini…", "Ask Gemini…"),
                            color = Tints.Gray,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (busy) {
                    RoundButton(
                        Ios.stop,
                        size = 40.dp,
                        bg = Tints.Red.copy(alpha = 0.25f),
                        fg = Tints.Red,
                        iconScale = 0.5f,
                    ) { GeminiController.cancelGeneration() }
                } else {
                    val ready = draft.isNotBlank() && c.inputActive
                    RoundButton(
                        Icons.Rounded.Send,
                        size = 40.dp,
                        bg = if (ready) GeminiBlue else GeminiBlue.copy(alpha = 0.35f),
                        fg = Color.White,
                        iconScale = 0.5f,
                    ) {
                        if (!c.inputActive) {
                            GeminiController.openChat(focusInput = true)
                        } else if (draft.isNotBlank()) {
                            val text = draft
                            draft = ""
                            GeminiController.submit(context, text)
                        }
                    }
                }
            }
        }
    }
}
