package com.akira.island.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.MediaSession
import android.service.notification.StatusBarNotification
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette
import com.akira.island.core.Controls
import com.akira.island.core.GeminiTaskKind
import com.akira.island.core.GeminiTaskState
import com.akira.island.core.isPlaybackLoading
import com.akira.island.core.IslandBus
import com.akira.island.core.Lyrics
import com.akira.island.core.LyricsStatus
import com.akira.island.core.MediaInfo
import com.akira.island.core.PlayerAction
import com.akira.island.core.Tints
import com.akira.island.data.SettingsRepo
import com.akira.island.lyrics.LyricsRepo
import com.akira.island.lyrics.FoundLyrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MediaTrackMetadata(
    val title: String,
    val artist: String,
    val album: String?,
    val duration: Long,
    val mediaId: String,
) {
    fun key(pkg: String): String = "$pkg|$mediaId|$title|$artist|${album.orEmpty()}|$duration"
}

internal fun MediaMetadata.trackMetadata(): MediaTrackMetadata? {
    val title = getString(MediaMetadata.METADATA_KEY_TITLE)
        ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    if (title.isNullOrBlank()) return null
    val artist = getString(MediaMetadata.METADATA_KEY_ARTIST)
        ?: getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        ?: ""
    return MediaTrackMetadata(
        title, artist, getString(MediaMetadata.METADATA_KEY_ALBUM),
        getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
        getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty(),
    )
}

