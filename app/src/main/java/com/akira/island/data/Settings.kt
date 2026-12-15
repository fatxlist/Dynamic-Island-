package com.akira.island.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import com.akira.island.core.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/** Сколько раз в секунду рисуются живые украшения: эквалайзер, светящаяся точка. 0 — с частотой экрана */
@Serializable
enum class FxRate(val fps: Int, private val ru: String, private val en: String) {
    ECO(30, "30 кадров — экономнее", "30 fps — saves power"),
    SMOOTH(60, "60 кадров — плавно", "60 fps — smooth"),
    MAX(0, "Как у экрана — до 120", "Screen rate — up to 120"),
    ;

    val title: String get() = tr(ru, en)
}

/** Что видно о песне в свёрнутом острове, кроме обложки и полосок. */
@Serializable
enum class CompactTrackInfo(private val ru: String, private val en: String) {
    NONE("Только обложка", "Artwork only"),
    TITLE("Название", "Title"),
    TITLE_ARTIST("Название и исполнитель", "Title and artist"),
    ;

    val title: String get() = tr(ru, en)
}

/** Какой «винил» у обложки: вращается сама обложка или рисуется настоящая пластинка. */
@Serializable
enum class VinylStyle(private val ru: String, private val en: String) {
    CLASSIC("Вращающаяся обложка", "Spinning artwork"),
    RECORD("Виниловая пластинка", "Vinyl record"),
    ;

    val title: String get() = tr(ru, en)
}

/** Как выглядит раскрытый плеер. */
@Serializable
enum class PlayerStyle(private val ru: String, private val en: String) {
    IOS("Как на iPhone", "Like iPhone"),
    WAVES("Волны", "Waves"),
    ;

    val title: String get() = tr(ru, en)
}

/** Материал острова: обычная заливка, матовое стекло (размытие без бликов) или Liquid Glass. */
@Serializable
enum class IslandMaterial(private val ru: String, private val en: String) {
    PLAIN("Обычная заливка", "Plain fill"),
    FROSTED("Матовое стекло", "Frosted glass"),
    GLASS("Liquid Glass", "Liquid Glass"),
    ;

    val title: String get() = tr(ru, en)
}

@Serializable
enum class ExpandStyle(private val ru: String, private val en: String) {
    FRUIT("Как Фрукт", "Like a Fruit"),
    SPRING("Пружина", "Spring"),
    @SerialName("SMOOTH")
    SOFT("Мягкое раскрытие", "Soft expansion"),
    HYPEROS("Быстрое раскрытие (HyperOS)", "Quick expansion (HyperOS)"),
    INSTANT("Без анимации", "No animation"),
    ;

    val title: String get() = tr(ru, en)
}

@Serializable
enum class Elasticity(private val ru: String, private val en: String, val damping: Float) {
    NONE("Без упругости", "No bounce", 1f),
    LOW("Слабая упругость", "Light bounce", 0.8f),
    MEDIUM("Средняя упругость", "Medium bounce", 0.62f),
    HIGH("Сильная упругость", "Strong bounce", 0.48f),
    ;

    val title: String get() = tr(ru, en)
}

@Serializable
enum class TapAction(private val ru: String, private val en: String) {
    EXPAND("Раскрыть капсулу", "Expand the capsule"),
    OPEN_APP("Открыть приложение", "Open the app"),
    PLAY_PAUSE("Пауза / воспроизведение", "Play / pause"),
    NEXT_TRACK("Следующий трек", "Next track"),
    SCREENSHOT("Скриншот без острова", "Screenshot without the island"),
    NOTHING("Ничего", "Nothing"),
    DISMISS_NOTIFICATION("Удалить уведомление", "Dismiss notification"),
    SCROLL_TOP("Прокрутить наверх", "Scroll to top"),
    LAUNCH_GEMINI("Открыть Gemini", "Open Gemini"),
    ASK_GEMINI_SCREEN("Спросить Gemini про экран", "Ask Gemini about screen"),
    ;

    val title: String get() = tr(ru, en)
}

/** Кнопки раскрытого пустого острова. Подпись на кнопке короче, чем в настройках */
@Serializable
enum class QuickAction(private val ru: String, private val en: String, private val shortRu: String, private val shortEn: String) {
    TIMER("Таймер", "Timer", "Таймер", "Timer"),
    STOPWATCH("Секундомер", "Stopwatch", "Секундомер", "Stopwatch"),
    FLASHLIGHT("Фонарик", "Flashlight", "Фонарик", "Flashlight"),
    SCREENSHOT("Скриншот без острова", "Screenshot without the island", "Скриншот", "Screenshot"),
    CAMERA("Камера", "Camera", "Камера", "Camera"),
    LOCK("Заблокировать экран", "Lock the screen", "Блокировка", "Lock"),
    RINGER("Режим звука", "Sound mode", "Звук", "Sound"),
    DND("Не беспокоить", "Do Not Disturb", "Не беспокоить", "Do Not Disturb"),
    GEMINI("Gemini", "Gemini", "Gemini", "Gemini"),
    GEMINI_SCREEN("Gemini про экран", "Gemini screen", "Экран AI", "Screen AI"),
    ;

