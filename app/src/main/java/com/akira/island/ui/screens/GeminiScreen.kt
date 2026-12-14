package com.akira.island.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akira.island.core.tr
import com.akira.island.data.GeminiTriggerMode
import com.akira.island.data.SettingsRepo
import com.akira.island.gemini.GeminiController
import com.akira.island.security.SecretStore
import com.akira.island.ui.ChoiceDialog
import com.akira.island.ui.Group
import com.akira.island.ui.GroupItem
import com.akira.island.ui.GroupToggle
import com.akira.island.ui.Page
import com.akira.island.ui.Pos
import com.akira.island.ui.SectionHeader
import com.akira.island.ui.SettingsDisclosure
import com.akira.island.ui.Tile
import com.akira.island.ui.Ui

private val geminiModels = listOf(
    "gemini-2.5-flash",
    "gemini-2.5-flash-lite",
    "gemini-2.5-pro",
)

@Composable
fun GeminiScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val s by SettingsRepo.state.collectAsState()
    var modeDialog by remember { mutableStateOf(false) }
    var modelDialog by remember { mutableStateOf(false) }
    var hasKey by remember { mutableStateOf(SecretStore.hasGeminiApiKey(context)) }
    var apiKeyInput by remember { mutableStateOf("") }
    var maskKey by remember { mutableStateOf(true) }
    var systemPromptInput by remember(s.geminiSystemPrompt) { mutableStateOf(s.geminiSystemPrompt) }

    Page("Gemini", onBack) {
        Group {
            GroupToggle(
                if (s.cardGemini) Pos.First else Pos.Single,
                Icons.Rounded.AutoAwesome,
                tr("Интеграция Gemini", "Gemini integration"),
                tr("Карточка Gemini Live и встроенный чат прямо в острове", "Gemini Live card and embedded chat right inside the island"),
                s.cardGemini,
                color = Tile.Blue,
            ) { SettingsRepo.update { copy(cardGemini = it) } }

            SettingsDisclosure(s.cardGemini, s.reduceEffects) {
                GroupItem(
                    Pos.Middle,
                    Icons.Rounded.Tune,
                    tr("Действие быстрого запуска", "Quick launch behavior"),
                    s.geminiQuickMode.title,
                    color = Tile.Indigo,
                    onClick = { modeDialog = true },
                ) { Arrow() }
                GroupItem(
                    Pos.Middle,
                    Icons.Rounded.AutoAwesome,
                    tr("Модель Gemini", "Gemini model"),
                    s.geminiModel,
                    color = Tile.Purple,
                    onClick = { modelDialog = true },
                ) { Arrow() }
                GroupItem(
                    Pos.Last,
                    Icons.Rounded.ChatBubble,
                    tr("Открыть чат в острове", "Open chat in island"),
                    tr("Быстрая проверка встроенного чата", "Quickly test the embedded island chat"),
                    color = Tile.Teal,
                    onClick = { GeminiController.openChat(focusInput = true) },
                ) { Arrow() }
            }
        }

        SectionHeader(tr("API-ключ Gemini", "Gemini API key"))
        Text(
            if (hasKey) tr("Ключ сохранён в зашифрованном хранилище (Android Keystore)", "Key saved in encrypted storage (Android Keystore)")
            else tr("Ключ не задан — для быстрого запуска откроется системное приложение Gemini", "No key set — quick launch opens the Gemini app"),
            color = Ui.Sub,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            singleLine = true,
            label = { Text(tr("Новый API-ключ (AIza…)", "New API key (AIza…)")) },
            visualTransformation = if (maskKey) PasswordVisualTransformation() else VisualTransformation.None,
            trailingIcon = {
                IconButton(onClick = { maskKey = !maskKey }) {
                    Icon(if (maskKey) Icons.Rounded.Lock else Icons.Rounded.VisibilityOff, null)
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val ok = SecretStore.saveGeminiApiKey(context, apiKeyInput)
                    hasKey = SecretStore.hasGeminiApiKey(context)
                    if (ok) {
                        apiKeyInput = ""
                        Toast.makeText(context, tr("API-ключ сохранён", "API key saved"), Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, tr("Не удалось сохранить ключ", "Failed to save key"), Toast.LENGTH_SHORT).show()
                    }
                },
                enabled = apiKeyInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Ui.Primary, contentColor = Color.White),
                modifier = Modifier.weight(1f),
            ) {
                Text(tr("Сохранить", "Save"))
            }
            if (hasKey) {
                OutlinedButton(
                    onClick = {
                        SecretStore.clearGeminiApiKey(context)
                        hasKey = false
                        apiKeyInput = ""
                        Toast.makeText(context, tr("Ключ удалён", "Key removed"), Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text(tr("Удалить", "Remove"))
                }
            }
        }

        SectionHeader(tr("Системная инструкция", "System prompt"))
        OutlinedTextField(
            value = systemPromptInput,
            onValueChange = {
                systemPromptInput = it.take(500)
                SettingsRepo.update { copy(geminiSystemPrompt = systemPromptInput) }
            },
            label = { Text(tr("Стиль ответов (необязательно)", "Reply style (optional)")) },
            placeholder = { Text(tr("Например: Отвечай в 2–3 предложениях", "e.g. Reply in 2–3 short sentences")) },
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )

        SettingsHint(
            tr(
                "Gemini Live перехватывается автоматически из системного уведомления сессии. Встроенный чат отправляет запросы напрямую в Gemini API по HTTPS с вашим ключом и никогда не сохраняет ключ в настройках или резервных копиях.",
                "Gemini Live is detected automatically from the active session notification. The embedded chat sends requests directly to the Gemini API over HTTPS using your key and never stores the key in settings or backups.",
            ),
        )
    }

    if (modeDialog) {
        ChoiceDialog(
            tr("Действие быстрого запуска", "Quick launch behavior"),
            GeminiTriggerMode.entries,
            s.geminiQuickMode,
            { it.title },
            { v -> SettingsRepo.update { copy(geminiQuickMode = v) } },
        ) { modeDialog = false }
    }

    if (modelDialog) {
        ChoiceDialog(
            tr("Модель Gemini", "Gemini model"),
            geminiModels,
            s.geminiModel,
            { it },
            { v -> SettingsRepo.update { copy(geminiModel = v) } },
        ) { modelDialog = false }
    }
}
