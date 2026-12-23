package com.example.player.music

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.player.SafiPlaybackService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Application-scoped monotonic sleep timer shared directly between [SafiPlaybackService]
 * and [MusicPlaybackController] so expiration pauses audio accurately even when the UI
 * is closed or the screen is locked.
 *
 * Uses [SystemClock.elapsedRealtime] (immune to wall-clock changes) plus an [AlarmManager]
 * wakeup safety net without declaring restricted exact-alarm permissions.
 */
class MusicSleepTimerManager(
    private val context: Context,
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val isTestMode: Boolean = false
) {
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    @Volatile
    private var directPauseCallback: (() -> Unit)? = null

    @Volatile
    private var directScheduleCallback: ((Long) -> Unit)? = null

    @Volatile
    private var directCancelCallback: (() -> Unit)? = null

    @Volatile
    private var generation: Long = 0L

    fun attachServiceCallbacks(
        onPauseNow: () -> Unit,
        onScheduleExactDelay: (delayMs: Long) -> Unit,
        onCancelScheduledDelay: () -> Unit
    ) {
        directPauseCallback = onPauseNow
        directScheduleCallback = onScheduleExactDelay
        directCancelCallback = onCancelScheduledDelay

        val current = _state.value
        if (current.mode == SleepTimerMode.DURATION && current.targetElapsedMs > 0L) {
            val remaining = current.targetElapsedMs - elapsedRealtimeMs()
            if (remaining <= EXPIRY_TOLERANCE_MS) {
                executeExpiration()
            } else {
                onScheduleExactDelay(remaining)
            }
        }
    }

    fun detachServiceCallbacks() {
        directPauseCallback = null
        directScheduleCallback = null
        directCancelCallback = null
    }

    fun setDuration(hours: Int, minutes: Int): Boolean {
        val safeHours = hours.coerceIn(0, 23)
        val safeMinutes = minutes.coerceIn(0, 59)
        val totalMs = ((safeHours * 60L) + safeMinutes) * 60_000L
        if (totalMs <= 0L) return false
        setDurationMs(totalMs)
        return true
    }

    fun setDurationMinutes(minutes: Int): Boolean {
        val safe = minutes.coerceIn(1, 24 * 60)
        setDurationMs(safe * 60_000L)
        return true
    }

    fun setDurationMs(durationMs: Long) {
        if (durationMs <= 0L) {
            cancelTimer()
            return
        }
        val gen = ++generation
        cancelAlarmAndDelay()

        val now = elapsedRealtimeMs()
        val target = now + durationMs
        val formatted = formatDurationLabel(durationMs)

        _state.value = SleepTimerState(
            mode = SleepTimerMode.DURATION,
            targetElapsedMs = target,
            totalDurationMs = durationMs,
            remainingMs = durationMs,
            armedTrackId = null,
            statusNoticeEn = "Sleep timer set for $formatted",
            statusNoticeAr = "تم تفعيل مؤقت النوم لمدة $formatted"
        )

        scheduleAlarm(target, gen)
        directScheduleCallback?.invoke(durationMs)
        postNotification(
            title = "VIDOX • Sleep Timer",
            text = "Music will pause in $formatted",
            ongoing = false
        )
    }

    fun setEndOfTrack(currentTrackId: String?) {
        ++generation
        cancelAlarmAndDelay()
        _state.value = SleepTimerState(
            mode = SleepTimerMode.END_OF_TRACK,
            armedTrackId = currentTrackId,
            statusNoticeEn = "Music will stop after the current song",
            statusNoticeAr = "سيتوقف التشغيل بعد انتهاء الأغنية الحالية"
        )
        postNotification(
            title = "VIDOX • Sleep Timer",
            text = "Will stop at end of current song",
            ongoing = false
        )
    }

    fun setEndOfPlaylist() {
        ++generation
        cancelAlarmAndDelay()
        _state.value = SleepTimerState(
            mode = SleepTimerMode.END_OF_PLAYLIST,
            statusNoticeEn = "Music will stop after the playlist ends",
            statusNoticeAr = "سيتوقف التشغيل بعد انتهاء قائمة التشغيل"
        )
        postNotification(
            title = "VIDOX • Sleep Timer",
            text = "Will stop at end of playlist",
            ongoing = false
        )
    }

    fun cancelTimer(notifyUser: Boolean = true) {
        ++generation
        cancelAlarmAndDelay()
        _state.value = SleepTimerState(
            mode = SleepTimerMode.OFF,
            statusNoticeEn = if (notifyUser) "Sleep timer cancelled" else null,
            statusNoticeAr = if (notifyUser) "تم إلغاء مؤقت النوم" else null
        )
        dismissNotification()
    }

    fun clearStatusNotice() {
        _state.update { it.copy(statusNoticeEn = null, statusNoticeAr = null) }
    }

    /**
     * Refreshes [SleepTimerState.remainingMs] while UI is visible. Does not trigger
     * unnecessary state emissions when inactive.
     */
    fun refreshRemaining() {
        val current = _state.value
        if (current.mode != SleepTimerMode.DURATION || current.targetElapsedMs <= 0L) return
        val remaining = (current.targetElapsedMs - elapsedRealtimeMs()).coerceAtLeast(0L)
        if (remaining <= EXPIRY_TOLERANCE_MS) {
            executeExpiration()
        } else {
            _state.update { it.copy(remainingMs = remaining) }
        }
    }

    /**
     * Called when either the service delay coroutine or [AlarmManager] fires.
     * Strictly verifies monotonic elapsed time so playback never stops early.
     *
     * @return true if the timer genuinely expired and playback was paused; false if ignored/rescheduled.
     */
    fun onTimerTrigger(expectedGeneration: Long? = null, targetElapsedFromIntent: Long? = null): Boolean {
        val current = _state.value
        if (current.mode != SleepTimerMode.DURATION) return false
        if (expectedGeneration != null && expectedGeneration != generation) return false
        if (targetElapsedFromIntent != null && targetElapsedFromIntent > 0L &&
            targetElapsedFromIntent != current.targetElapsedMs
        ) {
            return false
        }

        val remaining = current.targetElapsedMs - elapsedRealtimeMs()
        if (remaining > EXPIRY_TOLERANCE_MS) {
            // Woke up early — reschedule remaining time rather than pausing early.
            scheduleAlarm(current.targetElapsedMs, generation)
            directScheduleCallback?.invoke(remaining)
            _state.update { it.copy(remainingMs = remaining) }
            return false
        }

        executeExpiration()
        return true
    }

    /**
     * Called directly from [SafiPlaybackService]'s Player.Listener on automatic track transitions.
     * Returns true when playback should pause immediately.
     */
    fun shouldPauseOnAutoTransition(
        previousMediaIndex: Int,
        newMediaIndex: Int,
        mediaItemCount: Int,
        isRepeatTransition: Boolean
    ): Boolean {
        val current = _state.value
        return when (current.mode) {
            SleepTimerMode.END_OF_TRACK -> {
                executeExpiration(
                    noticeEn = "Stopped at end of song",
                    noticeAr = "تم الإيقاف بعد انتهاء الأغنية"
                )
                true
            }
            SleepTimerMode.END_OF_PLAYLIST -> {
                val reachedEnd = when {
                    mediaItemCount <= 1 -> isRepeatTransition
                    previousMediaIndex >= mediaItemCount - 1 && (newMediaIndex == 0 || isRepeatTransition) -> true
                    else -> false
                }
                if (reachedEnd) {
                    executeExpiration(
                        noticeEn = "Stopped at end of playlist",
                        noticeAr = "تم الإيقاف بعد انتهاء قائمة التشغيل"
                    )
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    /**
     * Called directly from [SafiPlaybackService]'s Player.Listener on [Player.STATE_ENDED].
     */
    fun onPlaybackEnded(): Boolean {
        val current = _state.value
        if (current.mode == SleepTimerMode.END_OF_TRACK || current.mode == SleepTimerMode.END_OF_PLAYLIST) {
            executeExpiration(
                noticeEn = if (current.mode == SleepTimerMode.END_OF_TRACK) "Stopped at end of song" else "Stopped at end of playlist",
                noticeAr = if (current.mode == SleepTimerMode.END_OF_TRACK) "تم الإيقاف بعد انتهاء الأغنية" else "تم الإيقاف بعد انتهاء قائمة التشغيل"
            )
            return true
        }
        return false
    }

    private fun executeExpiration(
        noticeEn: String = "Sleep timer finished • Music paused",
        noticeAr: String = "انتهى مؤقت النوم • تم إيقاف الموسيقى"
    ) {
        ++generation
        cancelAlarmAndDelay()
        _state.value = SleepTimerState(
            mode = SleepTimerMode.OFF,
            statusNoticeEn = noticeEn,
            statusNoticeAr = noticeAr
        )
        directPauseCallback?.invoke()
        postNotification(
            title = "VIDOX • Sleep Timer",
            text = "Playback paused automatically",
            ongoing = false
        )
    }

    private fun scheduleAlarm(targetElapsedMs: Long, gen: Long) {
        if (isTestMode) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent(gen, targetElapsedMs)
        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    targetElapsedMs,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    targetElapsedMs,
                    pendingIntent
                )
            }
        }
    }

    private fun cancelAlarmAndDelay() {
        directCancelCallback?.invoke()
        if (isTestMode) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            alarmManager.cancel(buildAlarmPendingIntent(0L, 0L))
        }
    }

    private fun buildAlarmPendingIntent(gen: Long, targetElapsedMs: Long): PendingIntent {
        val intent = Intent(context, SafiPlaybackService::class.java).apply {
            action = ACTION_SLEEP_TIMER_EXPIRED
            putExtra(EXTRA_TIMER_GENERATION, gen)
            putExtra(EXTRA_TARGET_ELAPSED_MS, targetElapsedMs)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, ALARM_REQUEST_CODE, intent, flags)
        } else {
            PendingIntent.getService(context, ALARM_REQUEST_CODE, intent, flags)
        }
    }

    private fun postNotification(title: String, text: String, ongoing: Boolean) {
        if (isTestMode) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Sleep Timer",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Sleep timer status and completion alerts"
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(channel)
            }
            val notif = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(ongoing)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notif)
        }
    }

    private fun dismissNotification() {
        if (isTestMode) return
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    companion object {
        const val ACTION_SLEEP_TIMER_EXPIRED = "com.vidox.android.action.SLEEP_TIMER_EXPIRED"
        const val EXTRA_TIMER_GENERATION = "extra_timer_generation"
        const val EXTRA_TARGET_ELAPSED_MS = "extra_target_elapsed_ms"
        private const val ALARM_REQUEST_CODE = 7401
        private const val NOTIFICATION_ID = 7402
        private const val NOTIFICATION_CHANNEL_ID = "vidox_sleep_timer"
        const val EXPIRY_TOLERANCE_MS = 250L

        fun formatDurationLabel(durationMs: Long): String {
            val totalMinutes = ((durationMs.coerceAtLeast(0L) + 30_000L) / 60_000L)
            val h = totalMinutes / 60L
            val m = totalMinutes % 60L
            return when {
                h > 0L && m > 0L -> "${h}h ${m}m"
                h > 0L -> "${h}h"
                else -> "${m}m"
            }
        }
    }
}
