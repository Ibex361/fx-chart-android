package io.github.ibex361.zigzag

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager

/** All notifications of the app: the ongoing engine notification and the price alerts. */
object Notif {
    const val ENGINE_CH = "engine"
    const val ALERT_CH = "fx-alerts" // same id the Termux version used

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ENGINE_CH, "Chart engine", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while live prices and alerts are running"
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(ALERT_CH, "Price alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Price and indicator alerts"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 200, 300)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
        })
    }

    private fun open(ctx: Context, cls: Class<*>, code: Int) = PendingIntent.getActivity(
        ctx, code, Intent(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun engine(ctx: Context, text: String): Notification {
        val stop = PendingIntent.getService(
            ctx, 3, Intent(ctx, EngineService::class.java).setAction(EngineService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(ctx, ENGINE_CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Zigzag")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open(ctx, MainActivity::class.java, 1))
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_stat), "Settings", open(ctx, SettingsActivity::class.java, 2)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_stat), "Stop", stop).build())
            .build()
    }

    fun alert(ctx: Context, id: Int, title: String, text: String) {
        val n = Notification.Builder(ctx, ALERT_CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open(ctx, MainActivity::class.java, 1))
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    /** Shown once when the engine keeps failing, so a restart loop never hides. */
    fun problem(ctx: Context, text: String) {
        val n = Notification.Builder(ctx, ENGINE_CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Zigzag engine stopped")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open(ctx, SettingsActivity::class.java, 2))
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(2, n)
    }

    /** Trial build past its date. Tapping opens the app, which shows the same message. */
    fun trialEnded(ctx: Context, text: String) {
        val n = Notification.Builder(ctx, ENGINE_CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Zigzag trial ended")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open(ctx, MainActivity::class.java, 1))
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(3, n)
    }
}