    val title: String get() = tr(ru, en)
    val short: String get() = tr(shortRu, shortEn)
}

@Serializable
enum class GeminiPowerMode(private val ru: String, private val en: String) {
    AURA_CAPSULE("Ореол и капсула", "Aura & capsule"),
    AURA_ONLY("Только ореол", "Aura only"),
    HIDE_CLUTTER("Скрыть лишние плашки", "Clear clutter"),
    ;

    val title: String get() = tr(ru, en)
}

/** Откуда берётся цвет кнопок «Ответить», «Пометить прочитанным» и отправки в карточке уведомления. */
@Serializable
enum class AccentMode(private val ru: String, private val en: String, private val hintRu: String, private val hintEn: String) {
    DEFAULT("Сиреневый", "Lavender", "Цвет приложения", "The app's color"),
    SYSTEM("Системный", "System", "Цвет из обоев Android 12+ (Material You)", "From your Android 12+ wallpaper (Material You)"),
    ADAPTIVE("Из аватара", "From the avatar", "Подбирается по аватару или значку приложения", "Matched to the avatar or app icon"),
    CUSTOM("Свой", "Custom", "Любой цвет из набора", "Any color from the palette"),
    ;

    val title: String get() = tr(ru, en)
    val hint: String get() = tr(hintRu, hintEn)
}

/** С какой стороны от капсулы кружок второй активности. */
@Serializable
enum class BubbleSide(private val ru: String, private val en: String) {
    RIGHT("Справа", "On the right"),
    LEFT("Слева", "On the left"),
    ;

    val title: String get() = tr(ru, en)
}

/** Как выглядит уведомление приложения: большая карточка или маленькая пилюля у камеры. */
@Serializable
enum class MessageStyle(private val ru: String, private val en: String, private val hintRu: String, private val hintEn: String) {
    CARD("Карточка", "Card", "Остров раскрывается сверху: аватар, текст и кнопки", "The island opens from the top: avatar, text and buttons"),
    PILL("Пилюля", "Pill", "Небольшая капсула у камеры: имя и одна строка текста", "A small capsule at the camera: the name and one line of text"),
    ICON("Компактный счётчик", "Compact count", "Без текста у камеры; считает текущее уведомление и историю острова. Нажмите, чтобы прочитать", "No text around the camera; counts the current notification and island history. Tap to read"),
    ;

    val title: String get() = tr(ru, en)
    val hint: String get() = tr(hintRu, hintEn)
}

/** Шрифт текста в острове. */
@Serializable
enum class IslandFont(private val ru: String, private val en: String) {
    INTER("Inter — как на iPhone", "Inter — like on iPhone"),
    SYSTEM("Как в системе", "System font"),
    CUSTOM("Свой файл шрифта", "Your own font file"),
    ;

    val title: String get() = tr(ru, en)
}

/** Остров на экране блокировки. */
@Serializable
enum class LockScreenMode(private val ru: String, private val en: String) {
    SHOW("Показывать", "Show"),
    HIDE("Скрывать до разблокировки", "Hide until unlocked"),
    ;

    val title: String get() = tr(ru, en)
}

/** Остров в альбомной ориентации (игры, видео). */
@Serializable
enum class LandscapeMode(private val ru: String, private val en: String, private val hintRu: String, private val hintEn: String) {
    HIDE("Скрывать", "Hide", "Не мешает играм и видео", "Stays out of games and videos"),
    CAMERA("У камеры", "At the camera",
        "Остров остаётся над камерой, как на iPhone: повёрнут вместе с телефоном и не уезжает",
        "The island stays over the camera like on iPhone: it turns with the phone and doesn't move"),
    TOP("Сверху по центру", "Top center", "Посередине верхнего края экрана", "In the middle of the top edge of the screen"),
    ;

    val title: String get() = tr(ru, en)
    val hint: String get() = tr(hintRu, hintEn)
}

/** Правило для уведомлений одного приложения. */
@Serializable
enum class AppRule { ALWAYS, NEVER }

@Serializable
enum class MessageIconMode(private val ru: String, private val en: String) {
    DEFAULT("Аватар", "Avatar"), APP("Значок приложения", "App icon"), NONE("Без значка", "No icon");
    val title: String get() = tr(ru, en)
}

@Serializable
enum class MessageIconPosition(private val ru: String, private val en: String) {
    LEFT("Слева", "On the left"),
    CENTER("По центру под камерой", "Centered below the camera"),
    RIGHT("Справа", "On the right"),
    ;

    val title: String get() = tr(ru, en)
}

/**
 * Язык приложения и острова. «Как в системе» — язык телефона, если он есть в приложении, иначе английский.
 * Названия языков — на самих языках, чтобы свой язык нашёлся, даже если сейчас выбран непонятный.
 */
@Serializable
enum class AppLanguage(val code: String) {
    SYSTEM(""), RU("ru"), EN("en"), ID("id"), PT("pt"), KK("kk"), FR("fr"), ES("es"), TR("tr"), UK("uk");

