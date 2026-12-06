package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppEfficiencyState
import com.example.data.PushSyncBus
import com.example.data.UserPreferencesDataStore
import com.example.data.remote.ApiClient
import com.example.data.remote.RegisterPushTokenRequest
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WeAppFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val clean = token.trim()
        if (clean.isEmpty()) return
        serviceScope.launch {
            runCatching {
                UserPreferencesDataStore(applicationContext).setFcmToken(clean)
            }
            runCatching {
                ApiClient.service().registerPushToken(RegisterPushTokenRequest(clean))
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val type = message.data["type"].orEmpty().ifBlank { "sync" }
        PushSyncBus.emitPushEvent(type)

        val title = message.notification?.title ?: message.data["title"] ?: "WeApp"
        val body = message.notification?.body ?: message.data["body"] ?: return
        if (!AppEfficiencyState.isAppInForeground.value) {
            showPushNotification(applicationContext, title, body)
        }
    }

    companion object {
        private const val CHANNEL_ID = "weapp_push_channel"

        fun showPushNotification(context: Context, title: String, body: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "WeApp Activity",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                manager.createNotificationChannel(channel)
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        }
    }
}

object FcmTokenRegistrar {
    fun registerIfFirebaseAvailable(
        context: Context,
        prefsStore: UserPreferencesDataStore,
        scope: CoroutineScope
    ) {
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                val clean = token?.trim().orEmpty()
                if (clean.isNotEmpty()) {
                    scope.launch(Dispatchers.IO) {
                        runCatching { prefsStore.setFcmToken(clean) }
                        runCatching {
                            ApiClient.service().registerPushToken(RegisterPushTokenRequest(clean))
                        }
                    }
                }
            }
        }
    }
}
