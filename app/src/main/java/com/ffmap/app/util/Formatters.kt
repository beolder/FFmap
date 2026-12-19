package com.ffmap.app.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

object Formatters {
    private val clockFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

    fun durationShort(seconds: Int): String {
        val minutes = ceil(seconds.coerceAtLeast(0) / 60.0).toInt()
        return when {
            minutes < 1 -> "1 分钟"
            minutes < 60 -> "$minutes 分钟"
            minutes % 60 == 0 -> "${minutes / 60} 小时"
            else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
        }
    }

    fun durationCompact(seconds: Int): String {
        val minutes = ceil(seconds.coerceAtLeast(0) / 60.0).toInt().coerceAtLeast(1)
        return when {
            minutes < 60 -> "${minutes}分"
            minutes % 60 == 0 -> "${minutes / 60}小时"
            else -> "${minutes / 60}时${minutes % 60}分"
        }
    }

    fun distance(meters: Double): String {
        val value = meters.coerceAtLeast(0.0)
        return if (value < 1000.0) {
            "${(value / 10.0).roundToInt() * 10} 米"
        } else {
            String.format(Locale.CHINA, "%.1f 公里", value / 1000.0)
        }
    }

    fun distanceKm(meters: Double): String = String.format(Locale.CHINA, "%.1f", meters / 1000.0)

    fun kilometres(meters: Int): String = String.format(Locale.CHINA, "%.1fkm", meters / 1000.0)

    fun toll(yuan: Double): String = if (yuan % 1.0 == 0.0) {
        yuan.toInt().toString()
    } else {
        String.format(Locale.CHINA, "%.1f", yuan)
    }

    fun clock(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(clockFormatter)

    fun deltaMinutes(durationSec: Int, fastestSec: Int): String {
        val diff = durationSec - fastestSec
        if (diff <= 30) return "最快"
        val minutes = (diff / 60.0).roundToInt().coerceAtLeast(1)
        return "+$minutes 分钟"
    }

    fun stepDistance(meters: Int): String {
        if (meters <= 0) return ""
        return if (meters < 1000) "$meters 米" else String.format(Locale.CHINA, "%.1f 公里", meters / 1000.0)
    }
}
