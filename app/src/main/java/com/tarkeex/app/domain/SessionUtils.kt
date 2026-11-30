package com.tarkeex.app.domain

import java.util.concurrent.TimeUnit

const val MAX_SESSION_MILLIS = 7L * 24L * 60L * 60L * 1000L

fun formatRemaining(endTime: Long): String {
    val remaining = (endTime - System.currentTimeMillis()).coerceAtLeast(0L)
    val days = TimeUnit.MILLISECONDS.toDays(remaining)
    val hours = TimeUnit.MILLISECONDS.toHours(remaining) % 24
    val minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60
    val seconds = TimeUnit.MILLISECONDS.toSeconds(remaining) % 60
    return if (days > 0) "%d يوم %02d:%02d:%02d".format(days, hours, minutes, seconds)
    else "%02d:%02d:%02d".format(hours, minutes, seconds)
}
