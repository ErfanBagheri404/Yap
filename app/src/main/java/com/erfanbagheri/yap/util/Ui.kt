package com.erfanbagheri.yap.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.text.format.DateFormat
import com.erfanbagheri.yap.R
import com.erfanbagheri.yap.data.ApiException
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

fun localizedContext(base: Context, tag: String): Context {
    val locale = Locale.forLanguageTag(tag)
    Locale.setDefault(locale)
    val config = Configuration(base.resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    return base.createConfigurationContext(config)
}

fun errorRes(e: Throwable): Int = when {
    e is ApiException && e.status == 401 -> R.string.error_credentials
    e is ApiException && e.status == 409 -> R.string.error_username_taken
    e is ApiException && e.status == 404 -> R.string.error_user_not_found
    e is IOException -> R.string.error_network
    else -> R.string.error_generic
}

fun formatTime(context: Context, ts: Long): String =
    DateFormat.getTimeFormat(context).format(Date(ts))

fun formatDate(context: Context, ts: Long): String =
    DateFormat.getDateFormat(context).format(Date(ts))

fun dayLabel(context: Context, ts: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (day) {
        today -> context.getString(R.string.today)
        today.minusDays(1) -> context.getString(R.string.yesterday)
        else -> formatDate(context, ts)
    }
}

fun sameDay(a: Long, b: Long): Boolean {
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochMilli(a).atZone(zone).toLocalDate() ==
        Instant.ofEpochMilli(b).atZone(zone).toLocalDate()
}

fun number(value: Int): String = NumberFormat.getIntegerInstance().format(value)

@Suppress("DEPRECATION")
fun currentLanguage(context: Context, fallback: String): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(android.app.LocaleManager::class.java)
            ?.applicationLocales?.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag() ?: "system"
    } else fallback

fun applySystemLocale(context: Context, tag: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val lm = context.getSystemService(android.app.LocaleManager::class.java) ?: return
        lm.applicationLocales =
            if (tag == "system") android.os.LocaleList.getEmptyLocaleList()
            else android.os.LocaleList.forLanguageTags(tag)
    }
}
