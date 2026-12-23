package com.dmlabs.calcyou

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.flow.collectLatest

internal val LocalCalcReducedMotion = staticCompositionLocalOf { false }

/** Read Android's animation preference. Compose handles nonzero duration multipliers itself. */
@Composable
internal fun rememberSystemReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun read() = CalcMotionSpec.reduced(runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f))
    var reduced by remember(resolver) { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = read() }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer
            )
        }.isSuccess
        reduced = read()
        onDispose { if (registered) runCatching { resolver.unregisterContentObserver(observer) } }
    }
    return reduced
}

/**
 * Observe the actual press/release stream rather than a recomposed Boolean. A very short tap
 * gets a brief visible release bounce, but the calculator's own onClick is never queued here.
 * Motion is visual only; presses, cancellations and accessibility clicks use Compose's normal
 * fixed-size click target. No animation is running while the key is at rest.
 */
@Composable
internal fun rememberKeyPressure(source: MutableInteractionSource): Animatable<Float, AnimationVector1D> {
    val haptic = LocalHapticFeedback.current
    val reduced = LocalCalcReducedMotion.current
    val pressure = remember { Animatable(0f) }
    LaunchedEffect(source, reduced, haptic) {
        pressure.snapTo(0f)
        val active = mutableSetOf<PressInteraction.Press>()
        source.interactions.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> {
                    active.add(event)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (reduced) pressure.snapTo(1f)
                    else pressure.animateTo(1f, spring(
                        dampingRatio = CalcMotionSpec.PRESS_DAMPING,
                        stiffness = CalcMotionSpec.PRESS_STIFFNESS
                    ))
                }
                is PressInteraction.Release -> {
                    active.remove(event.press)
                    if (active.isEmpty()) {
                        if (reduced) pressure.snapTo(0f)
                        else {
                            // A down/up between display frames is still perceptible.
                            if (pressure.value < CalcMotionSpec.QUICK_TAP_FLOOR)
                                pressure.snapTo(CalcMotionSpec.QUICK_TAP_FLOOR)
                            pressure.animateTo(0f, spring(
                                dampingRatio = CalcMotionSpec.RELEASE_DAMPING,
                                stiffness = CalcMotionSpec.RELEASE_STIFFNESS
                            ))
                        }
                    }
                }
                is PressInteraction.Cancel -> {
                    active.remove(event.press)
                    if (active.isEmpty()) {
                        if (reduced) pressure.snapTo(0f)
                        else pressure.animateTo(0f, spring(
                            dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh
                        ))
                    }
                }
                else -> Unit
            }
        }
    }
    return pressure
}

/**
 * A one-shot cue for the already-updated value. No old/outgoing value stays mounted, so
 * rapid taps, TalkBack, and automated tests always see the real current value.
 */
@Composable
internal fun rememberValueCue(value: String, enabled: Boolean = true): State<Float> {
    val reduced = LocalCalcReducedMotion.current
    val last = remember { arrayOf(value) }
    val changed = last[0] != value
    val animation = remember(value, reduced, enabled) {
        Animatable(if (enabled && changed && !reduced) 0f else 1f)
    }
    SideEffect { last[0] = value }
    LaunchedEffect(animation) {
        if (animation.value < 1f) animation.animateTo(
            1f, spring(dampingRatio = .75f, stiffness = 550f)
        )
    }
    return animation.asState()
}
