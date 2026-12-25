package com.clearpath.blocker.ui.theme

/**
 * Raw design values from docs/DESIGN_SYSTEM.md, as ARGB longs so that both Compose and the
 * plain-View overlays in the accessibility service read the same numbers.
 */
object DesignTokens {
    object Light {
        const val BG = 0xFFF5F6F3
        const val SURFACE = 0xFFFFFFFF
        const val SURFACE_HIGH = 0xFFE8EAE5
        const val TEXT = 0xFF161A18
        const val TEXT_SECONDARY = 0xFF57605B
        const val PRIMARY = 0xFF17211D
        const val PRIMARY_PRESSED = 0xFF2B3833
        const val ON_PRIMARY = 0xFFFFFFFF
        const val GATE = 0xFF1F5C41
        const val ON_GATE = 0xFFF5F6F3
        const val CONTROL = 0xFF737D77
        const val DIVIDER = 0xFFD5D9D2
        const val DESTRUCTIVE = 0xFFC62828
    }

    object Dark {
        const val BG = 0xFF121513
        const val SURFACE = 0xFF1A1E1C
        const val SURFACE_HIGH = 0xFF262B28
        const val TEXT = 0xFFF1F4F1
        const val TEXT_SECONDARY = 0xFFA0A9A3
        const val PRIMARY = 0xFFE4E9E5
        const val PRIMARY_PRESSED = 0xFFC9D1CB
        const val ON_PRIMARY = 0xFF17211D
        const val GATE = 0xFF7CC4A0
        const val ON_GATE = 0xFF121513
        const val CONTROL = 0xFF7D8781
        const val DIVIDER = 0xFF2C322F
        const val DESTRUCTIVE = 0xFFF2877C
    }

    /** Lock panel and block overlay. Deliberately identical in light and dark. */
    object Leaf {
        const val TOP = 0xFF1F5C41
        const val BOTTOM = 0xFF123A29
        const val RIGHT = 0xFF17492F
        const val DEEP = 0xFF0E2E20
        const val ON = 0xFFF1F4F1
        const val ON_PRESSED = 0xFFD8DED9
        const val INK_ON = 0xFF161A18
    }

    /** Site tiles: recognisable at a glance. White glyphs reach at least 3:1, letters 4.5:1. */
    object Site {
        const val INSTAGRAM = 0xFFC92C74
        const val FACEBOOK = 0xFF1877F2
        const val X_LIGHT = 0xFF0F1412
        const val X_DARK = 0xFFF1F4F1
        val CUSTOM = longArrayOf(0xFFB4512D, 0xFF6A4BB0, 0xFF0F766E, 0xFF8A5A00, 0xFF2F5DA8, 0xFFA23B4A)
    }

    const val SCRIM = 0x990A0E0C

    object Motion {
        const val PRESS_OUT = 100
        const val GATE = 200
        const val SHEET_IN = 300
        const val SHEET_OUT = 200
        const val OVERLAY_IN = 280L
        const val OVERLAY_OUT = 220L
        const val BANNER_IN = 200L
        const val BANNER_OUT = 150L
        const val HOLD_TO_LOCK = 800L

        val MOVE = floatArrayOf(0.22f, 0.25f, 0f, 1f)
        val ENTER = floatArrayOf(0.05f, 0.7f, 0.1f, 1f)
        val EXIT = floatArrayOf(0.3f, 0f, 0.8f, 0.15f)
    }

    /** tan 18 degrees: the meeting angle of a canal lock gate, used by every gate in the app. */
    const val MITRE = 0.3249f
}
