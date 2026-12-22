package com.unera.social.ui.components

import android.os.SystemClock
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * ScrollGestureGuard tracks live scrolling state of enclosing scrollable feeds/lists
 * (LazyColumn, LazyVerticalGrid, LazyRow, verticalScroll) so that:
 *
 * 1. Touching down during an active scroll/fling (to arrest momentum) is classified
 *    as scroll-arrest and NEVER fires an accidental click on release.
 * 2. Moving beyond Android's native ViewConfiguration.touchSlop immediately cancels
 *    any pending click, ripple, or long-press without interfering with native scrolling.
 * 3. Intentional taps when the feed is stationary fire immediately with zero lag.
 * 4. Nested scrollable guards (e.g. horizontal StoriesRow inside vertical Feed) combine
 *    cleanly so scrolling in either axis suppresses accidental clicks.
 */
@Stable
class ScrollGestureGuard(
    private val parent: ScrollGestureGuard? = null,
    private val isScrollInProgressProvider: () -> Boolean = { false }
) {
    @Volatile
    private var lastScrollEndUptimeMs: Long = 0L

    @Volatile
    private var wasScrollingPreviously: Boolean = false

    fun updateScrolling(isScrolling: Boolean) {
        if (wasScrollingPreviously && !isScrolling) {
            lastScrollEndUptimeMs = SystemClock.uptimeMillis()
        }
        wasScrollingPreviously = isScrolling
    }

    val isScrollingNow: Boolean
        get() = isScrollInProgressProvider() || (parent?.isScrollingNow == true)

    /**
     * Returns true if the enclosing list is actively scrolling right now OR just
     * finished decelerating within [graceWindowMs] (prevents stray lift clicks right
     * as a fling stops).
     */
    fun shouldSuppressTapOnDown(graceWindowMs: Long = 75L): Boolean {
        if (isScrollingNow) return true
        val elapsed = SystemClock.uptimeMillis() - lastScrollEndUptimeMs
        if (lastScrollEndUptimeMs > 0L && elapsed in 0L..graceWindowMs) return true
        return parent?.shouldSuppressTapOnDown(graceWindowMs) == true
    }
}

val LocalScrollGestureGuard = compositionLocalOf { ScrollGestureGuard() }

/**
 * Provides a live [ScrollGestureGuard] bound to any Compose [ScrollableState]
 * (LazyListState, LazyGridState, ScrollState, PagerState).
 */
@Composable
fun ProvideScrollGestureGuard(
    scrollableState: ScrollableState,
    content: @Composable () -> Unit
) {
    val parentGuard = LocalScrollGestureGuard.current
    val guard = remember(scrollableState, parentGuard) {
        ScrollGestureGuard(
            parent = parentGuard,
            isScrollInProgressProvider = { scrollableState.isScrollInProgress }
        )
    }

    val isScrolling = scrollableState.isScrollInProgress
    LaunchedEffect(isScrolling) {
        guard.updateScrolling(isScrolling)
    }

    CompositionLocalProvider(LocalScrollGestureGuard provides guard) {
        content()
    }
}

private fun Offset.isInside(size: IntSize, tolerancePx: Float): Boolean {
    return x >= -tolerancePx &&
        y >= -tolerancePx &&
        x <= size.width + tolerancePx &&
        y <= size.height + tolerancePx
}

/**
 * Scroll-safe click modifier using Android's native [ViewConfiguration.touchSlop]
 * and [LocalScrollGestureGuard].
 *
 * Guarantees:
 * - Never consumes DOWN or MOVE events so native LazyColumn / LazyGrid / LazyRow scrolling
 *   is 100% smooth and uninterrupted.
 * - Cancels immediately when finger movement exceeds native touchSlop, when scrolling starts,
 *   on multi-touch, on ACTION_CANCEL / interrupted gesture, or when exiting bounds.
 * - Arresting a fling by touching the screen never triggers a click.
 * - Intentional stationary taps fire immediately on release with full Material ripple and
 *   TalkBack accessibility semantics.
 */
