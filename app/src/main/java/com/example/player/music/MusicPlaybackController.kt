package com.example.player.music

import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.music.MusicLibraryRepository
import com.example.player.SafiPlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MusicPlayerUiState(
    val libraryTracks: List<MusicTrack> = emptyList(),
    val folderUris: Set<String> = emptySet(),
    val playlists: List<MusicPlaylist> = emptyList(),
    val queue: List<MusicTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: MusicRepeatMode = MusicRepeatMode.OFF,
    val settings: MusicAudioSettings = MusicAudioSettings(),
    val libraryGroup: MusicLibraryGroup = MusicLibraryGroup.SONGS,
    val librarySort: MusicLibrarySort = MusicLibrarySort.DATE_DESC,
    val hasAudioPermission: Boolean = false,
    val isScanningLibrary: Boolean = false,
    val errorMessageEn: String? = null,
    val errorMessageAr: String? = null,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val activeRandomVisualizerStyle: VisualizerStyle? = null,
    val favoriteTrackIds: Set<String> = emptySet()
) {
    val currentTrack: MusicTrack?
        get() = queue.getOrNull(currentIndex)

    fun isFavorite(trackId: String): Boolean = trackId in favoriteTrackIds

    /**
     * Resolves the style actually rendered on screen.
     * Preserves [MusicAudioSettings.visualizerStyle] untouched as the user's saved manual choice.
     */
    val effectiveVisualizerStyle: VisualizerStyle
        get() = if (settings.visualizerEnabled &&
            settings.visualizerSelectionMode == VisualizerSelectionMode.RANDOM_AUTO &&
            activeRandomVisualizerStyle != null
        ) {
            activeRandomVisualizerStyle
        } else {
            settings.visualizerStyle
        }
}

/**
 * Coordinates background music playback via Media3 [MediaController] connected to
 * [SafiPlaybackService], manages queue/shuffle/repeat/playlists, syncs real-time DSP
 * & FFT settings, and throttles progress & FFT capture when UI is hidden or paused.
 */
