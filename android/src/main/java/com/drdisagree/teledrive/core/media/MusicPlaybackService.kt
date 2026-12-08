package com.drdisagree.teledrive.core.media

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.MainActivity
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.koin.android.ext.android.inject
import kotlin.math.roundToInt
import kotlin.math.log10

data class MusicState(
    val queue: List<DriveFile> = emptyList(),
    val index: Int = -1,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artwork: ByteArray? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val boost: Int = 100,
    val boostAvailable: Boolean = false,
    val eqBands: List<MusicBand> = emptyList(),
    val eqRange: IntRange = -1500..1500,
    val sleepRemaining: Long = 0,
    val error: String? = null
) {
    val current: DriveFile? get() = queue.getOrNull(index)
}

data class MusicBand(val hz: Int, val level: Int)

/** The service owns one player and one queue, independent of the preview composable. */
@UnstableApi
class MusicPlaybackService : MediaSessionService() {
    private val repository: FileRepository by inject()
    private val settings: SettingsRepository by inject()
    private val telegram: TelegramClient by inject()
    private val parts: FilePartDao by inject()
    private val sources: TelegramDataSourceFactory by inject()
    private val keys: WrappedKeyRepository by inject()
    private val thumbnails: ThumbnailStore by inject()
    private val history: MusicHistoryStore by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private var queue = emptyList<DriveFile>()
    private var drive: Long? = null
    private var loading: Job? = null
    private var boostEffect: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var boost = 100
    private var sleepUntil = 0L
    private var error: String? = null
    private var artworkStoredFor: String? = null
    private var lastCounted: String? = null
    private var lastSavedAt = 0L
    private var saveJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(DefaultLoadControl.Builder().setTargetBufferBytes(16 * 1024 * 1024).build())
            .build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                setHandleAudioBecomingNoisy(true)
                setWakeMode(C.WAKE_MODE_NETWORK)
            }
        val closeCommand = androidx.media3.session.SessionCommand("close_music", android.os.Bundle.EMPTY)
        val closeButton = androidx.media3.session.CommandButton.Builder(androidx.media3.session.CommandButton.ICON_STOP)
            .setDisplayName("Close player").setSessionCommand(closeCommand).build()
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openPlayerIntent(null))
            .setMediaButtonPreferences(listOf(closeButton))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(closeCommand).build())
                        .build()
                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                    customCommand: androidx.media3.session.SessionCommand, args: android.os.Bundle):
                    com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult> {
                    if (customCommand.customAction == closeCommand.customAction) {
                        scope.launch { stopMusic() }
                        return com.google.common.util.concurrent.Futures.immediateFuture(
                            androidx.media3.session.SessionResult(androidx.media3.session.SessionResult.RESULT_SUCCESS))
                    }
                    return super.onCustomCommand(session, controller, customCommand, args)
                }
            }).build()
        addSession(session)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { publish() }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                artworkStoredFor = null
                lastCounted = null
                session.setSessionActivity(openPlayerIntent(mediaItem?.mediaId))
                error = null
                publish()
            }
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val id = player.currentMediaItem?.mediaId ?: return
                val art = mediaMetadata.artworkData ?: return
                if (art.size > 8 * 1024 * 1024 || artworkStoredFor == id) return
                artworkStoredFor = id
                scope.launch(Dispatchers.IO) {
                    runCatching { (thumbnails as? AndroidThumbnailStore)?.storeArtwork(id, art) }
                }
            }
            override fun onAudioSessionIdChanged(audioSessionId: Int) { attachEffects(audioSessionId) }
            override fun onPlayerError(failure: PlaybackException) {
                error = "Playback failed. Check connection or retry."
                publish()
            }
        })
        attachEffects(player.audioSessionId)
        scope.launch {
            settings.preferences.map { it.storageChatId }.distinctUntilChanged().collect {
                if (drive != null && drive != it) stopMusic()
            }
        }
        scope.launch {
            telegram.authState.collect { if (drive != null && it != TelegramAuthState.Ready) stopMusic() }
        }
        scope.launch {
            while (isActive) {
                if (sleepUntil > 0 && android.os.SystemClock.elapsedRealtime() >= sleepUntil) {
                    sleepUntil = 0
                    player.pause()
                }
                publish()
                checkpoint()
                delay(350)
            }
        }
    }

    private fun openPlayerIntent(id: String?): PendingIntent = PendingIntent.getActivity(
        this, 91, Intent(this, MainActivity::class.java).apply {
            action = AppNotifications.ACTION_OPEN_DESTINATION
            if (id != null) putExtra(AppNotifications.EXTRA_DESTINATION, "music:" + id)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PLAY_QUEUE) {
            val request = pending
            pending = null
            if (request != null) load(request)
        }
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    private fun load(request: QueueRequest) {
        loading?.cancel()
        loading = scope.launch {
            try {
                val currentDrive = settings.preferences.first().storageChatId ?: error("No drive")
                if (telegram.authState.value != TelegramAuthState.Ready) error("Not signed in")
                // Reopening the current player keeps its position and original queue.
                if (!request.replace && drive == currentDrive && player.currentMediaItem?.mediaId == request.selected && queue.isNotEmpty()) return@launch
                drive = currentDrive
                player.stop()
                player.clearMediaItems()
                queue = emptyList()
                error = null
                mutable.value = MusicState(buffering = true)
                val built = withContext(Dispatchers.IO) {
                    val ids = request.ids.distinct()
                    val byId = ids.chunked(400).flatMap { repository.getFiles(it) }.associateBy { it.id }
                    val rows = ids.mapNotNull(byId::get).filter {
                        it.chatId == currentDrive && it.hasRemoteCopy && !it.isTrashed && it.category == FileCategory.AUDIO
                    }
                    val allParts = rows.map { it.id }.chunked(400)
                        .flatMap { parts.partsOfAll(it) }.groupBy { it.fileId }
                    val result = mutableListOf<Pair<DriveFile, MediaSource>>()
                    for (file in rows) {
                        ensureActive()
                        val local = file.localPath?.let(::File)?.takeIf { it.isFile && it.length() == file.sizeBytes }
                        val item = MediaItem.Builder().setMediaId(file.id)
                            .setUri(local?.let(Uri::fromFile) ?: Uri.parse("telegram://music/" + file.id))
                            .setMediaMetadata(MediaMetadata.Builder().setTitle(file.name.substringBeforeLast('.')).build())
                            .build()
                        val factory = if (local != null) DefaultDataSource.Factory(this@MusicPlaybackService)
                        else {
                            val remote = file.remoteFileId ?: continue
                            val stored = allParts[file.id].orEmpty().sortedBy { it.partIndex }
                            val ranges = stored.mapNotNull { part ->
                                part.remoteFileId?.let { MediaPart(it, part.plainOffset, part.plainSize) }
                            }
                            if (ranges.size != stored.size) continue
                            if (file.isEncrypted && !keys.exists(CryptoKeys.CONTENT)) continue
                            if (ranges.isNotEmpty()) sources.createParted(ranges, file.isEncrypted)
                            else if (file.isEncrypted) sources.createParted(listOf(MediaPart(remote, 0, file.sizeBytes)), true)
                            else sources.create(remote)
                        }
                        result.add(file to ProgressiveMediaSource.Factory(factory).createMediaSource(item))
                    }
                    result
                }
                if (settings.preferences.first().storageChatId != currentDrive || telegram.authState.value != TelegramAuthState.Ready) { stopMusic(); return@launch }
                val selected = built.indexOfFirst { it.first.id == request.selected }
                if (selected < 0) error("Track is unavailable")
                queue = built.map { it.first }
                player.setMediaSources(built.map { it.second }, selected, request.position.coerceAtLeast(0))
                player.prepare()
                player.play()
                publish()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                error = "Music unavailable. Check your Telegram drive, connection and recovery key."
                publish()
            }
        }
    }

    private fun attachEffects(id: Int) {
        runCatching { boostEffect?.release() }
        runCatching { equalizer?.release() }
        boostEffect = null
        equalizer = null
        if (id != C.AUDIO_SESSION_ID_UNSET && id > 0) {
            boostEffect = runCatching { LoudnessEnhancer(id) }.getOrNull()
            equalizer = runCatching { Equalizer(0, id) }.getOrNull()
        }
        applyBoost(boost)
        publish()
    }

    private fun applyBoost(percent: Int) {
        val requested = percent.coerceIn(100, 200)
        val effect = boostEffect
        if (effect == null) { boost = 100; return }
        boost = if (runCatching {
                effect.setTargetGain((2000 * log10(requested / 100.0)).roundToInt())
                effect.enabled = requested > 100
            }.isSuccess) requested else 100
    }

    private fun setBand(index: Int, level: Int) {
        val eq = equalizer ?: return
        runCatching {
            val range = eq.bandLevelRange
            eq.setBandLevel(index.toShort(), level.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            eq.enabled = true
        }
        publish()
    }

    private fun publish() {
        if (!::player.isInitialized) return
        val idx = player.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
        val metadata = player.mediaMetadata
        val bands = runCatching {
            equalizer?.let { eq -> (0 until eq.numberOfBands.toInt()).map {
                MusicBand(eq.getCenterFreq(it.toShort()) / 1000, eq.getBandLevel(it.toShort()).toInt())
            } }.orEmpty()
        }.getOrDefault(emptyList())
        val range = runCatching { equalizer?.bandLevelRange?.let { it[0].toInt()..it[1].toInt() } }.getOrNull() ?: -1500..1500
        mutable.value = MusicState(queue, idx,
            metadata.title?.toString() ?: queue.getOrNull(idx)?.name.orEmpty(),
            metadata.artist?.toString().orEmpty(), metadata.albumTitle?.toString().orEmpty(),
            metadata.artworkData?.takeIf { it.size <= 8 * 1024 * 1024 },
            player.isPlaying, player.playbackState == Player.STATE_BUFFERING ||
                (queue.isEmpty() && loading?.isActive == true && error == null),
            player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0),
            player.shuffleModeEnabled, player.repeatMode, player.playbackParameters.speed,
            boost, boostEffect != null, bands, range,
            (sleepUntil - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0), error)
    }

    private fun checkpoint() {
        val chat = drive ?: return
        val id = player.currentMediaItem?.mediaId ?: return
        if (queue.isEmpty() || saveJob?.isActive == true) return
        val count = player.isPlaying && lastCounted != id
        val now = android.os.SystemClock.elapsedRealtime()
        if (!count && now - lastSavedAt < 5_000L) return
        lastSavedAt = now
        if (count) lastCounted = id
        val ids = queue.map { it.id }
        val position = player.currentPosition
        saveJob = scope.launch(Dispatchers.IO) { runCatching { history.save(chat, ids, id, position, count) } }
    }

    private fun stopMusic() {
        loading?.cancel()
        player.stop()
        player.clearMediaItems()
        queue = emptyList()
        drive = null
        stopSelf()
    }

    override fun onDestroy() {
        loading?.cancel()
        scope.cancel()
        runCatching { boostEffect?.release() }
        runCatching { equalizer?.release() }
        removeSession(session)
        session.release()
        player.release()
        if (instance === this) { instance = null; mutable.value = MusicState() }
        super.onDestroy()
    }

    private data class QueueRequest(val ids: List<String>, val selected: String, val replace: Boolean, val position: Long)
    companion object {
        private const val ACTION_PLAY_QUEUE = "com.drdisagree.teledrive.PLAY_MUSIC_QUEUE"
        private var pending: QueueRequest? = null
        private var instance: MusicPlaybackService? = null
        private val mutable = MutableStateFlow(MusicState())
        val state: StateFlow<MusicState> = mutable.asStateFlow()
        fun start(context: Context, files: List<DriveFile>, selected: String, replace: Boolean = false, position: Long = 0L) {
            if (!replace && state.value.current?.id == selected && instance != null) return
            pending = QueueRequest(files.filter { it.category == FileCategory.AUDIO }.map { it.id }, selected, replace, position)
            context.startService(Intent(context, MusicPlaybackService::class.java).setAction(ACTION_PLAY_QUEUE))
        }
        fun toggle() { instance?.let { s -> if (s.player.playWhenReady) s.player.pause() else { if (s.player.playbackState == Player.STATE_ENDED) s.player.seekTo(0); s.player.play() }; s.publish() } }
        fun next() { instance?.player?.seekToNextMediaItem() }
        fun previous() { instance?.player?.seekToPreviousMediaItem() }
        fun seek(ms: Long) { instance?.let { it.player.seekTo(ms.coerceIn(0, it.player.duration.coerceAtLeast(0))); it.publish() } }
        fun select(index: Int) { instance?.let { if (index in it.queue.indices) { it.player.seekToDefaultPosition(index); it.player.play() } } }
        fun shuffle() { instance?.let { it.player.shuffleModeEnabled = !it.player.shuffleModeEnabled; it.publish() } }
        fun repeat() { instance?.let { it.player.repeatMode = (it.player.repeatMode + 1) % 3; it.publish() } }
        fun speed(value: Float) { instance?.let { it.player.setPlaybackSpeed(value.coerceIn(0.5f, 2f)); it.publish() } }
        fun boost(value: Int) { instance?.let { it.applyBoost(value); it.publish() } }
        fun band(index: Int, level: Int) { instance?.setBand(index, level) }
        fun sleep(minutes: Int) { instance?.let { it.sleepUntil = if (minutes <= 0) 0 else android.os.SystemClock.elapsedRealtime() + minutes * 60_000L; it.publish() } }
        fun retry() { instance?.let { it.error = null; it.player.prepare(); it.player.play(); it.publish() } }
        fun stop() { pending = null; instance?.stopMusic() }
        fun pause() { instance?.player?.pause() }
    }
}