/** Следит за системными медиасессиями (любой плеер) и выбирает ту, что играет. */
class MediaMonitor(private val context: Context) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, NotifListener::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private class BoundSession(
        val controller: MediaController,
        val callback: MediaController.Callback,
        var metadata: MediaMetadata? = null,
        var state: PlaybackState? = null,
    )

    private val bound = LinkedHashMap<MediaSession.Token, BoundSession>()
    private var current: MediaController? = null
    private var started = false
    private val notificationSessions = LinkedHashMap<String, MediaController>()
    private val spotifyNotices = LinkedHashMap<String, SpotifyNotice>()
    private val excludedCaptures = LinkedHashMap<String, String>()
    private val trackedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun tracksNotificationKey(key: String): Boolean = key in trackedKeys

    private fun syncTrackedKeys() {
        trackedKeys.clear()
        trackedKeys.addAll(notificationSessions.keys)
        trackedKeys.addAll(spotifyNotices.keys)
        trackedKeys.addAll(excludedCaptures.keys)
    }
    private var lyricsRequest: String? = null
    private var lyricsRetriedRequest: String? = null
    private val artworkRequests = Channel<ArtworkRequest>(Channel.CONFLATED)
    private var requestedArtwork: ArtworkRequest? = null
    private var decodedArtworkKey: String? = null
    private var lyricsJob: Job? = null
    private var hideJob: Job? = null
    private var missingMetadataJob: Job? = null
    private var hiddenKey: String? = null
    private var lyricsKey: String? = null
    private var pendingHideKey: String? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        bind((list.orEmpty() + notificationSessions.values).distinctBy { it.sessionToken })
    }

    fun start() {
        if (started) return
        started = true
        scope.launch { loadArtwork() }
        scope.launch { TrackRhythm.monitor() }
        try {
            manager?.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            bind(manager?.getActiveSessions(component).orEmpty())
        } catch (_: SecurityException) {
            // Доступ к уведомлениям ещё не выдан
        }
        // Notification listeners can reconnect after OEM battery restrictions; refresh on wake too.
        scope.launch {
            IslandBus.screenOn.collect { on ->
                if (on) {
                    rescan(syncAll = true)
                    val m = IslandBus.media.value
                    if (m != null && SettingsRepo.current.lyricsEnabled && lyricsJob?.isActive != true && IslandBus.lyrics.value?.synced != true) loadLyrics(m)
                }
            }
        }
        // Включили текст песен в настройках — подгрузим для текущего трека
        scope.launch {
            SettingsRepo.state.map { it.lyricsEnabled }.distinctUntilChanged().collect { enabled ->
                val m = IslandBus.media.value
                if (m != null && (enabled && IslandBus.lyrics.value?.key != m.key || !enabled)) loadLyrics(m)
            }
        }
        scope.launch {
            SettingsRepo.state.map { it.mediaOnlySelectedApps to it.mediaAllowedApps }
                .distinctUntilChanged().collect { refresh() }
        }
        // Some recorders expose a MediaSession while capturing. Their confirmed recording belongs
        // to Chrono, not to a second music card. Reconsider playback as soon as capture ends.
        scope.launch {
            IslandBus.chrono.map { entries -> entries.values.filter { it.isRecording }.map { it.pkg }.toSet() }
                .distinctUntilChanged().collect { refresh() }
        }
    }

    fun stop() {
        started = false
        notificationSessions.clear()
        spotifyNotices.clear()
        excludedCaptures.clear()
        trackedKeys.clear()
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        unbindAll()
        requestedArtwork = null
        decodedArtworkKey = null
        artworkRequests.cancel()
        scope.cancel()
        Controls.mediaController = null
        Controls.geminiMediaController = null
        IslandBus.media.value = null
        if (IslandBus.geminiTask.value?.key?.startsWith("gemini-media:") == true) {
            IslandBus.geminiTask.value = null
        }
        IslandBus.lyrics.value = null
        IslandBus.lyricsStatus.value = null
    }

    /** Some players expose their session in the media notification before the global list changes. */
    fun onNotificationPosted(sbn: StatusBarNotification, excludedCapture: Boolean = false) {
        if (excludedCapture) {
            spotifyNotices.remove(sbn.key)
            val changed = excludedCaptures.put(sbn.key, sbn.packageName) != sbn.packageName
            val removedSession = notificationSessions.remove(sbn.key) != null
            syncTrackedKeys()
            if (removedSession || changed) rescan()
            return
        }
        val wasExcluded = excludedCaptures.remove(sbn.key) != null
        @Suppress("DEPRECATION")
        val token = runCatching { sbn.notification.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION) }.getOrNull()
        if (sbn.packageName == SPOTIFY_PACKAGE) updateSpotifyNotice(sbn, token)
        if (token != null) {
            if (notificationSessions[sbn.key]?.sessionToken == token) {
                syncTrackedKeys()
                val session = bound[token]
                if (session != null) {
                    session.state = runCatching { session.controller.playbackState }.getOrNull()
                    val notifTitle = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
                    val cachedTitle = session.metadata?.trackMetadata()?.title
                    if (session.metadata == null || (!notifTitle.isNullOrEmpty() && notifTitle != cachedTitle)) {
                        session.metadata = runCatching { session.controller.metadata }.getOrNull()
                    }
                    refresh()
                } else {
                    rescan()
                }
                return
            }
            runCatching { MediaController(context, token) }.getOrNull()?.let { notificationSessions[sbn.key] = it }
            syncTrackedKeys()
            rescan()
        } else {
            syncTrackedKeys()
            if (wasExcluded) rescan()
            else if (sbn.packageName == SPOTIFY_PACKAGE) refresh()
        }
    }

    fun onNotificationRemoved(key: String) {
        val hadSpotifyAction = spotifyNotices.remove(key) != null
        val wasExcluded = excludedCaptures.remove(key) != null
        val hadSession = notificationSessions.remove(key) != null
        syncTrackedKeys()
        if (hadSession || wasExcluded) rescan()
        else if (hadSpotifyAction) refresh()
    }

    private fun rescan(syncAll: Boolean = false) {
        if (!started) return
        val listed = runCatching { manager?.getActiveSessions(component).orEmpty() }.getOrDefault(emptyList())
        bind((listed + notificationSessions.values).distinctBy { it.sessionToken }, syncAll = syncAll)
    }

    private fun bind(list: List<MediaController>, syncAll: Boolean = false) {
        val previous = LinkedHashMap(bound)
        val next = LinkedHashMap<MediaSession.Token, BoundSession>()
        list.distinctBy { it.sessionToken }.forEach { c ->
            val existing = previous.remove(c.sessionToken)
            if (existing != null) {
                if (syncAll) {
                    existing.state = runCatching { existing.controller.playbackState }.getOrNull()
                    existing.metadata = runCatching { existing.controller.metadata }.getOrNull()
                }
                next[c.sessionToken] = existing
                return@forEach
            }
            var sessionRef: BoundSession? = null
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    sessionRef?.state = state
                    refresh()
                }
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    sessionRef?.metadata = metadata
                    refresh()
                }
                override fun onSessionDestroyed() {
                    notificationSessions.entries.removeAll { it.value.sessionToken == c.sessionToken }
                    spotifyNotices.entries.removeAll { it.value.session == c.sessionToken }
                    syncTrackedKeys()
                    val remaining = bound.values.map { it.controller }.filter { it.sessionToken != c.sessionToken }
                    bind(remaining)
                }
            }
            if (runCatching { c.registerCallback(cb, handler) }.isSuccess) {
                val created = BoundSession(
                    c, cb,
                    metadata = runCatching { c.metadata }.getOrNull(),
                    state = runCatching { c.playbackState }.getOrNull(),
                )
                sessionRef = created
                next[c.sessionToken] = created
            }
        }
        previous.values.forEach { runCatching { it.controller.unregisterCallback(it.callback) } }
        bound.clear()
        bound.putAll(next)
        refresh()
    }

    private fun unbindAll() {
        bound.values.forEach { runCatching { it.controller.unregisterCallback(it.callback) } }
        bound.clear()
    }

    private fun isPlaying(s: BoundSession): Boolean {
        val st = s.state?.state
        return st == PlaybackState.STATE_PLAYING || isPlaybackLoading(st)
    }

    private fun refresh(metadataGraceExpired: Boolean = false) {
        val recordingPackages = IslandBus.chrono.value.values.asSequence().filter { it.isRecording }.map { it.pkg }.toSet()
        val settings = SettingsRepo.current
        val geminiSession = bound.values.firstOrNull { bs ->
            val pkg = bs.controller.packageName
            val meta = bs.metadata?.trackMetadata()
            val title = meta?.title ?: bs.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = meta?.artist ?: bs.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            isGeminiAudioSession(pkg, title, artist)
        }
        val activeGemini = geminiSession?.takeIf {
            settings.cardGemini && settings.geminiTasks &&
                (isPlaying(it) || IslandBus.geminiTask.value?.key == "gemini-media:${it.controller.packageName}")
        }
        if (activeGemini != null) {
            Controls.geminiMediaController = activeGemini.controller
            val pkg = activeGemini.controller.packageName
            val mediaKey = "gemini-media:$pkg"
            val meta = activeGemini.metadata?.trackMetadata()
            val title = meta?.title ?: activeGemini.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = meta?.artist ?: activeGemini.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            val st = activeGemini.state
            val pos = st?.position?.coerceAtLeast(0L)?.toInt() ?: 0
            val dur = (meta?.duration ?: 0L).coerceAtLeast(0L).toInt()
            val existing = IslandBus.geminiTask.value
            IslandBus.geminiTask.value = GeminiTaskState(
                key = mediaKey,
                pkg = pkg,
                kind = GeminiTaskKind.AUDIO_OVERVIEW,
                title = title.ifBlank { "Audio Overview" },
                subtitle = artist.ifBlank { "Gemini" },
                progress = pos,
                max = dur,
                indeterminate = dur <= 0,
                playing = isPlaying(activeGemini),
                startedAt = existing?.takeIf { it.key == mediaKey }?.startedAt ?: System.currentTimeMillis(),
                postTime = System.currentTimeMillis(),
                open = activeGemini.controller.sessionActivity,
                stop = null,
                icon = NotificationParser.icon(context, pkg),
            )
        } else {
            Controls.geminiMediaController = null
            if (IslandBus.geminiTask.value?.key?.startsWith("gemini-media:") == true) {
                IslandBus.geminiTask.value = null
            }
        }
        val sessions = bound.values.filter {
            it.controller.packageName !in recordingPackages && it.controller.packageName !in excludedCaptures.values &&
                it.controller.sessionToken != geminiSession?.controller?.sessionToken &&
                (!settings.mediaOnlySelectedApps || it.controller.packageName in settings.mediaAllowedApps)
        }
        val previous = current?.let { cur -> sessions.firstOrNull { it.controller.sessionToken == cur.sessionToken } }
        val chosenSession = previous?.takeIf(::isPlaying)
            ?: sessions.firstOrNull { isPlaying(it) }
            ?: previous
            ?: sessions.firstOrNull { it.metadata != null }
        val chosen = chosenSession?.controller
        val sameSession = chosen != null && current?.sessionToken == chosen.sessionToken
        if (!sameSession) {
            missingMetadataJob?.cancel()
            hideJob?.cancel()
            hiddenKey = null
            requestedArtwork = null
            decodedArtworkKey = null
        }
        current = chosen
        Controls.mediaController = chosen

        val meta = chosenSession?.metadata
        val track = meta?.trackMetadata()
        if (chosen == null || meta == null || track == null) {
            if (sameSession && !metadataGraceExpired && IslandBus.media.value != null) {
                if (missingMetadataJob?.isActive != true) missingMetadataJob = scope.launch {
                    delay(450L)
                    refresh(metadataGraceExpired = true)
                }
                return
            }
            publish(null)
            return
        }

        missingMetadataJob?.cancel()
        val (title, artist, album, duration) = track
        val state = chosenSession.state
        val loading = isPlaybackLoading(state?.state)
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val key = track.key(chosen.packageName)
        val prev = IslandBus.media.value
        val sameTrack = prev?.key == key

        val art = runCatching {
            meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }.getOrNull()
        // Keep the current artwork visible until the next available cover has been decoded.
        val previousArtwork = prev?.takeIf { sameSession && (art != null || sameTrack && decodedArtworkKey == key) }
        val position = state?.position ?: 0L
        val now = SystemClock.elapsedRealtime()
        val positionedAt = state?.lastPositionUpdateTime?.takeIf { it in 1..now }
            ?: prev?.takeIf { sameTrack && !playing && !it.playing && it.positionMs == position }?.positionTime
            ?: now

        val (like, dislike) = if (chosen.packageName == SPOTIFY_PACKAGE) {
            // Bind the notification now, even when the session action takes precedence.
            val notificationAction = spotifyNoticeAction(chosen.sessionToken, key, title, artist, album)
            val action = state?.customActions.orEmpty().firstNotNullOfOrNull { a ->
                spotifySavedState(a.action, a.name)?.let { PlayerAction(a.action, it) }
            } ?: notificationAction
            action to null
        } else rates(state)
        val info = MediaInfo(
            key = key,
            pkg = chosen.packageName,
            title = title,
            artist = artist,
            album = album,
            art = previousArtwork?.art,
            accent = previousArtwork?.accent ?: Tints.Lavender,
            durationMs = duration,
            positionMs = position,
            positionTime = positionedAt,
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            playing = playing,
            canSeek = (state?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L,
            like = like,
            dislike = dislike,
            artworkSecondaryAccent = previousArtwork?.artworkSecondaryAccent,
            loading = loading,
            sessionToken = chosen.sessionToken.takeIf { chosen.packageName == SPOTIFY_PACKAGE },
        )

        // На паузе карточка держится ещё немного и уходит, как на iPhone
        if (playing || loading) {
            hideJob?.cancel()
            hiddenKey = null
        } else {
            if (hiddenKey == key) {
                publish(null)
                return
            }
            if (hideJob?.isActive != true || pendingHideKey != key) {
                hideJob?.cancel()
                pendingHideKey = key
                hideJob = scope.launch {
                    delay(PAUSE_KEEP_MS)
                    // Never remove a paused player while the user is reading/using its expanded card.
                    while (IslandBus.expanded.value && IslandBus.focus.value == "media") {
                        combine(IslandBus.expanded, IslandBus.focus) { expanded, focus -> !expanded || focus != "media" }.first { it }
                        delay(PAUSE_KEEP_MS)
                    }
                    hiddenKey = key
                    publish(null)
                }
            }
        }

        if (shouldPublishMediaUpdate(IslandBus.media.value, info, SystemClock.elapsedRealtime())) {
            publish(info)
        }
        requestArtwork(key, art)
        // Текст ищем один раз на трек, а не после каждого скрытия карточки на паузе
        if (key != lyricsKey) loadLyrics(info)
    }

    /**
     * «Нравится» или «Не нравится» среди своих кнопок плеера: Яндекс Музыка, YouTube Music, Spotify кладут их
     * в медиасессию рядом с паузой. Уже лайкнутый трек плеер подписывает «Убрать…», «Remove…», «Unlike».
     */
    private fun rates(state: PlaybackState?): Pair<PlayerAction?, PlayerAction?> {
        var like: PlayerAction? = null
        var dislike: PlayerAction? = null
        for (a in state?.customActions.orEmpty()) {
            val t = "${a.action} ${a.name}".lowercase()
            when {
                DislikeWords.containsMatchIn(t) -> if (dislike == null) dislike = PlayerAction(a.action, UndoWords.containsMatchIn(t))
                LikeWords.containsMatchIn(t) -> if (like == null) like = PlayerAction(a.action, UndoWords.containsMatchIn(t))
            }
        }
        return like to dislike
    }

    private data class SpotifyNotice(
        val session: MediaSession.Token,
        val title: String,
        val artist: String,
        val action: PlayerAction,
        var trackKey: String? = null,
    )

    private fun updateSpotifyNotice(sbn: StatusBarNotification, token: MediaSession.Token?) {
        val notification = sbn.notification
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val artist = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val action = notification.actions.orEmpty().firstNotNullOfOrNull { a ->
            val intent = a.actionIntent?.takeIf { it.creatorPackage == SPOTIFY_PACKAGE } ?: return@firstNotNullOfOrNull null
            val name = a.title?.toString().orEmpty()
            spotifySavedState("", name)?.let { PlayerAction(name, it, intent) }
        }
        if (token == null || title.isBlank() || action == null) {
            spotifyNotices.remove(sbn.key)
            return
        }
        val next = SpotifyNotice(token, title, artist, action)
        val previous = spotifyNotices.remove(sbn.key)
        spotifyNotices[sbn.key] = if (previous != null && previous.copy(trackKey = null) == next) previous else next
    }

    private fun spotifyNoticeAction(
        session: MediaSession.Token,
        key: String,
        title: String,
        artist: String,
        album: String?,
    ): PlayerAction? {
        return spotifyNotices.values.toList().asReversed().firstNotNullOfOrNull { notice ->
            if (notice.session != session || notice.trackKey?.let { it != key } == true ||
                !spotifyNotificationMatches(notice.title, notice.artist, title, artist, album)
            ) return@firstNotNullOfOrNull null
            notice.trackKey = key
            notice.action
        }
    }

    private fun publish(info: MediaInfo?) {
        IslandBus.media.value = info
        if (info == null) {
            requestedArtwork = null
            decodedArtworkKey = null
            hideJob?.cancel()
            lyricsJob?.cancel()
            lyricsKey = null
            lyricsRequest = null
            IslandBus.lyrics.value = null
            IslandBus.lyricsStatus.value = null
        }
    }

    private data class ArtworkSignature(val sample: Long, val hardware: Boolean)

    private data class ArtworkRequest(val key: String, val bitmap: Bitmap, val generation: Int, val signature: ArtworkSignature?)

    private data class MediaArtwork(
        val key: String,
        val signature: ArtworkSignature?,
        val image: ImageBitmap,
        val accent: Color,
        val secondaryAccent: Color?,
    )

    private fun requestArtwork(key: String, bitmap: Bitmap?) {
        if (bitmap == null || bitmap.isRecycled) {
            requestedArtwork = null
            return
        }
        val generation = bitmap.generationId
        val previous = requestedArtwork
        if (previous?.key == key && previous.bitmap === bitmap && previous.generation == generation) return
        val signature = artworkSignature(bitmap)
        if (previous?.key == key && signature != null && previous.signature == signature) return
        val request = ArtworkRequest(key, bitmap, generation, signature)
        requestedArtwork = request
        artworkRequests.trySend(request)
    }

    private fun artworkSignature(bitmap: Bitmap): ArtworkSignature? {
        if (bitmap.config != Bitmap.Config.HARDWARE) return ArtworkSignature(artPrint(bitmap), hardware = false)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return runCatching {
            bitmap.hardwareBuffer.use { buffer -> ArtworkSignature(buffer.id, hardware = true) }
        }.getOrNull()
    }

    /** One decoder with a single pending input keeps bursts of playback updates off the main thread. */
    private suspend fun loadArtwork() {
        var cached: MediaArtwork? = null
        for (request in artworkRequests) {
            if (requestedArtwork !== request) continue
            val previous = cached
            val result = try {
                withContext(Dispatchers.Default) {
                    val art = request.bitmap
                    if (art.isRecycled) return@withContext null
                    val signature = request.signature
                    if (previous?.key == request.key && signature != null && previous.signature == signature) return@withContext previous
                    // Hardware/recycled artwork and unusual aspect ratios must not crash the service.
                    val readable = if (art.config == Bitmap.Config.HARDWARE) art.copy(Bitmap.Config.ARGB_8888, false) else art
                    if (readable == null || readable.isRecycled) return@withContext null
                    val small = if (readable.width > 300 || readable.height > 300) {
                        val scale = 300f / maxOf(readable.width, readable.height)
                        readable.scale((readable.width * scale).toInt().coerceAtLeast(1), (readable.height * scale).toInt().coerceAtLeast(1))
                    } else readable
                    if (readable !== art && readable !== small) readable.recycle()
                    val palette = Palette.from(small).maximumColorCount(16).generate()
                    val rgb = palette.getVibrantColor(palette.getLightVibrantColor(palette.getDominantColor(0xFFC6C3F7.toInt())))
                    val secondary = sequenceOf(palette.mutedSwatch, palette.darkVibrantSwatch, palette.dominantSwatch)
                        .filterNotNull()
                        .firstOrNull { it.rgb != rgb && it.hsl[1] >= 0.22f && it.hsl[2] >= 0.14f }
                        ?.let { Color(it.rgb) }
                    MediaArtwork(request.key, signature, small.asImageBitmap(), Color(rgb), secondary)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result != null) cached = result
            val m = IslandBus.media.value
            if (requestedArtwork === request && m?.key == request.key) {
                decodedArtworkKey = result?.key
                IslandBus.media.value = m.copy(
                    art = result?.image,
                    accent = result?.accent ?: Tints.Lavender,
                    artworkSecondaryAccent = result?.secondaryAccent,
                )
            }
        }
    }

    private fun loadLyrics(m: MediaInfo) {
        lyricsKey = m.key
        val request = "${m.key}|${m.album}|${m.durationMs}"
        lyricsRequest = request
        lyricsJob?.cancel()
        IslandBus.lyrics.value = null
        if (!SettingsRepo.current.lyricsEnabled) {
            lyricsRetriedRequest = null
            IslandBus.lyricsStatus.value = null
            return
        }
        fun publishLyrics(found: FoundLyrics?): Boolean {
            if (lyricsRequest != request || IslandBus.media.value?.key != m.key || !SettingsRepo.current.lyricsEnabled) return false
            if (found != null && found.lines.isNotEmpty()) {
                IslandBus.lyrics.value = Lyrics(m.key, found.lines, found.synced)
                IslandBus.lyricsStatus.value = m.key to LyricsStatus.FOUND
            } else {
                IslandBus.lyricsStatus.value = m.key to LyricsStatus.MISSING
            }
            return true
        }
        val cached = LyricsRepo.cached(m.title, m.artist, m.album, m.durationMs)
        if (cached != null) {
            publishLyrics(cached.lyrics)
            if (cached.lyrics?.synced == true) return
        } else {
            IslandBus.lyricsStatus.value = m.key to LyricsStatus.LOADING
        }
        lyricsJob = scope.launch {
            // Телефон в кармане — текст никто не увидит: ищем, когда включат экран, и только для текущего трека
            if (!IslandBus.screenOn.value) IslandBus.screenOn.first { it }
            val found = LyricsRepo.find(m.title, m.artist, m.album, m.durationMs)
            currentCoroutineContext().ensureActive()
            if (!publishLyrics(found) || found?.synced == true || lyricsRetriedRequest == request) return@launch

            // One retry belongs to this same cancellable job. Hidden players wait for a visibility
            // event rather than polling, and the readable plain fallback stays on screen meanwhile.
            suspend fun awaitVisible() {
                combine(IslandBus.screenOn, IslandBus.expanded, IslandBus.focus, IslandBus.media) { on, expanded, focus, media ->
                    on && expanded && focus == "media" && media?.key == m.key
                }.first { it }
            }
            awaitVisible()
            delay(5_000)
            awaitVisible()
            currentCoroutineContext().ensureActive()
            if (lyricsRequest != request || !SettingsRepo.current.lyricsEnabled) return@launch
            lyricsRetriedRequest = request
            if (found == null) IslandBus.lyricsStatus.value = m.key to LyricsStatus.LOADING
            val retried = LyricsRepo.find(m.title, m.artist, m.album, m.durationMs, refreshUnsynced = true)
            currentCoroutineContext().ensureActive()
            if (retried != null || found == null) publishLyrics(retried)
        }
    }

    private companion object {
        const val PAUSE_KEEP_MS = 45_000L
        val DislikeWords = Regex("dislike|не нрав|thumbs?.?down|ban|block")
        val LikeWords = Regex("like|нрав|favou?rite|heart|thumbs?.?up|любим|избран")
        val UndoWords = Regex("unlike|un_like|undo|remove|убрать|удалить|отмен")
    }
}

internal fun isGeminiAudioSession(pkg: String, title: String, artist: String): Boolean {
    if (pkg == GeminiLiveMonitor.PKG_BARD) return true
    if (pkg != GeminiLiveMonitor.PKG_GSA) return false
    val combined = "${title.lowercase()}\n${artist.lowercase()}"
    return "gemini" in combined || "audio overview" in combined || "аудиообзор" in combined || "read aloud" in combined
}

internal fun shouldPublishMediaUpdate(prev: MediaInfo?, next: MediaInfo, now: Long): Boolean {
    if (prev == null) return true
    if (prev.key != next.key || prev.pkg != next.pkg || prev.title != next.title ||
        prev.artist != next.artist || prev.album != next.album || prev.art != next.art ||
        prev.accent != next.accent || prev.durationMs != next.durationMs ||
        prev.speed != next.speed || prev.playing != next.playing ||
        prev.canSeek != next.canSeek || prev.like != next.like ||
        prev.dislike != next.dislike || prev.artworkSecondaryAccent != next.artworkSecondaryAccent ||
        prev.loading != next.loading || prev.sessionToken != next.sessionToken
    ) return true
    if (!next.playing) return prev.positionMs != next.positionMs
    return kotlin.math.abs(prev.positionAt(now) - next.positionAt(now)) >= 500L
}

/**
 * A 5×5 sample recognizes repeated software bitmaps without scaling or extracting a palette.
 */
private fun artPrint(b: Bitmap): Long = runCatching {
    var h = b.width * 31L + b.height
    for (i in 1..5) for (j in 1..5) h = h * 31 + b.getPixel(b.width * i / 6, b.height * j / 6)
    h
}.getOrDefault(System.nanoTime())