    val title: String
        get() = when (this) {
            SYSTEM -> tr("Как в системе", "System default")
            RU -> "Русский"
            EN -> "English"
            ID -> "Bahasa Indonesia"
            PT -> "Português (Brasil)"
            KK -> "Қазақ тілі"
            FR -> "Français"
            ES -> "Español"
            TR -> "Türkçe"
            UK -> "Українська"
        }
}

@Immutable
@Serializable
data class IslandSettings(
    val enabled: Boolean = true,
    /** Язык приложения и острова */
    val language: AppLanguage = AppLanguage.SYSTEM,

    // Динамические карточки
    val cardMedia: Boolean = true,
    val cardTorch: Boolean = true,
    val cardProgress: Boolean = true,
    val showNetworkRate: Boolean = false,
    val cardTimer: Boolean = true,
    val cardRecording: Boolean = true,
    val cardCharging: Boolean = true,
    val cardCall: Boolean = true,
    val cardMessages: Boolean = true,
    /** Кнопки «Ответить» и «Пометить прочитанным» в карточке уведомления */
    val msgActions: Boolean = true,
    /** Навигация, такси и доставка — «живые активности» из постоянных уведомлений */
    val cardLive: Boolean = true,
    /** Интеграция с Gemini (Live-сессии, оверлей по кнопке питания, задачи) */
    val cardGemini: Boolean = true,
    val geminiPowerReact: Boolean = true,
    val geminiPowerMode: GeminiPowerMode = GeminiPowerMode.AURA_CAPSULE,
    val geminiAudioSync: Boolean = true,
    val geminiTasks: Boolean = true,
    val geminiMsgAction: Boolean = true,
    val geminiShizuku: Boolean = false,
    /** Интеграция с Pairly (расписание пар) */
    val cardPairly: Boolean = true,
    /** Интеграция с Antigravity (Agy) */
    val cardAgy: Boolean = true,
    /** Будильник: за 12 часов до него — время подъёма и сколько осталось спать */
    val cardAlarm: Boolean = true,
    /** Кнопки острова для таймера «Часов» нажимают кнопки самих «Часов» (без уведомлений — открывая их на миг) */
    val clockAutoTap: Boolean = true,
    /** «Поставь таймер» от помощника и виджетов можно отдать острову */
    val timerFromAssistant: Boolean = true,
    /** Звонит таймер, будильник или входящий вызов — остров включает экран и не даёт ему погаснуть */
    val wakeForAlerts: Boolean = true,
    /** Особые песни остров встречает эффектами в такт музыке */
    val easterEggs: Boolean = true,

    // События
    val evCharging: Boolean = true,
    val evLowBattery: Boolean = true,
    val evWifi: Boolean = true,
    val evHeadset: Boolean = true,
    val evAirplane: Boolean = true,
    val evRinger: Boolean = true,
    val evBrightness: Boolean = true,
    val evUsb: Boolean = true,
    val evUnlock: Boolean = false,
    /** Optional, verified face unlock only. Never falls back to a generic unlock event. */
    val faceUnlockOnly: Boolean = false,
    /** На экране блокировки в капсуле замок; после разблокировки он уходит */
    val evLock: Boolean = true,
    val evDnd: Boolean = true,
    /** Экран оплаты телефоном (T-Pay, SberPay, Mir Pay, Google Кошелёк…) — «Оплата · К терминалу» */
    val evPayReady: Boolean = true,
    /** «К терминалу» сразу при открытии банка или кошелька, а не только на экране оплаты телефоном */
    val payHintOnOpen: Boolean = false,
    /** Пришло уведомление об оплате — «Оплачено» с галочкой */
    val evPaySuccess: Boolean = true,
    /** Поставили будильник — плашка со временем подъёма */
    val evAlarmSet: Boolean = true,

    // Размер и положение, dp. По умолчанию подогнано 1:1 под iPhone / islandcn и вырез Pixel 10 (frankel)
    val width: Int = 120,
    val height: Int = 37,
    val offsetX: Int = 0,
    val offsetY: Int = 10,
    /** Independent edge trim for waterdrop cutouts; old notch placements retain their zero offset. */
    val notchOffsetY: Int = 0,
    /**
     * «Как вырез»: остров прилегает к верхнему краю экрана, верх у него прямой — для телефонов с каплей
     * (waterdrop): капсула закрывает вырез и растёт из него вниз. Отступ сверху тогда не нужен.
     */
    val notch: Boolean = false,
    /** Свободное место над камерой посередине капсулы, куда не заходит содержимое */
    val cameraGap: Int = 36,
    /** Насколько капсула с активностью (музыка, таймер, зарядка) толще пустой */
    val activeExtra: Int = 0,
    /** На сколько свёрнутая капсула с активностью (навигатор, фонарик, музыка) шире спокойной; 0 — такая же */
    val activeWidth: Int = 56,
    // Нет в старых настройках → 1, тогда размеры переносятся на новые
    val layoutVersion: Int = 6,

    // Цвета
    val color: Long = 0xFF000000,
    val outline: Boolean = false,
    val outlineColor: Long = 0xFF3A3A40,
    val outlineWidth: Float = 1f,
    val outlineFromArt: Boolean = true,
    val shadow: Boolean = true,

    // Цвет кнопок в карточке уведомления
    val accentMode: AccentMode = AccentMode.DEFAULT,
    val accentColor: Long = 0xFF0A84FF,
    val textColorEnabled: Boolean = false,
    val textColor: Long = 0xFFFFFFFF,

    // Обновления из GitHub Releases
    val autoUpdateCheck: Boolean = true,
    /** Версия, от которой отказались, — про неё больше не напоминаем */
    val skippedVersion: String = "",
    /** Версия, для которой уже показали «Что нового» */
    val lastSeenVersion: String = "",
    val lastUpdateCheck: Long = 0,
    /** Какую версию остров уже видел: после обновления он один раз показывает «Обновлено» */
    val islandVersion: String = "",

    // Liquid Glass: полупрозрачное стекло с бликами вместо чёрной заливки. По умолчанию выключено
    val liquidGlass: Boolean = false,
    val frostedGlass: Boolean = false,
    val glassOpacity: Int = 68,
    val glassBlurStrength: Int = 50,
    val backdropBlur: Boolean = false,

    // Анимации
    val expandStyle: ExpandStyle = ExpandStyle.FRUIT,
    val durationPercent: Int = 35,
    /**
     * «Жидкое раскрытие» («Оформление»): содержимое растёт вместе с островом и проявляется из размытия.
     * Длительность и упругость те же, что без него. Выключено — прежнее перетекание
     */
    val liquidExpand: Boolean = true,
    /** Слабая упругость: с сильной остров, как писали в комментариях, слишком «прыгает» */
    val elasticity: Elasticity = Elasticity.LOW,
    val reduceEffects: Boolean = false,
    val haptics: Boolean = true,

    // Эффекты — каждый можно выключить отдельно; «Уменьшить эффекты» выключает их все
    /** Содержимое острова перетекает с размытием (Android 12+) */
    val fxBlur: Boolean = true,
    /** Полоски эквалайзера пляшут под музыку; выключено — стоят ровно, так экономнее */
    val fxEqualizer: Boolean = true,
    /** Загружать метки ударов из каталога для текущей записи. */
    val trackRhythmEqualizer: Boolean = false,
    /** Частота кадров эквалайзера и свечения: 60 — плавно и вдвое легче, чем 120 у экрана */
    val fxRate: FxRate = FxRate.SMOOTH,
    /** Мягкое свечение цвета обложки вокруг острова, пока играет музыка */
    val fxGlow: Boolean = false,
    val glowStrength: Int = 50,
    val glowSpread: Int = 10,
    val glowSoftness: Int = 50,
    val glowPulse: Boolean = false,
    val glowCustomColor: Boolean = false,
    val glowAmbient: Boolean = false,
    val glowColor: Long = 0xFFBF5AF2,
    val glowBalance: Boolean = false,
    /** Волны NFC вокруг острова, пока ждём терминал, и вспышка с искрами, когда оплата прошла */
    val fxPay: Boolean = true,
    /** Капсула вздрагивает при смене режима звука, колокольчик звонящего таймера качается */
    val fxShake: Boolean = true,
    /** В режиме энергосбережения Android остров обходится без живых эффектов. По умолчанию выключено */
    val batterySaver: Boolean = false,

    // Жесты
    val tapAction: TapAction = TapAction.OPEN_APP,
    val doubleTapAction: TapAction = TapAction.NOTHING,
    val longPressAction: TapAction = TapAction.EXPAND,
    val swipeTracks: Boolean = true,
    val swipeExpand: Boolean = true,

    // Текст песен
    val lyricsEnabled: Boolean = true,
    val lyricsScroll: Boolean = false,
    val lyricsHideNotFound: Boolean = false,

    // Поведение
    val hideIdle: Boolean = false,
    /** Hide an inactive empty capsule after this many seconds; 0 disables the timer. */
    val idleHideSec: Int = 0,
    val hideInLandscape: Boolean = true,
    val hideWhenPlayerOpen: Boolean = true,
    /** «По расписанию»: остров виден только с [scheduleFrom] до [scheduleTo] часов (можно через полночь) */
    val scheduleOn: Boolean = false,
    val scheduleFrom: Int = 10,
    val scheduleTo: Int = 23,
    val noticeDurationMs: Int = 2500,
    val timerMinutes: Int = 5,
    /** Через сколько секунд без касаний раскрытый остров сворачивается сам; 0 — не сворачивается */
    val autoCollapseSec: Int = 0,
    /** Вторая активность — кружком рядом с капсулой, как на iPhone */
    val bubble: Boolean = true,
    /** Нажатие на пустой остров раскрывает его: часы, заряд и [quickActions] */
    val idleExpand: Boolean = true,
    /** Кнопки раскрытого пустого острова; пусто — только часы и заряд */
    val quickActions: List<QuickAction> = listOf(QuickAction.TIMER, QuickAction.STOPWATCH, QuickAction.FLASHLIGHT),
    /** «Не выгружать остров»: служба с тихим уведомлением, чтобы остров не закрывался вместе с недавними */
    val keepAlive: Boolean = false,
    /** Сколько строк текста видно в карточке уведомления */
    val msgLines: Int = 3,
    /** Уведомления приложения, которое сейчас открыто, тоже приходят в остров */
    val msgInApp: Boolean = false,
    /** Мессенджеры, чьи сообщения уже были в острове, и канал их уведомлений — для «Системных плашек» */
    val msgChannels: Map<String, String> = emptyMap(),
    /** Подсказку «Уведомления приходят дважды?» на главной убрали */
    val bannerHintHidden: Boolean = false,

    // 1.7 — по просьбам из комментариев
    /** Непрозрачность заливки острова, %: 100 — сплошной цвет, меньше — сквозь остров видно, что под ним */
    val islandOpacity: Int = 100,
    /** Ширина раскрытого острова, плашек и уведомлений, % от обычной (почти во всю ширину экрана) */
    val expandedWidthPercent: Int = 100,
    /** Размер текста и значков в раскрытом острове и в уведомлениях, % */
    val contentScale: Int = 100,
    /** С какой стороны от капсулы кружок второй активности */
    val bubbleSide: BubbleSide = BubbleSide.RIGHT,
    /** Вид уведомлений приложений */
    val messageStyle: MessageStyle = MessageStyle.CARD,
    /** Шрифт острова; у [IslandFont.CUSTOM] — файл, выбранный в «Шрифте» */
    val islandFont: IslandFont = IslandFont.INTER,
    /** Название своего шрифта — чтобы показать его в настройках */
    val customFontName: String = "",
    /** Файл своего шрифта в личной папке приложения: у каждого выбора своё имя, чтобы новый шрифт не путался со старым */
    val customFontFile: String = "",
    /** Толщина текста острова: -1 тоньше, 0 как задумано, 1 и 2 — жирнее */
    val fontWeightShift: Int = 0,
    /** Задержка перед появлением события в острове, мс */
    val noticeDelayMs: Int = 0,
    /** Сколько видно уведомление приложения: 0 — как события (с запасом на чтение), -1 — пока не смахнут, иначе секунды */
    val messageSeconds: Int = 0,
    /** Повторы — то же самое сообщение того же приложения ещё раз — не показываются */
    val msgDedupe: Boolean = true,
    /**
     * «История уведомлений»: после плашки уведомление ждёт в острове столько минут — значки приложений в капсуле,
     * список при раскрытии. 0 — выключено, -1 — пока не прочитаете или не очистите
     */
    val historyMinutes: Int = 0,
    /** Показывать и тихие уведомления — те, что система не показывает всплывающими (как у Snapchat и многих приложений) */
    val msgQuiet: Boolean = false,
    /** Свои правила приложений: всегда показывать или никогда */
    val msgAppRules: Map<String, AppRule> = emptyMap(),
    /** Остров на экране блокировки */
    val lockScreen: LockScreenMode = LockScreenMode.SHOW,
    /** Остров в альбомной ориентации; заменяет «Скрывать в альбомной ориентации» */
    val landscape: LandscapeMode = LandscapeMode.HIDE,
    /** Зарядка — короткий индикатор в капсуле при подключении питания */
    val chargingBrief: Boolean = false,

    // Optional presentation controls. Defaults preserve the existing 1.7 layout.
    val idleClockBattery: Boolean = false,
    val preferMusic: Boolean = false,
    val keepExpandedOnOutsideTouch: Boolean = false,
    val adaptiveChargeEta: Boolean = false,
    val showAlarmCreator: Boolean = false,
    val showPlayerBattery: Boolean = false,
    val swipeActivities: Boolean = false,
    val vinylArt: Boolean = false,
    val vinylStyle: VinylStyle = VinylStyle.CLASSIC,
    val playerStyle: PlayerStyle = PlayerStyle.IOS,
    val compactTrackInfo: CompactTrackInfo = CompactTrackInfo.NONE,
    val compactMediaMaxWidth: Int = 0,
    val expandBelowStatusBar: Boolean = false,
    val bubbleGestures: Boolean = false,
    val hideWhenSourceOpen: Boolean = false,
    val collapseOnShade: Boolean = true,
    val hideOnAod: Boolean = false,
    val hideWhileRecording: Boolean = false,
    val evVpn: Boolean = false,
    val evHotspot: Boolean = false,
    val evDebugging: Boolean = false,
    /** -1 preserves the automatic capsule/card radius. */
    val cornerRadius: Int = -1,
    val notchTopRadius: Int = 0,
    val expandedCornerRadius: Int = -1,
    /** Scrollable content limit, in dp; constrained to the screen by the renderer. */
    val expandedMaxHeight: Int = 480,
    val expandedColorEnabled: Boolean = false,
    val expandedColor: Long = 0xFF000000,
    val expandedOutlineColor: Long = 0xFF3A3A40,
    /** -1 inherits the capsule outline. */
    val expandedOutlineWidth: Float = -1f,
    val expandedOutlineOpacity: Int = 100,
    val outlineOpacity: Int = 100,
    /** Per-edge widths; negative values inherit the corresponding uniform outline width. */
    val outlineTopWidth: Float = -1f,
    val outlineRightWidth: Float = -1f,
    val outlineBottomWidth: Float = -1f,
    val outlineLeftWidth: Float = -1f,
    val expandedOutlineTopWidth: Float = -1f,
    val expandedOutlineRightWidth: Float = -1f,
    val expandedOutlineBottomWidth: Float = -1f,
    val expandedOutlineLeftWidth: Float = -1f,

    val bottomGradient: Int = 0,
    val messageIconMode: MessageIconMode = MessageIconMode.DEFAULT,
    /** Kept for settings saved before the three-position choice was added. */
    val messageIconRight: Boolean = false,
    /** Null inherits the saved left/right choice without changing existing notification layouts. */
    val messageIconPosition: MessageIconPosition? = null,
    val batteryPercentOnly: Boolean = false,
    val liveBanner: Boolean = true,
    val actionColorEnabled: Boolean = false,
    val actionColor: Long = 0xFFC6C3F7,

    val mediaOnlySelectedApps: Boolean = false,
    val mediaAllowedApps: Set<String> = emptySet(),
    val idleNetworkRate: Boolean = false,
    val playerGradient: Boolean = false,

    // Tenths of a dp. Null preserves the whole-dp values saved by earlier versions.
    val fineWidth: Int? = null,
    val fineHeight: Int? = null,
    val sizeCenterRemainder: Int = 0,
    val fineOffsetX: Int? = null,
    val fineOffsetY: Int? = null,
    val fineNotchOffsetY: Int? = null,

) {
    val notificationIconPosition: MessageIconPosition
        get() = messageIconPosition ?: if (messageIconRight) MessageIconPosition.RIGHT else MessageIconPosition.LEFT

    fun withMessageIconPosition(position: MessageIconPosition): IslandSettings = copy(
        messageIconPosition = position,
        messageIconRight = position == MessageIconPosition.RIGHT,
    )

    /** С «Экономией заряда» в энергосбережении Android — как с «Уменьшить эффекты» */
    fun forPowerSave(on: Boolean): IslandSettings = if (on && batterySaver && !reduceEffects) copy(reduceEffects = true) else this

    /** Сейчас часы работы острова: расписание выключено или час [hour] внутри него (22–7 — через полночь) */
    fun inSchedule(hour: Int): Boolean = when {
        !scheduleOn || scheduleFrom == scheduleTo -> true
        scheduleFrom < scheduleTo -> hour in scheduleFrom until scheduleTo
        else -> hour >= scheduleFrom || hour < scheduleTo
    }

    /** Отступ острова сверху: у «Как вырез» остров начинается от самого края экрана */
    val widthDp: Float get() = fineWidth?.coerceIn(500, 4000)?.div(10f) ?: width.toFloat()
    val heightDp: Float get() = fineHeight?.coerceIn(180, 900)?.div(10f) ?: height.toFloat()
    val offsetXDp: Float get() = fineOffsetX?.coerceIn(-2000, 2000)?.div(10f) ?: offsetX.toFloat()
    val topOffsetDp: Float get() = if (notch) {
        fineNotchOffsetY?.coerceIn(-100, 300)?.div(10f) ?: notchOffsetY.coerceIn(-10, 30).toFloat()
    } else {
        fineOffsetY?.let { fine ->
            val top = fine.coerceIn(-100, 1200)
            (2 * top + sizeCenterRemainder.coerceIn(0, 1)).coerceAtMost(2400) / 20f
        } ?: offsetY.toFloat()
    }
    val topOffset: Int get() = kotlin.math.round(topOffsetDp).toInt()

    /** Выбранный материал острова: обычная заливка, матовое стекло или Liquid Glass. */
    val material: IslandMaterial get() = when {
        liquidGlass -> IslandMaterial.GLASS
        frostedGlass -> IslandMaterial.FROSTED
        else -> IslandMaterial.PLAIN
    }

    /** Есть ли у материала живое размытие фона (матовое стекло или Liquid Glass). */
    val usesBackdropBlur: Boolean get() = liquidGlass || frostedGlass

    fun withMaterial(m: IslandMaterial): IslandSettings = copy(
        liquidGlass = m == IslandMaterial.GLASS,
        frostedGlass = m == IslandMaterial.FROSTED,
    )

    /** Пляшет ли эквалайзер */
    val liveEqualizer: Boolean get() = fxEqualizer && !reduceEffects
}

