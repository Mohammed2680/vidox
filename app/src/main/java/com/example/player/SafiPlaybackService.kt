package com.example.player

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.SafiApplication
import com.example.player.music.MusicSleepTimerManager

class SafiPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var sleepTimerManager: MusicSleepTimerManager? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastKnownMediaIndex: Int = 0

    private val sleepTimerRunnable = Runnable {
        sleepTimerManager?.onTimerTrigger()
    }

    private val servicePlayerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = mediaSession?.player ?: return
            val prevIdx = lastKnownMediaIndex
            val newIdx = player.currentMediaItemIndex
            lastKnownMediaIndex = newIdx

            val isAutoOrRepeat = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            if (isAutoOrRepeat) {
                val shouldPause = sleepTimerManager?.shouldPauseOnAutoTransition(
                    previousMediaIndex = prevIdx,
                    newMediaIndex = newIdx,
                    mediaItemCount = player.mediaItemCount,
                    isRepeatTransition = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                ) ?: false
                if (shouldPause) {
                    player.pause()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                sleepTimerManager?.onPlaybackEnded()
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as? SafiApplication
        val audioEngine = app?.musicAudioEngine
        sleepTimerManager = app?.musicSleepTimerManager

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val renderersFactory = if (audioEngine != null) {
            object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(
                            arrayOf(audioEngine.dspProcessor, audioEngine.fftProcessor)
                        )
                        .build()
                }
            }
        } else {
            DefaultRenderersFactory(this)
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(this, extractorsFactory)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        audioEngine?.settings?.value?.let { s ->
            player.playbackParameters = PlaybackParameters(s.speed, s.pitch)
            player.volume = s.volume
        }
        player.addListener(servicePlayerListener)
        lastKnownMediaIndex = player.currentMediaItemIndex

        sleepTimerManager?.attachServiceCallbacks(
            onPauseNow = {
                mainHandler.post {
                    mediaSession?.player?.pause()
                }
            },
            onScheduleExactDelay = { delayMs ->
                mainHandler.removeCallbacks(sleepTimerRunnable)
                mainHandler.postDelayed(sleepTimerRunnable, delayMs.coerceAtLeast(0L))
            },
            onCancelScheduledDelay = {
                mainHandler.removeCallbacks(sleepTimerRunnable)
            }
        )

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == MusicSleepTimerManager.ACTION_SLEEP_TIMER_EXPIRED) {
            val gen = intent.getLongExtra(MusicSleepTimerManager.EXTRA_TIMER_GENERATION, -1L)
                .takeIf { it > 0L }
            val targetElapsed = intent.getLongExtra(MusicSleepTimerManager.EXTRA_TARGET_ELAPSED_MS, -1L)
                .takeIf { it > 0L }
            val expired = sleepTimerManager?.onTimerTrigger(
                expectedGeneration = gen,
                targetElapsedFromIntent = targetElapsed
            ) ?: false
            if (expired) {
                mediaSession?.player?.pause()
            }
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(sleepTimerRunnable)
        sleepTimerManager?.detachServiceCallbacks()
        mediaSession?.run {
            player.removeListener(servicePlayerListener)
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
