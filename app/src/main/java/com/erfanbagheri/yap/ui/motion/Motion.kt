package com.erfanbagheri.yap.ui.motion

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView

/** Soft iOS-style spring used for almost every state change. */
val IosSpring = spring<Float>(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)

/** Snappier spring for press feedback. */
val IosPress = spring<Float>(dampingRatio = 0.82f, stiffness = 900f)

/** No overshoot, for things that must not wobble. */
val IosFlat = spring<Float>(dampingRatio = 1f, stiffness = 700f)

fun animationsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

@Composable
fun rememberHaptic(): (Int) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { feedback -> view.performHapticFeedback(feedback) }
    }
}

fun hapticTap(perform: (Int) -> Unit) = perform(HapticFeedbackConstants.VIRTUAL_KEY)
fun hapticConfirm(perform: (Int) -> Unit) = perform(HapticFeedbackConstants.CONFIRM)

/** Scales the element down while pressed, springs back on release. */
@Composable
fun Modifier.pressScale(source: InteractionSource, down: Float = 0.96f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val enabled = animationsEnabled()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) down else 1f,
        animationSpec = if (enabled) IosPress else snap(),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