class MusicPlaybackController(
    private val context: Context,
    private val repository: MusicLibraryRepository,
    val audioEngine: MusicAudioEngine,
    val sleepTimerManager: MusicSleepTimerManager = MusicSleepTimerManager(context),
    private val styleRandom: kotlin.random.Random = kotlin.random.Random.Default
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(
        MusicPlayerUiState(
            settings = audioEngine.settings.value,
            sleepTimer = sleepTimerManager.state.value
        )
    )
    val state: StateFlow<MusicPlayerUiState> = _state.asStateFlow()

    val spectrum: StateFlow<SpectrumSnapshot> = audioEngine.spectrum
    val sleepTimer: StateFlow<SleepTimerState> = sleepTimerManager.state

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var pendingStartAction: ((MediaController) -> Unit)? = null
    private var progressJob: Job? = null
    private var sleepTickerJob: Job? = null
    private var scanJob: Job? = null
    private var mediaObserverJob: Job? = null
    private var mediaStoreObserver: ContentObserver? = null
    private var isUiVisible = false
    private var lastRandomStyleTrackId: String? = null
    private val retriedSniffTrackIds = mutableSetOf<String>()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            syncCaptureState()
            if (isPlaying) startProgressPolling() else stopProgressPolling()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val controller = mediaController
            _state.update { s ->
                val dur = controller?.duration?.takeIf { it > 0L } ?: s.currentTrack?.durationMs ?: s.durationMs
                s.copy(isBuffering = buffering, durationMs = dur)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController ?: return
            val idx = controller.currentMediaItemIndex
            val dur = controller.duration.takeIf { it > 0L }
                ?: _state.value.queue.getOrNull(idx)?.durationMs
                ?: 0L
            _state.update { s ->
                if (idx in s.queue.indices) {
                    s.copy(currentIndex = idx, positionMs = 0L, durationMs = dur, errorMessageAr = null, errorMessageEn = null)
                } else {
                    s
                }
            }
            if (idx in _state.value.queue.indices) {
                maybeRollRandomVisualizerForTrack(_state.value.queue[idx], forceNew = false)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val currentState = _state.value
            val failingTrack = currentState.currentTrack
            val isContainerParseError =
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
            val controller = mediaController
            // Retry once without forcing MIME type so Media3 ExoPlayer sniffs real magic bytes
            // (fixes WhatsApp AUD-*-WA* files whose MediaStore MIME or extension is missing/wrong).
            if (isContainerParseError && failingTrack != null && controller != null &&
                retriedSniffTrackIds.add(failingTrack.id)
            ) {
                val idx = currentState.currentIndex
                if (idx in 0 until controller.mediaItemCount) {
                    val mimeLessItem = toMediaItem(failingTrack, forceSniff = true)
                    _state.update {
                        it.copy(
                            isBuffering = true,
                            errorMessageEn = null,
                            errorMessageAr = null
                        )
                    }
                    controller.replaceMediaItem(idx, mimeLessItem)
                    controller.prepare()
                    controller.play()
                    return
                }
            }

            val isCodecOrFormat = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
            val enMsg = if (isCodecOrFormat) {
                "This audio format or codec isn't supported on your device\n(${error.errorCodeName})"
            } else {
                "Unable to play this audio file\n(${error.errorCodeName})"
            }
            val arMsg = if (isCodecOrFormat) {
                "هذا التنسيق أو الترميز الصوتي غير مدعوم على جهازك\n(${error.errorCodeName})"
            } else {
                "تعذر تشغيل هذا الملف الصوتي\n(${error.errorCodeName})"
            }
            _state.update { it.copy(isPlaying = false, isBuffering = false, errorMessageEn = enMsg, errorMessageAr = arMsg) }
            syncCaptureState()
            stopProgressPolling()
        }
    }

    init {
        scope.launch {
            val savedSettings = repository.audioSettingsFlow.first()
            val savedShuffle = repository.shuffleFlow.first()
            val savedRepeat = repository.repeatModeFlow.first()
            audioEngine.applySettings(savedSettings)
            _state.update {
                it.copy(
                    settings = savedSettings,
                    shuffleEnabled = savedShuffle,
                    repeatMode = savedRepeat
                )
            }
            mediaController?.let { mc ->
                mc.playbackParameters = PlaybackParameters(savedSettings.speed, savedSettings.pitch)
                mc.volume = savedSettings.volume
                mc.shuffleModeEnabled = savedShuffle
                mc.repeatMode = savedRepeat.toMedia3RepeatMode()
            }
        }
        scope.launch {
            repository.folderUrisFlow.collect { folders ->
                _state.update { it.copy(folderUris = folders) }
            }
        }
        scope.launch {
            repository.playlistsFlow.collect { pls ->
                _state.update { it.copy(playlists = pls) }
            }
        }
        scope.launch {
            repository.favoriteTrackIdsFlow.collect { favs ->
                _state.update { it.copy(favoriteTrackIds = favs) }
            }
        }
        scope.launch {
            sleepTimerManager.state.collect { timerState ->
                _state.update { it.copy(sleepTimer = timerState) }
                if (isUiVisible && timerState.mode == SleepTimerMode.DURATION) {
                    startSleepTicker()
                } else {
                    stopSleepTicker()
                }
            }
        }
        scope.launch {
            val granted = repository.hasAudioReadPermission()
            _state.update { it.copy(hasAudioPermission = granted) }
            if (granted) {
                registerMediaStoreObserver()
            }
            refreshLibrary()
        }
    }

    fun onAudioPermissionResult(granted: Boolean) {
        val actual = granted || repository.hasAudioReadPermission()
        _state.update { it.copy(hasAudioPermission = actual) }
        if (actual) {
            registerMediaStoreObserver()
            refreshLibrary()
        }
    }

    fun syncAudioPermissionState() {
        val granted = repository.hasAudioReadPermission()
        val previouslyGranted = _state.value.hasAudioPermission
        if (granted != previouslyGranted) {
            _state.update { it.copy(hasAudioPermission = granted) }
            if (granted) {
                registerMediaStoreObserver()
                refreshLibrary()
            } else {
                unregisterMediaStoreObserver()
            }
        }
    }

    fun setLibraryGroup(group: MusicLibraryGroup) {
        _state.update { it.copy(libraryGroup = group) }
    }

    fun setLibrarySort(sort: MusicLibrarySort) {
        _state.update { it.copy(librarySort = sort) }
    }

    private fun registerMediaStoreObserver() {
        if (mediaStoreObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scheduleDebouncedRefresh()
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            mediaStoreObserver = observer
        }
    }

    private fun unregisterMediaStoreObserver() {
        mediaObserverJob?.cancel()
        mediaObserverJob = null
        mediaStoreObserver?.let { obs ->
            runCatching { context.contentResolver.unregisterContentObserver(obs) }
        }
        mediaStoreObserver = null
    }

    private fun scheduleDebouncedRefresh() {
        mediaObserverJob?.cancel()
        mediaObserverJob = scope.launch {
            delay(1200L)
            refreshLibrary()
        }
    }

    fun setUiVisible(visible: Boolean) {
        isUiVisible = visible
        syncCaptureState()
        if (visible && _state.value.isPlaying) {
            startProgressPolling()
        } else if (!visible) {
            stopProgressPolling()
        }
        if (visible && sleepTimerManager.state.value.mode == SleepTimerMode.DURATION) {
            sleepTimerManager.refreshRemaining()
            startSleepTicker()
        } else if (!visible) {
            stopSleepTicker()
        }
    }

    private fun startSleepTicker() {
        if (sleepTickerJob?.isActive == true) return
        sleepTickerJob = scope.launch {
            while (isActive && isUiVisible && sleepTimerManager.state.value.mode == SleepTimerMode.DURATION) {
                sleepTimerManager.refreshRemaining()
                delay(1000L)
            }
        }
    }

    private fun stopSleepTicker() {
        sleepTickerJob?.cancel()
        sleepTickerJob = null
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerManager.setDurationMinutes(minutes)
    }

    fun setSleepTimerCustom(hours: Int, minutes: Int): Boolean =
        sleepTimerManager.setDuration(hours, minutes)

    fun setSleepTimerEndOfTrack() {
        sleepTimerManager.setEndOfTrack(_state.value.currentTrack?.id)
    }

    fun setSleepTimerEndOfPlaylist() {
        sleepTimerManager.setEndOfPlaylist()
    }

    fun cancelSleepTimer() {
        sleepTimerManager.cancelTimer(notifyUser = true)
    }

    fun clearSleepTimerNotice() {
        sleepTimerManager.clearStatusNotice()
    }

    private fun syncCaptureState() {
        val active = isUiVisible && _state.value.isPlaying && _state.value.settings.visualizerEnabled
        audioEngine.setSpectrumCaptureActive(active)
    }

    private fun startProgressPolling() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val mc = mediaController
                if (mc != null && isUiVisible) {
                    val pos = mc.currentPosition.coerceAtLeast(0L)
                    val dur = mc.duration.takeIf { it > 0L } ?: _state.value.durationMs
                    _state.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(250L)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun ensureController(onReady: (MediaController) -> Unit) {
        val existing = mediaController
        if (existing != null) {
            onReady(existing)
            return
        }
        pendingStartAction = onReady
        if (controllerFuture != null) return

        val token = SessionToken(context, ComponentName(context, SafiPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val mc = future.get()
                mediaController = mc
                mc.addListener(playerListener)
                val s = _state.value
                mc.playbackParameters = PlaybackParameters(s.settings.speed, s.settings.pitch)
                mc.volume = s.settings.volume
                mc.shuffleModeEnabled = s.shuffleEnabled
                mc.repeatMode = s.repeatMode.toMedia3RepeatMode()
                val action = pendingStartAction
                pendingStartAction = null
                action?.invoke(mc)
            }.onFailure {
                controllerFuture = null
                pendingStartAction = null
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun playTrack(track: MusicTrack, queueTracks: List<MusicTrack> = listOf(track)) {
        val normalizedQueue = if (queueTracks.isEmpty()) listOf(track) else queueTracks
        val startIdx = normalizedQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        retriedSniffTrackIds.remove(track.id)
        _state.update {
            it.copy(
                queue = normalizedQueue,
                currentIndex = startIdx,
                positionMs = 0L,
                durationMs = track.durationMs,
                errorMessageEn = null,
                errorMessageAr = null
            )
        }
        maybeRollRandomVisualizerForTrack(track, forceNew = false)
        ensureController { mc ->
            val mediaItems = normalizedQueue.map(::toMediaItem)
            mc.setMediaItems(mediaItems, startIdx, 0L)
            mc.playbackParameters = PlaybackParameters(_state.value.settings.speed, _state.value.settings.pitch)
            mc.volume = _state.value.settings.volume
            mc.shuffleModeEnabled = _state.value.shuffleEnabled
            mc.repeatMode = _state.value.repeatMode.toMedia3RepeatMode()
            mc.prepare()
            mc.play()
        }
    }

    fun playExternalAudio(track: MusicTrack) {
        val currentQueue = _state.value.queue
        val existingIdx = currentQueue.indexOfFirst { it.uri == track.uri }
        if (existingIdx >= 0) {
            playQueueIndex(existingIdx)
        } else {
            val nextQueue = listOf(track) + _state.value.libraryTracks.filterNot { it.uri == track.uri }
            playTrack(track, nextQueue)
        }
    }

    fun playQueueIndex(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        retriedSniffTrackIds.remove(q[index].id)
        _state.update {
            it.copy(
                currentIndex = index,
                positionMs = 0L,
                durationMs = q[index].durationMs,
                errorMessageEn = null,
                errorMessageAr = null
            )
        }
        maybeRollRandomVisualizerForTrack(q[index], forceNew = false)
        ensureController { mc ->
            if (mc.mediaItemCount == q.size) {
                mc.seekTo(index, 0L)
                mc.play()
            } else {
                mc.setMediaItems(q.map(::toMediaItem), index, 0L)
                mc.prepare()
                mc.play()
            }
        }
    }

    fun addToQueue(track: MusicTrack) {
        if (_state.value.queue.isEmpty()) {
            playTrack(track)
            return
        }
        if (_state.value.queue.any { it.id == track.id }) return
        _state.update { it.copy(queue = it.queue + track) }
        mediaController?.addMediaItem(toMediaItem(track))
    }

    fun removeFromQueue(index: Int) {
        val s = _state.value
        if (index !in s.queue.indices) return
        val newQueue = s.queue.toMutableList().apply { removeAt(index) }
        val newIdx = when {
            newQueue.isEmpty() -> -1
            index < s.currentIndex -> s.currentIndex - 1
            index == s.currentIndex -> s.currentIndex.coerceAtMost(newQueue.lastIndex)
            else -> s.currentIndex
        }
        _state.update { it.copy(queue = newQueue, currentIndex = newIdx) }
        mediaController?.removeMediaItem(index)
        if (newQueue.isEmpty()) {
            mediaController?.stop()
            syncCaptureState()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val q = _state.value.queue
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        val mutable = q.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val cur = _state.value.currentIndex
        val newCur = when {
            cur == fromIndex -> toIndex
            fromIndex < cur && toIndex >= cur -> cur - 1
            fromIndex > cur && toIndex <= cur -> cur + 1
            else -> cur
        }
        _state.update { it.copy(queue = mutable, currentIndex = newCur) }
        mediaController?.moveMediaItem(fromIndex, toIndex)
    }

    fun togglePlayPause() {
        ensureController { mc ->
            if (mc.isPlaying) {
                mc.pause()
            } else {
                if (mc.mediaItemCount == 0 && _state.value.currentTrack != null) {
                    val idx = _state.value.currentIndex.coerceAtLeast(0)
                    mc.setMediaItems(_state.value.queue.map(::toMediaItem), idx, _state.value.positionMs)
                    mc.prepare()
                }
                mc.play()
            }
        }
    }

    fun skipNext() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val mc = mediaController
        if (mc != null && mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
            mc.play()
        } else {
            val nextIdx = (s.currentIndex + 1) % s.queue.size
            playQueueIndex(nextIdx)
        }
    }

    fun skipPrevious() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val mc = mediaController
        if (mc != null && mc.currentPosition > 3000L) {
            mc.seekTo(0L)
        } else if (mc != null && mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
            mc.play()
        } else {
            val prevIdx = if (s.currentIndex <= 0) s.queue.lastIndex else s.currentIndex - 1
            playQueueIndex(prevIdx)
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(positionMs))
        _state.update { it.copy(positionMs = clamped) }
        mediaController?.seekTo(clamped)
    }

    fun toggleShuffle() {
        val next = !_state.value.shuffleEnabled
        _state.update { it.copy(shuffleEnabled = next) }
        mediaController?.shuffleModeEnabled = next
        scope.launch { repository.saveShuffle(next) }
    }

    fun cycleRepeatMode() {
        val next = _state.value.repeatMode.next()
        _state.update { it.copy(repeatMode = next) }
        mediaController?.repeatMode = next.toMedia3RepeatMode()
        scope.launch { repository.saveRepeatMode(next) }
    }

    fun updateSettings(newSettings: MusicAudioSettings) {
        val norm = newSettings.normalized()
        audioEngine.applySettings(norm)
        val shouldClearRandom = !norm.visualizerEnabled ||
            norm.visualizerSelectionMode != VisualizerSelectionMode.RANDOM_AUTO
        if (shouldClearRandom) {
            lastRandomStyleTrackId = null
        }
        _state.update {
            it.copy(
                settings = norm,
                activeRandomVisualizerStyle = if (shouldClearRandom) null else it.activeRandomVisualizerStyle
            )
        }
        mediaController?.let { mc ->
            mc.playbackParameters = PlaybackParameters(norm.speed, norm.pitch)
            mc.volume = norm.volume
        }
        syncCaptureState()
        scope.launch { repository.saveAudioSettings(norm) }
    }

    fun setVisualizerSelectionMode(mode: VisualizerSelectionMode) {
        val current = _state.value
        val updated = current.settings.copy(visualizerSelectionMode = mode)
        updateSettings(updated)
        if (mode == VisualizerSelectionMode.RANDOM_AUTO && updated.visualizerEnabled) {
            current.currentTrack?.let { maybeRollRandomVisualizerForTrack(it, forceNew = true) }
        }
    }

    fun selectManualVisualizerStyle(style: VisualizerStyle) {
        lastRandomStyleTrackId = null
        val updated = _state.value.settings.copy(
            visualizerStyle = style,
            visualizerSelectionMode = VisualizerSelectionMode.MANUAL
        )
        updateSettings(updated)
    }

    /**
     * Rolls a random style strictly when RANDOM_AUTO mode is enabled AND a new track begins.
     * Performs zero work when disabled or while the same track continues playing.
     */
    internal fun maybeRollRandomVisualizerForTrack(track: MusicTrack, forceNew: Boolean = false) {
        val current = _state.value
        if (!current.settings.visualizerEnabled ||
            current.settings.visualizerSelectionMode != VisualizerSelectionMode.RANDOM_AUTO
        ) {
            return
        }
        if (!forceNew && lastRandomStyleTrackId == track.id && current.activeRandomVisualizerStyle != null) {
            return
        }
        val previous = current.activeRandomVisualizerStyle ?: current.settings.visualizerStyle
        val next = pickNextRandomVisualizerStyle(previous = previous, random = styleRandom)
        lastRandomStyleTrackId = track.id
        _state.update { it.copy(activeRandomVisualizerStyle = next) }
    }

    fun applyPreset(preset: EqualizerPreset) {
        updateSettings(_state.value.settings.withPreset(preset))
    }

    fun updateBandGain(bandIndex: Int, gainDb: Float) {
        val current = _state.value.settings
        val updatedBands = current.bandGainsDb.toMutableList().apply {
            if (bandIndex in indices) this[bandIndex] = gainDb.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB)
        }
        updateSettings(current.copy(bandGainsDb = updatedBands, preset = EqualizerPreset.CUSTOM))
    }

    fun resetAudioControls() {
        val current = _state.value.settings
        updateSettings(
            current.copy(
                eqEnabled = true,
                preset = EqualizerPreset.FLAT,
                bandGainsDb = List(EQ_BAND_FREQUENCIES_HZ.size) { 0f },
                bassBoost = 0f,
                treble = 0f,
                balance = 0f,
                volume = 1f,
                speed = 1f,
                pitch = 1f,
                limiterEnabled = true
            )
        )
    }

    fun stopAndClear() {
        mediaController?.stop()
        mediaController?.clearMediaItems()
        stopProgressPolling()
        _state.update { it.copy(queue = emptyList(), currentIndex = -1, isPlaying = false, positionMs = 0L, durationMs = 0L) }
        syncCaptureState()
    }

    fun clearError() {
        _state.update { it.copy(errorMessageEn = null, errorMessageAr = null) }
    }

    fun refreshLibrary() {
        scanJob?.cancel()
        scanJob = scope.launch {
            val hasPerm = repository.hasAudioReadPermission()
            _state.update { it.copy(isScanningLibrary = true, hasAudioPermission = hasPerm) }
            val tracks = repository.loadAllTracks()
            _state.update { it.copy(libraryTracks = tracks, isScanningLibrary = false) }
        }
    }

    fun addMusicFolder(treeUri: Uri) {
        scope.launch {
            repository.addFolderUri(treeUri)
            refreshLibrary()
        }
    }

    fun removeMusicFolder(treeUriString: String) {
        scope.launch {
            repository.removeFolderUri(treeUriString)
            refreshLibrary()
        }
    }

    fun addMusicFiles(uris: List<Uri>) {
        scope.launch {
            repository.addTrackUris(uris)
            refreshLibrary()
        }
    }

    fun createPlaylist(name: String, initialTrackIds: List<String> = emptyList()) {
        scope.launch { repository.createPlaylist(name, initialTrackIds) }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        scope.launch { repository.renamePlaylist(playlistId, newName) }
    }

    fun deletePlaylist(playlistId: String) {
        scope.launch { repository.deletePlaylist(playlistId) }
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        scope.launch { repository.addTrackToPlaylist(playlistId, trackId) }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        scope.launch { repository.removeTrackFromPlaylist(playlistId, trackId) }
    }

    fun toggleFavorite(trackId: String) {
        if (trackId.isBlank()) return
        _state.update { s ->
            val nextFavs = if (trackId in s.favoriteTrackIds) {
                s.favoriteTrackIds - trackId
            } else {
                s.favoriteTrackIds + trackId
            }
            s.copy(favoriteTrackIds = nextFavs)
        }
        scope.launch {
            repository.toggleFavoriteTrack(trackId)
        }
    }

    fun releaseController() {
        stopProgressPolling()
        stopSleepTicker()
        unregisterMediaStoreObserver()
        scanJob?.cancel()
        scanJob = null
        audioEngine.setSpectrumCaptureActive(false)
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    internal fun toMediaItem(track: MusicTrack, forceSniff: Boolean = false): MediaItem {
        val extras = Bundle().apply {
            putString("vidox_track_id", track.id)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist.takeIf { it.isNotBlank() })
            .setAlbumTitle(track.album.takeIf { it.isNotBlank() })
            .setExtras(extras)
            .build()
        val builder = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.parse(track.uri))
            .setMediaMetadata(meta)
        val mime = track.mimeType?.trim()?.takeIf { it.isNotEmpty() }
        if (!forceSniff && mime != null && !shouldOmitMimeTypeForSniff(track)) {
            builder.setMimeType(mime)
        }
        return builder.build()
    }

    private fun MusicRepeatMode.toMedia3RepeatMode(): Int = when (this) {
        MusicRepeatMode.OFF -> Player.REPEAT_MODE_OFF
        MusicRepeatMode.ALL -> Player.REPEAT_MODE_ALL
        MusicRepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    companion object {
        private val WHATSAPP_AUDIO_REGEX = Regex("^(AUD|PTT)-\\d{8}-WA\\d+", RegexOption.IGNORE_CASE)

        /**
         * Returns true when a track's MIME type should be omitted so Media3 ExoPlayer sniffs
         * actual container magic bytes instead of failing with ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED.
         * Targets WhatsApp audio files, blank/generic MIMEs, and local files without clear extensions.
         */
        internal fun shouldOmitMimeTypeForSniff(track: MusicTrack): Boolean {
            val mime = track.mimeType?.trim()?.lowercase().orEmpty()
            if (mime.isEmpty() || mime == "audio/*" || mime == "*/*" || mime == "application/octet-stream") {
                return true
            }
            val isLocalUri = track.uri.startsWith("content://", ignoreCase = true) ||
                track.uri.startsWith("file://", ignoreCase = true)
            if (!isLocalUri) return false

            val title = track.title.trim()
            if (WHATSAPP_AUDIO_REGEX.containsMatchIn(title)) return true
            if (track.formatLabel.equals("AUDIO", ignoreCase = true)) return true
            val hasUriExt = ExternalAudioIntentResolver.extractExtension(track.uri) != null
            val hasTitleExt = ExternalAudioIntentResolver.extractExtension(title) != null
            return !hasUriExt && !hasTitleExt
        }
    }
}