private val legacyEventPairs = mapOf(
    "evCharging" to ("evChargeStart" to "evChargeStop"),
    "evWifi" to ("evWifiOn" to "evWifiOff"),
    "evHeadset" to ("evHeadsetOn" to "evHeadsetOff"),
    "evAirplane" to ("evAirplaneOn" to "evAirplaneOff"),
    "evUsb" to ("evUsbOn" to "evUsbOff"),
)

private val legacyEventKeys = arrayOf(
    "\"evChargeStart\"", "\"evChargeStop\"", "\"evWifiOn\"", "\"evWifiOff\"",
    "\"evHeadsetOn\"", "\"evHeadsetOff\"", "\"evAirplaneOn\"", "\"evAirplaneOff\"",
    "\"evUsbOn\"", "\"evUsbOff\"",
)

internal fun Json.decodeIslandSettings(raw: String): IslandSettings {
    if (legacyEventKeys.none { it in raw }) {
        return decodeFromString(IslandSettings.serializer(), raw)
    }
    val saved = parseToJsonElement(raw).jsonObject
    fun oldToggle(key: String) = (saved[key] as? JsonPrimitive)?.booleanOrNull ?: true
    val settings = buildJsonObject {
        saved.forEach { (key, value) -> put(key, value) }
        for ((key, pair) in legacyEventPairs) {
            val (on, off) = pair
            if (key !in saved && (on in saved || off in saved)) {
                put(key, JsonPrimitive(oldToggle(on) || oldToggle(off)))
            }
        }
    }
    return decodeFromJsonElement(settings)
}

