package com.akira.island.service

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import com.akira.island.gemini.IGeminiEvents
import com.akira.island.gemini.IGeminiSource
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.system.exitProcess

internal fun parseVoiceInteractionLogLine(line: String): Int? {
    val l = line.lowercase()
    val hasVoiceContext = "voiceinteraction" in l || "ngavoice" in l || "assistmanager" in l ||
        "assistant" in l || "robin" in l || "gsa" in l
    if (!hasVoiceContext) return null
    val isHide = "hidesession" in l || "hidecurrentsession" in l || "onhide" in l ||
        "closesystemdialogs" in l || "ondestroy" in l ||
        ("delivernewsession" in l && "false" in l)
    if (isHide) return 0
    val isShow = "showsession" in l || "onshow" in l || "startvoiceactivity" in l || "handleshow" in l ||
        (("voiceinteractionmanagerservice" in l || "ngavoiceinteractionsession" in l) && "show" in l)
    return if (isShow) 1 else null
}

/**
 * Optional Shizuku UserService observing system VoiceInteraction transitions and toggling the
 * system assistant overlay. Uses fixed argv ProcessBuilder with no shell interpolation.
 */
@Keep
class GeminiShizukuService(context: Context) : IGeminiSource.Stub() {
    private val callerUid = context.applicationInfo.uid
    private val serial = AtomicLong()
    @Volatile private var reader: java.lang.Process? = null
    @Volatile private var worker: Thread? = null

    private fun checkCaller() {
        check(Binder.getCallingUid() == callerUid || Binder.getCallingUid() == 2000) { "Caller not allowed" }
    }

    @Synchronized
    override fun start(events: IGeminiEvents, userId: Int) {
        checkCaller()
        stopInternal()
        if (Process.myUid() != 2000 || userId != callerUid / 100_000) {
            runCatching { events.onSourceState(2) }
            return
        }
        val token = serial.get()
        val death = IBinder.DeathRecipient { stopInternal() }
        runCatching { events.asBinder().linkToDeath(death, 0) }.onFailure { return }
        worker = Thread({
            try {
                val process = ProcessBuilder(
                    "/system/bin/logcat", "-v", "brief", "-T", "1",
                    "VoiceInteractionManager:D",
                    "VoiceInteractionSession:D",
                    "VoiceInteractionManagerService:D",
                    "AssistManager:D",
                    "*:S",
                ).redirectError(File("/dev/null")).start()
                synchronized(this) {
                    if (serial.get() != token) {
                        process.destroy()
                        return@Thread
                    }
                    reader = process
                }
                events.onSourceState(1)
                process.inputStream.bufferedReader().use { br ->
                    while (serial.get() == token && !Thread.currentThread().isInterrupted) {
                        val line = br.readLine() ?: break
                        val state = parseVoiceInteractionLogLine(line) ?: continue
                        if (serial.get() == token) {
                            events.onSessionState(state, SystemClock.elapsedRealtime())
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                synchronized(this) {
                    if (serial.get() == token) {
                        reader?.destroy()
                        reader = null
                    }
                }
                runCatching { events.asBinder().unlinkToDeath(death, 0) }
                if (serial.get() == token) runCatching { events.onSourceState(3) }
            }
        }, "island-gemini-viss").apply { isDaemon = true; start() }
    }

    override fun showAssistant(): Boolean {
        checkCaller()
        return runFixedCmd("/system/bin/cmd", "voiceinteraction", "show")
    }

    override fun hideAssistant(): Boolean {
        checkCaller()
        return runFixedCmd("/system/bin/cmd", "voiceinteraction", "hide")
    }

    private fun runFixedCmd(vararg argv: String): Boolean {
        if (Process.myUid() != 2000) return false
        val p = runCatching {
            ProcessBuilder(*argv).redirectError(File("/dev/null")).start()
        }.getOrNull() ?: return false
        return try {
            p.waitFor(1500, TimeUnit.MILLISECONDS) && p.exitValue() == 0
        } finally {
            runCatching { p.destroy() }
        }
    }

    @Synchronized
    private fun stopInternal() {
        serial.incrementAndGet()
        runCatching { reader?.destroy() }
        reader = null
        worker?.interrupt()
        worker = null
    }

    override fun stop() {
        checkCaller()
        stopInternal()
    }

    override fun destroy() {
        checkCaller()
        stopInternal()
        exitProcess(0)
    }
}
