package com.clearpath.blocker.data

import com.clearpath.blocker.model.SiteRule

object CorePresets {
    const val INSTAGRAM = "instagram"
    const val FACEBOOK = "facebook"
    const val X = "x"

    /** Domain lists always come from here, so an app update can extend them. */
    val all: List<SiteRule> = listOf(
        SiteRule(
            INSTAGRAM, "Instagram",
            setOf("instagram.com", "instagr.am", "ig.me", "threads.net", "threads.com"), builtIn = true,
        ),
        SiteRule(
            FACEBOOK, "Facebook",
            setOf("facebook.com", "fb.com", "fb.me", "fb.watch", "messenger.com", "m.me"), builtIn = true,
        ),
        SiteRule(X, "X", setOf("x.com", "twitter.com"), builtIn = true),
    )
}
