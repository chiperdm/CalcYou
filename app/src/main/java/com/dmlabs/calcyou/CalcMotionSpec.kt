package com.dmlabs.calcyou

/** Pure geometry policy: spring overshoot is bounded, even after interrupted rapid presses. */
internal object CalcMotionSpec {
    const val PRESS_DAMPING = .86f
    const val PRESS_STIFFNESS = 1700f
    const val RELEASE_DAMPING = .58f
    const val RELEASE_STIFFNESS = 510f
    const val QUICK_TAP_FLOOR = .42f

    data class KeyPose(val scale: Float, val roundPercent: Int, val compactRadiusDp: Float, val tone: Float)

    fun reduced(animatorScale: Float) = !animatorScale.isFinite() || animatorScale <= 0f

    fun keyPose(raw: Float, compact: Boolean, reduced: Boolean = false): KeyPose {
        val safe = if (raw.isFinite()) raw else 0f
        val pressed = safe.coerceIn(0f, 1f)
        val spring = safe.coerceIn(-.24f, 1f)
        val amplitude = if (compact) .105f else .135f
        return KeyPose(
            scale = if (reduced) 1f else (1f - amplitude * spring).coerceIn(.865f, 1.031f),
            roundPercent = if (reduced) 50 else (50f - 25f * pressed + .5f).toInt(),
            compactRadiusDp = if (reduced) 16f else 16f - 8f * pressed,
            tone = .11f * pressed,
        )
    }
}
