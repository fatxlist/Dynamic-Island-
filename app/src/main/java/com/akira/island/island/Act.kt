package com.akira.island.island

import androidx.compose.runtime.Immutable
import com.akira.island.core.AgyAgentState
import com.akira.island.core.AlarmInfo
import com.akira.island.core.InboxItem
import com.akira.island.core.BatteryInfo
import com.akira.island.core.CallInfo
import com.akira.island.core.ChronoInfo
import com.akira.island.core.GeminiLiveState
import com.akira.island.core.GeminiOverlayState
import com.akira.island.core.GeminiTaskState
import com.akira.island.core.LiveInfo
import com.akira.island.core.MediaInfo
import com.akira.island.core.Notice
import com.akira.island.core.PairlyInfo
import com.akira.island.core.PayReady
import com.akira.island.core.ProgressInfo
import com.akira.island.core.StopwatchState
import com.akira.island.core.TimerState
import com.akira.island.core.TorchState

/** То, что сейчас может показывать остров. Короткие (transient) не раскрываются и не уходят в пузырь. */
@Immutable
sealed class Act(val id: String, val transient: Boolean = false) {
    open val pkg: String? get() = null

    @Immutable
    data object Idle : Act("idle")
    @Immutable
    data class HotspotA(val status: com.akira.island.service.HotspotStatus) : Act("hotspot")
    @Immutable
    data class NoticeA(val n: Notice) : Act("notice", transient = true)
    @Immutable
    data class TimerA(val t: TimerState) : Act("timer")
    @Immutable
    data class StopwatchA(val w: StopwatchState) : Act("stopwatch")
    @Immutable
    data class TorchA(val t: TorchState) : Act("torch")
    @Immutable
    data class ChronoA(val c: ChronoInfo) : Act("chrono") {
        override val pkg: String get() = c.pkg
    }
    @Immutable
    data class MediaA(val m: MediaInfo) : Act("media") {
        override val pkg: String get() = m.pkg
    }
    @Immutable
    data class ProgressA(val p: ProgressInfo) : Act("progress") {
        override val pkg: String get() = p.pkg
    }
    @Immutable
    data class CallA(val c: CallInfo) : Act("call") {
        override val pkg: String get() = c.pkg
    }
    @Immutable
    data class LiveA(val l: LiveInfo) : Act("live") {
        override val pkg: String get() = l.pkg
    }
    @Immutable
    data class ChargingA(
        val b: BatteryInfo,
        val waveStartedAt: Long? = null,
        val brief: Boolean = false,
    ) : Act("charging")
    /** Оплата телефоном: ждём терминал. Не раскрывается и не уходит в пузырь */
    @Immutable
    data class PayA(val p: PayReady) : Act("pay", transient = true) {
        override val pkg: String get() = p.pkg
    }
    @Immutable
    data class AlarmA(val a: AlarmInfo) : Act("alarm") {
        override val pkg: String? get() = a.pkg
    }
    /** «История уведомлений»: прочитать позже — значки приложений в капсуле, список при раскрытии */
    @Immutable
    data class InboxA(val items: List<InboxItem>) : Act("inbox")
    @Immutable
    data class GeminiOverlayA(val g: GeminiOverlayState) : Act("gemini-overlay")
    @Immutable
    data class GeminiLiveA(val g: GeminiLiveState) : Act("gemini-live") {
        override val pkg: String get() = g.pkg
    }
    @Immutable
    data class GeminiTaskA(val t: GeminiTaskState) : Act("gemini-task") {
        override val pkg: String get() = t.pkg
    }
    @Immutable
    data class PairlyA(val p: PairlyInfo) : Act("pairly") {
        override val pkg: String get() = p.pkg
    }
    @Immutable
    data class AgyAgentA(val a: AgyAgentState) : Act("agy-agent") {
        override val pkg: String get() = a.pkg
    }
}
