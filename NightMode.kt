package com.unwind.launcher

import java.util.Calendar
import java.util.Locale

// Night mode: Home dims from Isyak entry until Subuh, using the same
// JAKIM WLY01 prayer times as the prayer card. The window for a date D
// is [Isyak on D, Subuh on D+1), so at any moment on date D it is night
// when the time is at or after today's Isyak, or before today's Subuh
// (the tail of last night). That needs only today's row, which keeps
// the after-midnight hours correct without loading yesterday's data.

/** How far each dim level pulls the picture down. Standard is the approved mockup level. */
class NightDim(
    val wallR: Float, // wallpaper channel scales; red pulled most, so the picture cools
    val wallG: Float,
    val wallB: Float,
    val glass: Float, // extra dark layer inside every glass surface
    val overlay: Float, // cool veil over Home content, kept light so the focused icon stays clear
    val text: Float, // white text alpha multiplier
    val dream: Float, // extra dim layer on the screensaver
)

fun NightLevel.dim(): NightDim = when (this) {
    NightLevel.Soft -> NightDim(0.74f, 0.78f, 0.84f, 0.18f, 0.04f, 0.90f, 0.22f)
    NightLevel.Standard -> NightDim(0.56f, 0.62f, 0.70f, 0.32f, 0.08f, 0.82f, 0.38f)
    NightLevel.Deep -> NightDim(0.40f, 0.46f, 0.55f, 0.48f, 0.14f, 0.74f, 0.55f)
}

private fun hhmm(now: Calendar): String =
    "%02d:%02d".format(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))

/** True inside the Isyak-to-Subuh window, false outside, null when prayer data is missing. */
fun isNightWindow(prayer: PrayerDay?, now: Calendar): Boolean? {
    val times = prayer?.times24 ?: return null
    if (times.size < 5) return null
    val t = hhmm(now)
    return t >= times[4] || t < times[0]
}

/**
 * Identifies one night by the date its Isyak fell on. After midnight,
 * before Subuh, the key is yesterday; during the day it is today, the
 * night that is coming. "Keep bright tonight" stores this key, so the
 * override covers exactly one night and then expires on its own.
 */
fun nightKey(prayer: PrayerDay?, now: Calendar): String {
    val cal = now.clone() as Calendar
    val times = prayer?.times24
    if (times != null && times.size >= 5 && hhmm(now) < times[0]) {
        cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    return "%04d-%02d-%02d".format(
        Locale.US,
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH),
    )
}

/** 1 when Home should be dimmed, 0 when it should be bright. */
fun nightTarget(settings: LauncherSettings, prayer: PrayerDay?, now: Calendar): Float {
    if (!settings.nightMode) return 0f
    if (isNightWindow(prayer, now) != true) return 0f
    if (settings.nightBrightKey == nightKey(prayer, now)) return 0f
    return 1f
}
