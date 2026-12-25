package com.clearpath.blocker.ui.format

import android.content.Context
import android.text.format.DateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Wording and number formats shared by the app and the block screen. */
object Phrases {
    fun ordinal(n: Int): String {
        val suffix = when {
            n % 100 in 11..13 -> "th"
            n % 10 == 1 -> "st"
            n % 10 == 2 -> "nd"
            n % 10 == 3 -> "rd"
            else -> "th"
        }
        return "$n$suffix"
    }

    fun nthToday(n: Int) = if (n <= 1) "First time today" else "${ordinal(n)} time today"

    fun tries(n: Int) = when (n) {
        0 -> "No tries today"
        1 -> "1 try today"
        else -> "$n tries today"
    }

    fun sites(n: Int) = if (n == 1) "1 site" else "$n sites"

    /** mm:ss under an hour, otherwise h:mm:ss. Rounds up, so it never shows 00:00 early. */
    fun countdown(millis: Long): String {
        val total = (millis.coerceAtLeast(0) + 999) / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%02d:%02d", m, s)
    }

    fun spokenDuration(millis: Long): String {
        val minutes = Duration.ofMillis(millis + 59_999).toMinutes()
        val h = minutes / 60
        val m = minutes % 60
        return listOfNotNull(
            h.takeIf { it > 0 }?.let { if (it == 1L) "1 hour" else "$it hours" },
            m.takeIf { it > 0 }?.let { if (it == 1L) "1 minute" else "$it minutes" },
        ).joinToString(" ").ifEmpty { "Less than a minute" }
    }

    /** Clock time [millis] from now, in the phone's 12 or 24 hour style: "15:42" or "tomorrow at 15:42". */
    fun clockIn(context: Context, millis: Long): String =
        clockAt(LocalDateTime.now().plus(millis, ChronoUnit.MILLIS), LocalDate.now(), DateFormat.is24HourFormat(context))

    /** "at 15:42", but "tomorrow at 15:42" stays as it is. */
    fun at(clock: String) = if (clock.startsWith("tomorrow")) clock else "at $clock"

    fun clockAt(time: LocalDateTime, today: LocalDate, is24Hour: Boolean): String {
        // Round to the nearest minute so the label does not flicker between two values.
        val rounded = time.plusSeconds(30).truncatedTo(ChronoUnit.MINUTES)
        val text = rounded.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", Locale.ENGLISH))
        return if (rounded.toLocalDate() == today) text else "tomorrow at $text"
    }
}