object SettingsRepo {
    private const val KEY = "settings_v1"
    private const val SETUP_PENDING = "setup_pending"
    private const val PERSIST_DEBOUNCE_MS = 250L
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val writeLock = Any()
    private var persistJob: Job? = null
    @Volatile private var dirtySnapshot: IslandSettings? = null
    private var prefs: SharedPreferences? = null

    /** Настройки уже были сохранены до этого запуска: значит, это обновление, а не первая установка. */
    var hadSavedSettings = false
        private set
    private val _state = MutableStateFlow(IslandSettings())
    val state: StateFlow<IslandSettings> = _state.asStateFlow()
    val current: IslandSettings get() = _state.value
    internal val featureDiscovery = FeatureDiscovery()
    val setupPending: Boolean get() = prefs?.getBoolean(SETUP_PENDING, false) == true

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = p
        featureDiscovery.load(p)
        hadSavedSettings = p.contains(KEY)
        if (!hadSavedSettings) p.edit().putBoolean(SETUP_PENDING, true).apply()
        p.getString(KEY, null)?.let { raw ->
            runCatching { json.decodeIslandSettings(raw) }.onSuccess { _state.value = it }
        }
        // 1.1 и раньше: размеры по умолчанию были меньше, чем у iPhone — переносим, если их не трогали
        val cur = _state.value
        // 1.4: автоподгонка могла выставить странный вырез камеры — возвращаем по умолчанию
        if (cur.layoutVersion in 2..2) update { copy(cameraGap = IslandSettings().cameraGap, layoutVersion = 3) }
        if (cur.layoutVersion < 2) {
            update {
                copy(
                    width = if (width == 96) 126 else width,
                    height = if (height == 34) 37 else height,
                    offsetY = if (offsetY == 8) 11 else offsetY,
                    layoutVersion = 3,
                )
            }
        }
        // 1.6.2: прежний размер iPhone 126×37 на Android велик — если его не меняли, ставим новый, поменьше
        if (current.layoutVersion < 4) {
            val d = IslandSettings()
            update {
                val old = width == 126 && height == 37
                copy(
                    width = if (old) d.width else width,
                    height = if (old) d.height else height,
                    activeWidth = if (old && activeWidth == 48) d.activeWidth else activeWidth,
                    // Сильная упругость была по умолчанию — переходим на новую, мягче
                    elasticity = if (elasticity == Elasticity.HIGH) d.elasticity else elasticity,
                    layoutVersion = 4,
                )
            }
        }
        migrateTo5()
        migrateTo6()
    }

    fun finishSetup(version: String) {
        val completed: IslandSettings
        synchronized(writeLock) {
            persistJob?.cancel()
            persistJob = null
            dirtySnapshot = null
            completed = current.copy(lastSeenVersion = version)
            _state.value = completed
        }
        prefs?.edit()?.putString(KEY, json.encodeToString(completed))?.remove(SETUP_PENDING)?.apply()
    }

    /**
     * 1.7: вместо «Скрывать в альбомной ориентации» — выбор из трёх. Выключенное скрытие было островом
     * сверху по центру — так и остаётся.
     */
    private fun migrateTo5() {
        if (current.layoutVersion >= 5) return
        update { copy(landscape = if (hideInLandscape) LandscapeMode.HIDE else LandscapeMode.TOP, layoutVersion = 5) }
    }

    /** Upgrade untouched v4/v5 defaults to 1:1 iPhone / islandcn & Pixel 10 dimensions. */
    private fun migrateTo6() {
        if (current.layoutVersion >= 6) return
        val d = IslandSettings()
        update {
            val untouchedSize = width == 104 && height == 31 && fineWidth == null && fineHeight == null
            copy(
                width = if (untouchedSize) d.width else width,
                height = if (untouchedSize) d.height else height,
                offsetY = if (untouchedSize && offsetY == 11) d.offsetY else offsetY,
                cameraGap = if (untouchedSize && cameraGap == 34) d.cameraGap else cameraGap,
                activeExtra = if (untouchedSize && activeExtra == 6) d.activeExtra else activeExtra,
                activeWidth = if (untouchedSize && activeWidth == 40) d.activeWidth else activeWidth,
                shadow = if (untouchedSize && !outline) d.shadow else shadow,
                playerGradient = if (untouchedSize) d.playerGradient else playerGradient,
                layoutVersion = 6,
            )
        }
    }

    fun update(block: IslandSettings.() -> IslandSettings) {
        val shouldPersist = synchronized(writeLock) {
            val prev = _state.value
            val next = prev.block()
            if (next == prev) return
            _state.value = next
            if (prefs != null) {
                dirtySnapshot = next
                true
            } else false
        }
        if (shouldPersist) schedulePersist()
    }

    private fun schedulePersist() {
        synchronized(writeLock) {
            persistJob?.cancel()
            persistJob = persistScope.launch {
                delay(PERSIST_DEBOUNCE_MS)
                writePending()
            }
        }
    }

    private fun writePending() {
        val snapshot: IslandSettings
        val target: SharedPreferences
        synchronized(writeLock) {
            snapshot = dirtySnapshot ?: return
            target = prefs ?: return
            dirtySnapshot = null
        }
        target.edit().putString(KEY, json.encodeToString(snapshot)).apply()
    }

    fun flush() {
        val snapshot: IslandSettings
        val target: SharedPreferences
        synchronized(writeLock) {
            persistJob?.cancel()
            persistJob = null
            snapshot = dirtySnapshot ?: return
            target = prefs ?: return
            dirtySnapshot = null
        }
        target.edit().putString(KEY, json.encodeToString(snapshot)).apply()
    }

    fun reset() = update { IslandSettings() }

    fun resetAnimations() = update {
        val d = IslandSettings()
        copy(
            expandStyle = d.expandStyle,
            durationPercent = d.durationPercent,
            liquidExpand = d.liquidExpand,
            elasticity = d.elasticity,
            reduceEffects = d.reduceEffects,
        )
    }

    fun resetEffects() = update {
        val d = IslandSettings()
        copy(
            fxBlur = d.fxBlur, fxEqualizer = d.fxEqualizer, trackRhythmEqualizer = d.trackRhythmEqualizer, fxRate = d.fxRate, fxGlow = d.fxGlow, fxPay = d.fxPay,
            fxShake = d.fxShake, batterySaver = d.batterySaver, backdropBlur = d.backdropBlur,
            glowStrength = d.glowStrength, glowSpread = d.glowSpread, glowSoftness = d.glowSoftness,
            glowPulse = d.glowPulse, glowCustomColor = d.glowCustomColor, glowAmbient = d.glowAmbient,
            glowBalance = d.glowBalance, glowColor = d.glowColor,
        )
    }
}

