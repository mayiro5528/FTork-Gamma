package com.ftork.gamma.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Gemini 실시간 번역을 오늘 몇 초 썼는지 세고, 하루 한도(분)를 지켜요.
 * 실시간 번역은 쓴 시간만큼 요금이 나가서, 모르는 사이 많이 쓰지 않게 해요. 한도 0 = 없음.
 */
class UsageMeter(context: Context) {
    private val prefs = context.getSharedPreferences("ftalk_usage", Context.MODE_PRIVATE)

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    var limitMinutes: Int
        get() = prefs.getInt("limitMinutes", 0)
        set(v) { prefs.edit().putInt("limitMinutes", v.coerceIn(0, 24 * 60)).apply() }

    val secondsToday: Long get() = prefs.getLong("sec_" + today(), 0)

    fun add(seconds: Long) {
        if (seconds <= 0) return
        val k = "sec_" + today()
        prefs.edit().putLong(k, prefs.getLong(k, 0) + seconds).apply()
    }

    /** 지금 세션에서 [running]초를 더 썼을 때 한도를 넘는지 */
    fun over(running: Long = 0): Boolean = limitMinutes > 0 && secondsToday + running >= limitMinutes * 60L
}
