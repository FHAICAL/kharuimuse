package id.kharui.musemulti.data.ops

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import id.kharui.musemulti.MainActivity
import id.kharui.musemulti.R

object AppNotifications {
    private const val CHANNEL_VPN = "vpn_events"
    private const val CHANNEL_DOWNLOADS = "downloads"
    private const val CHANNEL_UPDATES = "updates"

    fun notifyVpn(context: Context, title: String, message: String) {
        notify(context, CHANNEL_VPN, "Status VPN", 2001, title, message, null, null)
    }

    fun notifyDownload(context: Context, fileName: String, uri: Uri?, mime: String?) {
        notify(
            context,
            CHANNEL_DOWNLOADS,
            "Unduhan",
            (3000 + (fileName.hashCode() and 0x3ff)),
            "Unduhan selesai",
            fileName,
            uri,
            mime,
        )
    }

    fun notifyUpdate(context: Context, message: String) {
        notify(context, CHANNEL_UPDATES, "Pembaruan", 2002, "Pembaruan KharuiMuse", message, null, null)
    }

    private fun notify(
        context: Context,
        channelId: String,
        channelName: String,
        id: Int,
        title: String,
        message: String,
        uri: Uri?,
        mime: String?,
    ) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_DEFAULT),
        )
        val intent = if (uri != null) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pending)
            .setColor(Color.rgb(29, 85, 184))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }
}