/** Preserve the capsule center in half-tenths, including when height changes by an odd number of steps. */
internal fun IslandSettings.withCalibrationHeight(value: Int): IslandSettings {
    val next = value.coerceIn(180, 900)
    val resized = copy(height = next / 10, fineHeight = next)
    val currentHeight = (heightDp * 10).roundToInt()
    if (notch || next == currentHeight) return resized
    val currentTop = (topOffsetDp * 20).roundToInt()
    val nextTop = (currentTop + currentHeight - next).coerceIn(-200, 2400)
    val top = Math.floorDiv(nextTop, 2)
    return resized.copy(offsetY = top / 10, fineOffsetY = top, sizeCenterRemainder = nextTop - 2 * top)
}

internal fun IslandSettings.fittedToCutout(
    cutoutLeftPx: Int,
    cutoutTopPx: Int,
    cutoutRightPx: Int,
    cutoutBottomPx: Int,
    screenWidthPx: Int,
    density: Float,
): IslandSettings {
    if (density <= 0f || screenWidthPx <= 0 || cutoutRightPx <= cutoutLeftPx || cutoutBottomPx <= cutoutTopPx) return this
    val cwDp = (cutoutRightPx - cutoutLeftPx) / density
    val chDp = (cutoutBottomPx - cutoutTopPx) / density
    val centerOffsetDp = ((cutoutLeftPx + cutoutRightPx) / 2f - screenWidthPx / 2f) / density
    val targetHeightDp = maxOf(36.8f, chDp + 4f).coerceIn(36.8f, 44f)
    val topCenterDp = if (cutoutTopPx <= 0) {
        (cutoutBottomPx / density - cwDp / 2f).coerceAtLeast(chDp / 2f)
    } else {
        (cutoutTopPx + cutoutBottomPx) / 2f / density
    }
    val targetTopDp = (topCenterDp - targetHeightDp / 2f).coerceIn(0f, 80f)
    val targetWidthDp = maxOf(120f, cwDp * 3.8f).coerceIn(104f, 160f)
    val fineW = (targetWidthDp * 10f).roundToInt().coerceIn(500, 4000)
    val fineH = (targetHeightDp * 10f).roundToInt().coerceIn(180, 900)
    val fineX = (centerOffsetDp * 10f).roundToInt().coerceIn(-2000, 2000)
    val fineY = (targetTopDp * 10f).roundToInt().coerceIn(-100, 1200)
    val gap = (cwDp + 8f).roundToInt().coerceIn(24, 56)
    return copy(
        notch = false,
        width = fineW / 10, fineWidth = fineW,
        height = fineH / 10, fineHeight = fineH,
        offsetX = fineX / 10, fineOffsetX = fineX,
        offsetY = fineY / 10, fineOffsetY = fineY,
        sizeCenterRemainder = 0,
        cameraGap = gap,
    )
}
