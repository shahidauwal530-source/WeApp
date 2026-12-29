package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.data.UserPreferencesDataStore
import com.example.data.remote.ApiClient
import com.example.data.remote.SendMessageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

class ChatNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val chatId = intent.getStringExtra(EXTRA_CHAT_ID)?.trim().orEmpty()
        if (chatId.isBlank()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_REPLY -> {
                        val replyText = RemoteInput.getResultsFromIntent(intent)
                            ?.getCharSequence(KEY_TEXT_REPLY)
                            ?.toString()
                            ?.trim()
                            .orEmpty()
                        if (replyText.isNotEmpty()) {
                            handleInlineReply(appContext, chatId, replyText)
                        }
                    }
                    ACTION_MARK_READ -> {
                        handleMarkAsRead(appContext, chatId)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleInlineReply(context: Context, chatId: String, replyText: String) {
        val prefs = UserPreferencesDataStore(context).prefsFlow.first()
        val token = prefs.authToken.trim()
        val refresh = prefs.refreshToken.trim()
        if (token.isEmpty() && refresh.isEmpty()) return

        val store = UserPreferencesDataStore(context)
        ApiClient.onTokensRotated = { newAccess, newRefresh ->
            kotlinx.coroutines.runBlocking {
                runCatching { store.updateTokens(newAccess, newRefresh) }
            }
        }
        ApiClient.configure(prefs.apiBaseUrl, token, refresh)
        val response = runCatching {
            ApiClient.service().sendChatMessage(
                chatId = chatId,
                body = SendMessageRequest(
                    text = replyText,
                    messageType = "text",
                    clientMessageId = UUID.randomUUID().toString()
                )
            )
        }.getOrNull()

        if (response != null && response.ok) {
            runCatching { ApiClient.service().markConversationRead(chatId) }
            WeAppFirebaseMessagingService.clearChatNotifications(context, chatId)
        } else {
            // Re-post the existing unread notification state so Android stops the inline reply spinner
            WeAppFirebaseMessagingService.refreshChatNotificationFromStore(context, chatId)
        }
    }

    private suspend fun handleMarkAsRead(context: Context, chatId: String) {
        val prefs = UserPreferencesDataStore(context).prefsFlow.first()
        val token = prefs.authToken.trim()
        val refresh = prefs.refreshToken.trim()
        if (token.isNotEmpty() || refresh.isNotEmpty()) {
            val store = UserPreferencesDataStore(context)
            ApiClient.onTokensRotated = { newAccess, newRefresh ->
                kotlinx.coroutines.runBlocking {
                    runCatching { store.updateTokens(newAccess, newRefresh) }
                }
            }
            ApiClient.configure(prefs.apiBaseUrl, token, refresh)
            runCatching { ApiClient.service().markConversationRead(chatId) }
        }
        WeAppFirebaseMessagingService.clearChatNotifications(context, chatId)
    }

    companion object {
        const val ACTION_REPLY = "com.shahid.weapp.ACTION_NOTIFICATION_REPLY"
        const val ACTION_MARK_READ = "com.shahid.weapp.ACTION_NOTIFICATION_MARK_READ"
        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val KEY_TEXT_REPLY = "key_text_reply"
    }
}