fun Modifier.scrollSafeClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = Role.Button,
    showIndication: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit
): Modifier = composed {
    if (!enabled) return@composed this

    val guard = LocalScrollGestureGuard.current
    val currentOnClick by rememberUpdatedState(onClick)
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val indication: Indication? = if (showIndication) LocalIndication.current else null

    this
        .semantics(mergeDescendants = false) {
            if (role != null) this.role = role
            onClick(label = onClickLabel) {
                currentOnClick()
                true
            }
        }
        .then(
            if (indication != null) Modifier.indication(resolvedInteractionSource, indication)
            else Modifier
        )
        .pointerInput(guard, enabled) {
            val touchSlop = viewConfiguration.touchSlop
            val boundsTolerance = touchSlop * 0.5f

            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val downPosition = down.position
                    val pointerId = down.id

                    // If finger lands while feed is scrolling/flinging, treat as scroll-arrest only.
                    if (guard.shouldSuppressTapOnDown()) {
                        return@awaitEachGesture
                    }

                    var pressInteraction: PressInteraction.Press? = null
                    var cancelled = false

                    // Mirror Android ViewConfiguration tap timeout (~95ms) before showing pressed
                    // state inside scrollable feeds so quick scroll drags never flash stray ripples.
                    val pressVisualJob = launch {
                        delay(95L)
                        if (!cancelled && !guard.isScrollingNow) {
                            val press = PressInteraction.Press(downPosition)
                            pressInteraction = press
                            resolvedInteractionSource.tryEmit(press)
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)

                            // Multi-touch or OS cancellation immediately cancels pending tap
                            if (event.type == PointerEventType.Exit ||
                                event.changes.size > 1
                            ) {
                                cancelled = true
                                break
                            }

                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null) {
                                cancelled = true
                                break
                            }

                            // Parent scrollable claimed the gesture or feed began scrolling -> cancel click
                            if (change.isConsumed || guard.isScrollingNow) {
                                cancelled = true
                                break
                            }

                            val distance = (change.position - downPosition).getDistance()
                            if (distance > touchSlop || !change.position.isInside(size, boundsTolerance)) {
                                cancelled = true
                                break
                            }

                            if (change.changedToUpIgnoreConsumed()) {
                                // Only fire if release was NOT consumed by a parent scroll/gesture
                                // and movement remained strictly within touchSlop.
                                if (!change.isConsumed && !guard.isScrollingNow && !cancelled) {
                                    pressVisualJob.cancel()
                                    if (pressInteraction == null) {
                                        val quickPress = PressInteraction.Press(downPosition)
                                        resolvedInteractionSource.tryEmit(quickPress)
                                        resolvedInteractionSource.tryEmit(PressInteraction.Release(quickPress))
                                    } else {
                                        pressInteraction?.let {
                                            resolvedInteractionSource.tryEmit(PressInteraction.Release(it))
                                            pressInteraction = null
                                        }
                                    }
                                    change.consume()
                                    currentOnClick()
                                } else {
                                    cancelled = true
                                }
                                break
                            }
                        }
                    } finally {
                        pressVisualJob.cancel()
                        if (cancelled) {
                            pressInteraction?.let {
                                resolvedInteractionSource.tryEmit(PressInteraction.Cancel(it))
                                pressInteraction = null
                            }
                        }
                    }
                }
            }
        }
}

/**
 * Scroll-safe tap + optional long-press gesture modifier (used for SocialRichText,
 * Reaction buttons, ExpandablePostDescription, and video play controls).
 *
 * Uses Android's native [ViewConfiguration.touchSlop] and [ViewConfiguration.longPressTimeoutMillis]
 * plus [LocalScrollGestureGuard] so scrolling/flinging never triggers taps or long-presses,
 * while intentional taps and long-presses respond immediately.
 */
fun Modifier.scrollSafeTapGestures(
    vararg keys: Any?,
    enabled: Boolean = true,
    onTap: ((Offset) -> Unit)? = null,
    onLongPress: ((Offset) -> Unit)? = null
): Modifier = composed {
    if (!enabled || (onTap == null && onLongPress == null)) return@composed this

    val guard = LocalScrollGestureGuard.current
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)

    this.pointerInput(guard, enabled, *keys) {
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
        val boundsTolerance = touchSlop * 0.5f

        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                val downPosition = down.position
                val pointerId = down.id

                if (guard.shouldSuppressTapOnDown()) {
                    return@awaitEachGesture
                }

                var cancelled = false
                var longPressFired = false

                val longPressJob = if (currentOnLongPress != null) {
                    launch {
                        delay(longPressTimeoutMs)
                        if (!cancelled && !guard.isScrollingNow) {
                            longPressFired = true
                            currentOnLongPress?.invoke(downPosition)
                        }
                    }
                } else null

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)

                        if (event.type == PointerEventType.Exit || event.changes.size > 1) {
                            cancelled = true
                            break
                        }

                        val change = event.changes.firstOrNull { it.id == pointerId }
                        if (change == null) {
                            cancelled = true
                            break
                        }

                        if (change.isConsumed || guard.isScrollingNow) {
                            cancelled = true
                            break
                        }

                        val distance = (change.position - downPosition).getDistance()
                        if (distance > touchSlop || !change.position.isInside(size, boundsTolerance)) {
                            cancelled = true
                            break
                        }

                        if (change.changedToUpIgnoreConsumed()) {
                            longPressJob?.cancel()
                            if (!cancelled && !longPressFired && !change.isConsumed && !guard.isScrollingNow) {
                                currentOnTap?.let { tapHandler ->
                                    change.consume()
                                    tapHandler(change.position)
                                }
                            }
                            break
                        }
                    }
                } finally {
                    longPressJob?.cancel()
                }
            }
        }
    }
}
