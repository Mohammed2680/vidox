package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Centralized coordinator that dismisses all transient UI overlays
 * (dialogs, bottom sheets, dropdown menus, popups, and sub-panels)
 * whenever the user navigates to a different destination.
 *
 * Background work such as music playback and active downloads is never stopped.
 */
class TransientUiController {
    private val _dismissSignal = MutableStateFlow(0)
    val dismissSignal: StateFlow<Int> = _dismissSignal.asStateFlow()

    private val _activeRoute = MutableStateFlow<String?>(null)
    val activeRoute: StateFlow<String?> = _activeRoute.asStateFlow()

    @Volatile
    private var preservedExtractionTargetRoute: String? = null

    /**
     * Records a route transition and notifies all subscribed transient UI hosts
     * to dismiss if the destination actually changed.
     *
     * Returns `true` when a real transition from a previous route to a different
     * new route occurred; `false` for initial attachment or identical route emissions.
     */
    fun onDestinationChanged(newRoute: String?): Boolean {
        if (newRoute.isNullOrBlank()) return false
        val previous = _activeRoute.value
        _activeRoute.value = newRoute
        if (previous == null || previous == newRoute) {
            return false
        }
        _dismissSignal.value += 1
        return true
    }

    /**
     * Explicitly triggers dismissal of all currently registered transient UI overlays
     * without changing the current route.
     */
    fun dismissAll() {
        _dismissSignal.value += 1
    }

    /**
     * Marks a newly initiated extraction popup as belonging to [targetRoute] so the
     * immediately following route transition to [targetRoute] does not close it.
     */
    fun preserveExtractionPopupForRoute(targetRoute: String) {
        preservedExtractionTargetRoute = targetRoute
    }

    /**
     * Consumes the preservation marker for [newRoute] during destination cleanup.
     */
    fun consumePreserveExtractionPopup(newRoute: String?): Boolean {
        val target = preservedExtractionTargetRoute ?: return false
        preservedExtractionTargetRoute = null
        return target == newRoute
    }
}

val LocalTransientUiController = staticCompositionLocalOf {
    TransientUiController()
}

@Composable
fun ProvideTransientUiController(
    controller: TransientUiController,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalTransientUiController provides controller) {
        content()
    }
}

/**
 * Automatically invokes [onDismiss] whenever the active navigation destination changes
 * (or [TransientUiController.dismissAll] is called), skipping initial composition.
 *
 * Uses a monotonically increasing token so animated outgoing destinations and
 * preserved screens clear stale transient overlays cleanly.
 */
@Composable
fun RegisterTransientDismissHandler(
    controller: TransientUiController = LocalTransientUiController.current,
    onDismiss: () -> Unit
) {
    val signal by controller.dismissSignal.collectAsStateWithLifecycle()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val lastHandledSignal = remember(controller) { mutableIntStateOf(signal) }

    if (signal != lastHandledSignal.intValue) {
        SideEffect {
            if (signal != lastHandledSignal.intValue) {
                lastHandledSignal.intValue = signal
                latestOnDismiss()
            }
        }
    }
}
