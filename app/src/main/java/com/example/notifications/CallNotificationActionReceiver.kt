package com.example.notifications

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.calls.WeAppCallManager
import com.example.data.UserPreferencesDataStore
import com.example.data.remote.ApiClient
import com.example.data.remote.CallRejectRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class CallNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_DECLINE_CALL) return

        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty().trim()
        val chatId = intent.getStringExtra(EXTRA_CALL_CHAT_ID).orEmpty().trim()
        val callerId = intent.getStringExtra(EXTRA_CALLER_ID).orEmpty().trim()
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE).orEmpty().ifBlank { "voice" }
        if (callId.isBlank()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.cancel(callId.hashCode())
        WeAppCallManager.stopIncomingAlerts()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = UserPreferencesDataStore(appContext)
                val prefs = store.prefsFlow.first()
                val token = prefs.authToken.trim()
                val refresh = prefs.refreshToken.trim()
                if (token.isNotEmpty() || refresh.isNotEmpty()) {
                    ApiClient.onTokensRotated = { newAccess, newRefresh ->
                        kotlinx.coroutines.runBlocking {
                            runCatching { store.updateTokens(newAccess, newRefresh) }
                        }
                    }
                    ApiClient.configure(prefs.apiBaseUrl, token, refresh)
                    runCatching {
                        ApiClient.service().rejectCallHttp(
                            CallRejectRequest(
                                callId = callId,
                                chatId = chatId,
                                callerId = callerId,
                                callType = callType,
                                reason = "rejected"
                            )
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_DECLINE_CALL = "com.shahid.weapp.ACTION_DECLINE_CALL"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_CALL_CHAT_ID = "extra_call_chat_id"
        const val EXTRA_CALL_TYPE = "extra_call_type"
        const val EXTRA_CALLER_ID = "extra_caller_id"
        const val EXTRA_CALLER_NAME = "extra_caller_name"
        const val EXTRA_CALLER_PHOTO = "extra_caller_photo"
        const val EXTRA_CALL_ACTION = "extra_call_action"
    }
}
