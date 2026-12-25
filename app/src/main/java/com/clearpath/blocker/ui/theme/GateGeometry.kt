package com.clearpath.blocker.ui.theme

/**
 * Shoulder positions for the two leaves of a mitred gate in a box of [w] x [h].
 * Pure numbers, so Compose and plain Views draw exactly the same shape.
 */
class GateGeometry(w: Float, h: Float, gap: Float, keep: Float, closed: Float) {
    /** How far the left leaf's point (and the right leaf's notch) reaches past the shoulder. */
    val mitre: Float = h / 2f * DesignTokens.MITRE
    val left: Float
    val right: Float

    init {
        val shut = w / 2f - mitre / 2f
        val f = closed.coerceIn(0f, 1f)
        left = keep + (shut - gap / 2f - keep) * f
        val open = w - keep - mitre
        right = open + (shut + gap / 2f - open) * f
    }
}
