package com.akira.island.gemini

import android.content.Context
import com.akira.island.core.Controls
import com.akira.island.core.GeminiChatState
import com.akira.island.core.GeminiChatStatus
import com.akira.island.core.IslandBus
import com.akira.island.core.tr
import com.akira.island.data.GeminiTriggerMode
import com.akira.island.data.SettingsRepo
import com.akira.island.security.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

object GeminiController {
    private var streamJob: Job? = null

    fun openChat(focusInput: Boolean = true) {
        val allowFocus = focusInput && !IslandBus.locked.value
        val cur = IslandBus.geminiChat.value
        IslandBus.geminiChat.value = cur.copy(
            active = true,
            inputActive = allowFocus,
            updatedAt = System.currentTimeMillis(),
        )
        Controls.expand("gemini-chat")
    }

    fun submit(context: Context, rawPrompt: String) {
        val clean = rawPrompt.trim()
        if (clean.isEmpty()) return
        val apiKey = SecretStore.loadGeminiApiKey(context)
        if (apiKey.isBlank()) {
            IslandBus.geminiChat.value = IslandBus.geminiChat.value.copy(
                active = true,
                inputActive = false,
                prompt = clean,
                status = GeminiChatStatus.ERROR,
                error = tr(
                    "Добавьте API-ключ Gemini в настройках острова",
                    "Add your Gemini API key in island settings",
                ),
                updatedAt = System.currentTimeMillis(),
            )
            return
        }

        streamJob?.cancel()
        val settings = SettingsRepo.current
        IslandBus.geminiChat.value = GeminiChatState(
            active = true,
            inputActive = false,
            prompt = clean,
            response = "",
            status = GeminiChatStatus.THINKING,
            error = null,
            updatedAt = System.currentTimeMillis(),
        )

        streamJob = IslandBus.scope.launch {
            val acc = StringBuilder()
            try {
                GeminiClient.streamGenerate(
                    apiKey = apiKey,
                    model = settings.geminiModel,
                    prompt = clean,
                    customSystemPrompt = settings.geminiSystemPrompt,
                ) { chunk ->
                    acc.append(chunk)
                    IslandBus.scope.launch {
                        if (IslandBus.geminiChat.value.active) {
                            IslandBus.geminiChat.value = IslandBus.geminiChat.value.copy(
                                response = acc.toString(),
                                status = GeminiChatStatus.STREAMING,
                                updatedAt = System.currentTimeMillis(),
                            )
                        }
                    }
                }
                if (IslandBus.geminiChat.value.active) {
                    val text = acc.toString().trim()
                    IslandBus.geminiChat.value = if (text.isEmpty()) {
                        IslandBus.geminiChat.value.copy(
                            status = GeminiChatStatus.ERROR,
                            error = tr("Пустой ответ от Gemini", "Empty response from Gemini"),
                            updatedAt = System.currentTimeMillis(),
                        )
                    } else {
                        IslandBus.geminiChat.value.copy(
                            response = text,
                            status = GeminiChatStatus.DONE,
                            updatedAt = System.currentTimeMillis(),
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (IslandBus.geminiChat.value.active) {
                    IslandBus.geminiChat.value = IslandBus.geminiChat.value.copy(
                        status = GeminiChatStatus.ERROR,
                        error = e.message?.takeIf { it.isNotBlank() }
                            ?: tr("Не удалось связаться с Gemini", "Couldn't reach Gemini"),
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    fun cancelGeneration() {
        streamJob?.cancel()
        streamJob = null
        val cur = IslandBus.geminiChat.value
        if (!cur.active) return
        val nextStatus = if (cur.response.isNotBlank()) GeminiChatStatus.DONE else GeminiChatStatus.IDLE
        IslandBus.geminiChat.value = cur.copy(
            status = nextStatus,
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun closeInput() {
        val cur = IslandBus.geminiChat.value
        if (cur.inputActive) {
            IslandBus.geminiChat.value = cur.copy(inputActive = false)
        }
    }

    fun clearChat() {
        streamJob?.cancel()
        streamJob = null
        IslandBus.geminiChat.value = GeminiChatState(
            active = true,
            inputActive = !IslandBus.locked.value,
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun dismissChat() {
        streamJob?.cancel()
        streamJob = null
        IslandBus.geminiChat.value = GeminiChatState()
        if (IslandBus.focus.value == "gemini-chat") {
            Controls.collapse()
        }
    }

    fun triggerGemini(context: Context) {
        when (SettingsRepo.current.geminiQuickMode) {
            GeminiTriggerMode.SYSTEM -> Controls.openGemini(context)
            GeminiTriggerMode.EMBEDDED -> openChat(focusInput = true)
            GeminiTriggerMode.AUTO -> {
                if (SecretStore.hasGeminiApiKey(context)) openChat(focusInput = true)
                else Controls.openGemini(context)
            }
        }
    }
}
