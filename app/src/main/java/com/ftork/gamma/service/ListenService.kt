package com.ftork.gamma.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.ftork.gamma.MainActivity

/**
 * 듣기 · 실시간 대화 중에 화면이 꺼지거나 다른 앱으로 가도 마이크가 끊기지 않게 하는 앞단 서비스.
 * 일은 하지 않고, "듣는 중" 알림을 띄우고 CPU 가 잠들지 않게만 해요. 듣기를 멈추면 같이 멈춰요.
 */
class ListenService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm?.createNotificationChannel(NotificationChannel(CHANNEL, "듣기 · 실시간 번역", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this))
            .setContentTitle("FTalk 번역 중")
            .setContentText("마이크로 듣고 바로 번역하고 있어요")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID, n)
        } catch (e: RuntimeException) {
            stopSelf(); return START_NOT_STICKY // 앱이 뒤에 있을 때 시작이 막힌 경우: 화면을 켠 채로는 그대로 들어요
        }
        if (lock == null) lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ftalk:listen").apply { acquire(3 * 60 * 60 * 1000L) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        lock?.takeIf { it.isHeld }?.release(); lock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "listen"
        private const val ID = 7
        fun start(c: Context) = runCatching {
            val i = Intent(c, ListenService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }
        fun stop(c: Context) = runCatching { c.stopService(Intent(c, ListenService::class.java)) }
    }
}
