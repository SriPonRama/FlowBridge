package com.flowbridge.companion.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.core.content.ContextCompat
import com.flowbridge.shared.audio.WavHeaderCodec
import com.flowbridge.shared.session.ReplySession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Narrow, testable playback engine boundary around Android's MediaPlayer + AudioFocus APIs.
 */
interface TtsMediaEngine {
    interface Callbacks {
        fun onCompleted()
        fun onError(message: String)
        fun onAudioFocusLost(transientPause: Boolean)
        fun onBecomingNoisy()
    }

    fun startFile(filePath: String, callbacks: Callbacks): Result<Long>
    fun pause(): Result<Unit>
    fun resume(): Result<Unit>
    fun stopAndRelease()
    fun currentPositionMillis(): Long
}

/**
 * Production Android TTS WAV player backed by [MediaPlayer], [AudioAttributes],
 * [AudioFocusRequest], and [AudioManager.ACTION_AUDIO_BECOMING_NOISY].
 */
class AndroidMediaPlayerTtsEngine(
    context: Context,
) : TtsMediaEngine {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val stateLock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var focusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var noisyReceiver: BroadcastReceiver? = null
    private var activeCallbacks: TtsMediaEngine.Callbacks? = null

    override fun startFile(filePath: String, callbacks: TtsMediaEngine.Callbacks): Result<Long> {
        synchronized(stateLock) {
            releaseInternalLocked()

            val file = File(filePath)
            if (!file.exists() || !file.isFile) {
                return Result.failure(IllegalStateException("TTS WAV file does not exist."))
            }

            activeCallbacks = callbacks
            if (!requestTransientAudioFocusLocked(callbacks)) {
                releaseInternalLocked()
                return Result.failure(IllegalStateException("System denied audio focus for TTS playback."))
            }

            val player = MediaPlayer()
            return try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                player.setAudioAttributes(attrs)
                player.setDataSource(file.absolutePath)
                player.setOnCompletionListener {
                    val cb = synchronized(stateLock) { activeCallbacks }
                    cb?.onCompleted()
                }
                player.setOnErrorListener { _, what, extra ->
                    val cb = synchronized(stateLock) { activeCallbacks }
                    cb?.onError("MediaPlayer error (what=$what, extra=$extra).")
                    true
                }
                player.prepare()
                val durationMs = player.duration.toLong().coerceAtLeast(1L)
                registerNoisyReceiverLocked(callbacks)
                player.start()
                mediaPlayer = player
                Result.success(durationMs)
            } catch (ex: Exception) {
                logger.log(Level.WARNING, "Failed starting TTS MediaPlayer", ex)
                runCatching { player.release() }
                releaseInternalLocked()
                Result.failure(
                    IllegalStateException("Unable to start TTS playback: ${ex.message ?: "media error"}", ex),
                )
            }
        }
    }

    override fun pause(): Result<Unit> = synchronized(stateLock) {
        val player = mediaPlayer
            ?: return Result.failure(IllegalStateException("No active MediaPlayer to pause."))
        return runCatching {
            if (player.isPlaying) {
                player.pause()
            }
        }
    }

    override fun resume(): Result<Unit> = synchronized(stateLock) {
        val player = mediaPlayer
            ?: return Result.failure(IllegalStateException("No paused MediaPlayer to resume."))
        val callbacks = activeCallbacks
            ?: return Result.failure(IllegalStateException("Playback callbacks missing on resume."))
        if (!requestTransientAudioFocusLocked(callbacks)) {
            return Result.failure(IllegalStateException("Audio focus denied on resume."))
        }
        return runCatching {
            player.start()
        }
    }

    override fun stopAndRelease() {
        synchronized(stateLock) {
            releaseInternalLocked()
        }
    }

    override fun currentPositionMillis(): Long = synchronized(stateLock) {
        runCatching { mediaPlayer?.currentPosition?.toLong()?.coerceAtLeast(0L) ?: 0L }
            .getOrDefault(0L)
    }

    private fun requestTransientAudioFocusLocked(callbacks: TtsMediaEngine.Callbacks): Boolean {
        val am = audioManager ?: return true
        if (focusRequest != null) {
            val granted = am.requestAudioFocus(focusRequest!!)
            return granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }

        val listener = AudioManager.OnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> callbacks.onAudioFocusLost(transientPause = true)

                AudioManager.AUDIOFOCUS_LOSS -> callbacks.onAudioFocusLost(transientPause = false)
            }
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(listener)
            .build()

        val granted = am.requestAudioFocus(request)
        if (granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            focusListener = listener
            focusRequest = request
            return true
        }
        return false
    }

    private fun registerNoisyReceiverLocked(callbacks: TtsMediaEngine.Callbacks) {
        if (noisyReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    callbacks.onBecomingNoisy()
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiver = receiver
        }
    }

    private fun releaseInternalLocked() {
        activeCallbacks = null
        noisyReceiver?.let { receiver ->
            runCatching { appContext.unregisterReceiver(receiver) }
        }
        noisyReceiver = null

        focusRequest?.let { req ->
            runCatching { audioManager?.abandonAudioFocusRequest(req) }
        }
        focusRequest = null
        focusListener = null

        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
        mediaPlayer = null
    }

    private companion object {
        val logger: Logger = Logger.getLogger(AndroidMediaPlayerTtsEngine::class.java.name)
    }
}

/**
 * Thread-safe, session-isolated implementation of [TtsPlaybackBridge].
 * Enforces WAV validation before playback, blocks simultaneous playback collisions,
 * never auto-plays, and prevents deletion while audio is actively playing.
 */
class AndroidTtsPlaybackBridge(
    private val ttsBridgeStorage: TtsBridgeStorage,
    private val sessionProvider: (String) -> ReplySession?,
    private val mediaEngine: TtsMediaEngine,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : TtsPlaybackBridge {

    constructor(
        context: Context,
        ttsBridgeStorage: TtsBridgeStorage,
        sessionProvider: (String) -> ReplySession?,
    ) : this(
        ttsBridgeStorage = ttsBridgeStorage,
        sessionProvider = sessionProvider,
        mediaEngine = AndroidMediaPlayerTtsEngine(context),
    )

    private val lock = Any()
    private val _playbackStates = MutableStateFlow<Map<String, TtsPlaybackSnapshot>>(emptyMap())
    override val playbackStates: StateFlow<Map<String, TtsPlaybackSnapshot>> = _playbackStates.asStateFlow()

    override val isImplemented: Boolean = true

    private var activeSessionId: String? = null
    private var activeToken: Long = 0L

    init {
        ttsBridgeStorage.registerPlayingGuard { sessionId ->
            isSessionPlaying(sessionId)
        }
    }

    override fun isSessionPlaying(replySessionId: String): Boolean = synchronized(lock) {
        activeSessionId == replySessionId &&
            _playbackStates.value[replySessionId]?.state == TtsPlaybackState.PLAYING
    }

    override fun getSnapshot(replySessionId: String): TtsPlaybackSnapshot? =
        _playbackStates.value[replySessionId]

    override fun prepareSession(replySessionId: String): Result<TtsPlaybackSnapshot> = synchronized(lock) {
        val record = validatePlayableRecordLocked(replySessionId).getOrElse { error ->
            if (activeSessionId == replySessionId) {
                stopEngineLocked()
            }
            val failed = TtsPlaybackSnapshot(
                replySessionId = replySessionId,
                state = TtsPlaybackState.FAILED,
                errorMessage = error.message ?: "TTS audio validation failed.",
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(failed)
            return Result.failure(error)
        }

        val current = _playbackStates.value[replySessionId]
        if (activeSessionId == replySessionId &&
            (current?.state == TtsPlaybackState.PLAYING || current?.state == TtsPlaybackState.PAUSED)
        ) {
            return Result.success(current)
        }

        val ready = TtsPlaybackSnapshot(
            replySessionId = replySessionId,
            state = TtsPlaybackState.READY,
            filePath = record.filePath,
            durationMillis = record.durationMillis,
            positionMillis = 0L,
            statusDetail = "TTS WAV validated (${record.durationMillis} ms). Manual playback ready.",
            updatedAtMillis = clock(),
        )
        publishSnapshotLocked(ready)
        return Result.success(ready)
    }

    override fun playSession(replySessionId: String): Result<TtsPlaybackSnapshot> = synchronized(lock) {
        if (activeSessionId == replySessionId &&
            _playbackStates.value[replySessionId]?.state == TtsPlaybackState.PLAYING
        ) {
            return Result.failure(
                IllegalStateException("TTS playback is already running for this session."),
            )
        }

        // Prevent simultaneous playback or previous session bleed into the current session.
        if (activeSessionId != null && activeSessionId != replySessionId) {
            stopAndMarkPreviousReadyLocked(activeSessionId!!)
        }

        val record = validatePlayableRecordLocked(replySessionId).getOrElse { error ->
            if (activeSessionId == replySessionId) {
                stopEngineLocked()
            }
            val failed = TtsPlaybackSnapshot(
                replySessionId = replySessionId,
                state = TtsPlaybackState.FAILED,
                errorMessage = error.message ?: "Unable to play TTS audio.",
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(failed)
            return Result.failure(error)
        }

        if (activeSessionId == replySessionId) {
            stopEngineLocked()
        }

        val token = ++activeToken
        val callbacks = object : TtsMediaEngine.Callbacks {
            override fun onCompleted() {
                handleEngineCompleted(replySessionId, token)
            }

            override fun onError(message: String) {
                handleEngineError(replySessionId, token, message)
            }

            override fun onAudioFocusLost(transientPause: Boolean) {
                handleEngineAudioFocusLost(replySessionId, token, transientPause)
            }

            override fun onBecomingNoisy() {
                handleEngineBecomingNoisy(replySessionId, token)
            }
        }

        val engineDuration = mediaEngine.startFile(record.filePath, callbacks).getOrElse { error ->
            activeSessionId = null
            val failed = TtsPlaybackSnapshot(
                replySessionId = replySessionId,
                state = TtsPlaybackState.FAILED,
                filePath = record.filePath,
                durationMillis = record.durationMillis,
                errorMessage = error.message ?: "Playback engine failed to start.",
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(failed)
            return Result.failure(error)
        }

        activeSessionId = replySessionId
        val playing = TtsPlaybackSnapshot(
            replySessionId = replySessionId,
            state = TtsPlaybackState.PLAYING,
            filePath = record.filePath,
            durationMillis = engineDuration.coerceAtLeast(record.durationMillis),
            positionMillis = 0L,
            statusDetail = "TTS playback started manually.",
            updatedAtMillis = clock(),
        )
        publishSnapshotLocked(playing)
        return Result.success(playing)
    }

    override fun pauseSession(replySessionId: String): Result<TtsPlaybackSnapshot> = synchronized(lock) {
        val current = _playbackStates.value[replySessionId]
        if (activeSessionId != replySessionId || current?.state != TtsPlaybackState.PLAYING) {
            return Result.failure(
                IllegalStateException("Cannot pause: session is not currently playing."),
            )
        }

        mediaEngine.pause().getOrElse { error ->
            stopEngineLocked()
            val failed = current.copy(
                state = TtsPlaybackState.FAILED,
                errorMessage = error.message ?: "Failed to pause TTS playback.",
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(failed)
            return Result.failure(error)
        }

        val paused = current.copy(
            state = TtsPlaybackState.PAUSED,
            positionMillis = mediaEngine.currentPositionMillis(),
            statusDetail = "TTS playback paused.",
            errorMessage = null,
            updatedAtMillis = clock(),
        )
        publishSnapshotLocked(paused)
        return Result.success(paused)
    }

    override fun resumeSession(replySessionId: String): Result<TtsPlaybackSnapshot> = synchronized(lock) {
        val current = _playbackStates.value[replySessionId]
        if (activeSessionId != replySessionId || current?.state != TtsPlaybackState.PAUSED) {
            return Result.failure(
                IllegalStateException("Cannot resume: session playback is not paused."),
            )
        }

        val record = validatePlayableRecordLocked(replySessionId).getOrElse { error ->
            stopEngineLocked()
            val failed = current.copy(
                state = TtsPlaybackState.FAILED,
                errorMessage = error.message ?: "TTS audio is no longer valid.",
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(failed)
            return Result.failure(error)
        }

        mediaEngine.resume().getOrElse { error ->
            stopEngineLocked()
            val failed = current.copy(
                state = TtsPlaybackState.FAILED,
                errorMessage = error.message ?: "Failed to resume TTS playback.",
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(failed)
            return Result.failure(error)
        }

        val playing = current.copy(
            state = TtsPlaybackState.PLAYING,
            filePath = record.filePath,
            durationMillis = current.durationMillis.coerceAtLeast(record.durationMillis),
            statusDetail = "TTS playback resumed.",
            errorMessage = null,
            updatedAtMillis = clock(),
        )
        publishSnapshotLocked(playing)
        return Result.success(playing)
    }

    override fun stopSession(replySessionId: String, detail: String): Result<TtsPlaybackSnapshot> =
        synchronized(lock) {
            if (activeSessionId == replySessionId) {
                stopEngineLocked()
            }

            val record = validatePlayableRecordLocked(replySessionId).getOrElse { error ->
                val failed = TtsPlaybackSnapshot(
                    replySessionId = replySessionId,
                    state = TtsPlaybackState.FAILED,
                    errorMessage = error.message ?: "TTS audio unavailable after stop.",
                    updatedAtMillis = clock(),
                )
                publishSnapshotLocked(failed)
                return Result.failure(error)
            }

            val ready = TtsPlaybackSnapshot(
                replySessionId = replySessionId,
                state = TtsPlaybackState.READY,
                filePath = record.filePath,
                durationMillis = record.durationMillis,
                positionMillis = 0L,
                statusDetail = detail,
                updatedAtMillis = clock(),
            )
            publishSnapshotLocked(ready)
            return Result.success(ready)
        }

    override fun handleAppBackgrounded() {
        synchronized(lock) {
            val sessionId = activeSessionId ?: return
            val current = _playbackStates.value[sessionId] ?: return
            if (current.state != TtsPlaybackState.PLAYING) return

            val paused = mediaEngine.pause()
            if (paused.isSuccess) {
                publishSnapshotLocked(
                    current.copy(
                        state = TtsPlaybackState.PAUSED,
                        positionMillis = mediaEngine.currentPositionMillis(),
                        statusDetail = "Playback paused because FlowBridge moved to background.",
                        updatedAtMillis = clock(),
                    ),
                )
            } else {
                stopEngineLocked()
                publishSnapshotLocked(
                    current.copy(
                        state = TtsPlaybackState.READY,
                        positionMillis = 0L,
                        statusDetail = "Playback stopped because FlowBridge moved to background.",
                        updatedAtMillis = clock(),
                    ),
                )
            }
        }
    }

    override fun cancelAndReleaseSession(replySessionId: String) {
        synchronized(lock) {
            if (activeSessionId == replySessionId) {
                stopEngineLocked()
            }
            _playbackStates.update { it - replySessionId }
        }
    }

    override fun releaseAll() {
        synchronized(lock) {
            stopEngineLocked()
            _playbackStates.value = emptyMap()
        }
    }

    private fun handleEngineCompleted(replySessionId: String, token: Long) {
        synchronized(lock) {
            if (activeSessionId != replySessionId || activeToken != token) return
            val current = _playbackStates.value[replySessionId]
            stopEngineLocked()
            if (current != null) {
                publishSnapshotLocked(
                    current.copy(
                        state = TtsPlaybackState.COMPLETED,
                        positionMillis = current.durationMillis,
                        statusDetail = "TTS playback completed",
                        errorMessage = null,
                        updatedAtMillis = clock(),
                    ),
                )
            }
        }
    }

    private fun handleEngineError(replySessionId: String, token: Long, message: String) {
        synchronized(lock) {
            if (activeSessionId != replySessionId || activeToken != token) return
            val current = _playbackStates.value[replySessionId]
            stopEngineLocked()
            publishSnapshotLocked(
                (current ?: TtsPlaybackSnapshot(replySessionId = replySessionId, state = TtsPlaybackState.FAILED))
                    .copy(
                        state = TtsPlaybackState.FAILED,
                        errorMessage = message,
                        statusDetail = null,
                        updatedAtMillis = clock(),
                    ),
            )
        }
    }

    private fun handleEngineAudioFocusLost(
        replySessionId: String,
        token: Long,
        transientPause: Boolean,
    ) {
        synchronized(lock) {
            if (activeSessionId != replySessionId || activeToken != token) return
            val current = _playbackStates.value[replySessionId] ?: return
            if (transientPause && current.state == TtsPlaybackState.PLAYING) {
                val pauseResult = mediaEngine.pause()
                if (pauseResult.isSuccess) {
                    publishSnapshotLocked(
                        current.copy(
                            state = TtsPlaybackState.PAUSED,
                            positionMillis = mediaEngine.currentPositionMillis(),
                            statusDetail = "Playback paused due to audio interruption.",
                            updatedAtMillis = clock(),
                        ),
                    )
                    return
                }
            }
            stopEngineLocked()
            publishSnapshotLocked(
                current.copy(
                    state = TtsPlaybackState.READY,
                    positionMillis = 0L,
                    statusDetail = "Playback stopped because another app took audio focus.",
                    updatedAtMillis = clock(),
                ),
            )
        }
    }

    private fun handleEngineBecomingNoisy(replySessionId: String, token: Long) {
        synchronized(lock) {
            if (activeSessionId != replySessionId || activeToken != token) return
            val current = _playbackStates.value[replySessionId] ?: return
            if (current.state == TtsPlaybackState.PLAYING) {
                val pauseResult = mediaEngine.pause()
                if (pauseResult.isSuccess) {
                    publishSnapshotLocked(
                        current.copy(
                            state = TtsPlaybackState.PAUSED,
                            positionMillis = mediaEngine.currentPositionMillis(),
                            statusDetail = "Playback paused when audio output route changed.",
                            updatedAtMillis = clock(),
                        ),
                    )
                } else {
                    stopEngineLocked()
                    publishSnapshotLocked(
                        current.copy(
                            state = TtsPlaybackState.READY,
                            positionMillis = 0L,
                            statusDetail = "Playback stopped when audio output route changed.",
                            updatedAtMillis = clock(),
                        ),
                    )
                }
            }
        }
    }

    private fun stopAndMarkPreviousReadyLocked(previousSessionId: String) {
        stopEngineLocked()
        val prevSnapshot = _playbackStates.value[previousSessionId] ?: return
        val stillValid = validatePlayableRecordLocked(previousSessionId).isSuccess
        if (stillValid) {
            publishSnapshotLocked(
                prevSnapshot.copy(
                    state = TtsPlaybackState.READY,
                    positionMillis = 0L,
                    statusDetail = "Stopped because another reply session was selected.",
                    errorMessage = null,
                    updatedAtMillis = clock(),
                ),
            )
        } else {
            _playbackStates.update { it - previousSessionId }
        }
    }

    private fun stopEngineLocked() {
        activeSessionId = null
        activeToken++
        mediaEngine.stopAndRelease()
    }

    private fun validatePlayableRecordLocked(replySessionId: String): Result<TtsBridgeAudioRecord> {
        if (replySessionId.isBlank()) {
            return Result.failure(IllegalArgumentException("replySessionId cannot be blank."))
        }
        val session = sessionProvider(replySessionId)
            ?: return Result.failure(IllegalStateException("Reply session not found."))
        if (session.status.isTerminal) {
            return Result.failure(
                IllegalStateException("Reply session is terminal (${session.status.name}); playback blocked."),
            )
        }
        val record = ttsBridgeStorage.getTtsAudio(replySessionId)
            ?: return Result.failure(IllegalStateException("No cached TTS WAV file available for this session."))
        if (record.replySessionId != replySessionId) {
            return Result.failure(IllegalStateException("TTS audio session mismatch."))
        }

        val file = File(record.filePath)
        if (!file.exists() || !file.isFile || file.length() != record.byteSize) {
            return Result.failure(IllegalStateException("TTS WAV file missing or modified on disk."))
        }

        val wavBytes = runCatching { file.readBytes() }.getOrElse { ex ->
            return Result.failure(
                IllegalStateException("Unable to read TTS WAV file: ${ex.message}", ex),
            )
        }
        WavHeaderCodec.validateWavBytes(
            wavBytes = wavBytes,
            minDurationMs = PrivateCacheTtsBridgeStorage.MIN_TTS_DURATION_MS,
        ).getOrElse { error ->
            return Result.failure(
                IllegalStateException("Invalid TTS WAV format: ${error.message}", error),
            )
        }

        return Result.success(record)
    }

    private fun publishSnapshotLocked(snapshot: TtsPlaybackSnapshot) {
        _playbackStates.update { current ->
            current + (snapshot.replySessionId to snapshot)
        }
    }
}
