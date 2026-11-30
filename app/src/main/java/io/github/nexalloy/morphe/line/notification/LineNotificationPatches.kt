package io.github.nexalloy.morphe.line.notification

import android.app.AndroidAppHelper
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import app.morphe.extension.shared.Logger
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.nexalloy.patch
import java.util.Locale

private const val MESSAGE_TAG = "NOTIFICATION_TAG_MESSAGE"
private const val CHAT_ID_EXTRA = "line.chat.id"
private const val SQUARE_EXTRA = "line.square.notification"

private fun isRegularLineMessage(tag: String?, notification: Notification): Boolean {
    val extras = notification.extras ?: return false
    val chatId = extras.getString(CHAT_ID_EXTRA)
    if (chatId.isNullOrEmpty() || extras.getBoolean(SQUARE_EXTRA, false)) return false
    val isSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
    return isSummary || MESSAGE_TAG == tag
}

private fun attachmentLabel(type: Int, attachmentType: Int, locale: Locale): String? {
    val lang = locale.language
    val country = locale.country
    val zhTw = lang == "zh" && (country == "TW" || country == "HK" || country == "MO")
    val zhCn = lang == "zh" && !zhTw
    val label = when (attachmentType) {
        1 -> if (zhTw) "[照片]" else if (zhCn) "[图片]" else "[Photo]"
        2 -> if (zhTw || zhCn) "[影片]" else "[Video]"
        3 -> if (zhTw) "[語音訊息]" else if (zhCn) "[语音消息]" else "[Voice message]"
        7 -> if (zhTw) "[貼圖]" else if (zhCn) "[贴图]" else "[Sticker]"
        14 -> if (zhTw || zhCn) "[檔案]" else "[File]"
        15 -> if (zhTw || zhCn) "[位置]" else "[Location]"
        13 -> if (zhTw) "[聯絡人]" else if (zhCn) "[联系人]" else "[Contact]"
        6 -> if (zhTw) "[通話]" else if (zhCn) "[通话]" else "[Call]"
        else -> null
    }
    if (label != null) return label
    return when (type) {
        27, 28, 38 -> if (zhTw) "[已收回訊息]" else if (zhCn) "[已撤回消息]" else "[Unsent message]"
        else -> null
    }
}

private data class RecentLineMsg(val sender: String, val text: String, val timestamp: Long)

private fun queryRecentMessages(context: Context, chatId: String, limit: Int = 8): List<RecentLineMsg> {
    val dbFile = context.getDatabasePath("naver_line")
    if (!dbFile.isFile) return emptyList()

    return runCatching {
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val locale = Locale.getDefault()
            val msgs = ArrayList<RecentLineMsg>()
            db.rawQuery(
                "SELECT from_mid, content, created_time, type, attachement_type FROM chat_history WHERE chat_id = ? ORDER BY created_time DESC LIMIT ?",
                arrayOf(chatId, limit.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val fromMid = cursor.getString(0) ?: ""
                    val rawContent = cursor.getString(1)
                    val time = cursor.getLong(2)
                    val type = cursor.getInt(3)
                    val attType = cursor.getInt(4)
                    val body = when {
                        !rawContent.isNullOrBlank() -> rawContent
                        else -> attachmentLabel(type, attType, locale) ?: ""
                    }
                    if (body.isBlank()) continue
                    val senderName = if (fromMid.isEmpty()) {
                        "LINE"
                    } else {
                        runCatching {
                            db.rawQuery(
                                "SELECT overridden_name, addressbook_name, name FROM contacts WHERE m_id = ? LIMIT 1",
                                arrayOf(fromMid)
                            ).use { c2 ->
                                if (c2.moveToFirst()) {
                                    c2.getString(0)?.takeIf { it.isNotBlank() }
                                        ?: c2.getString(1)?.takeIf { it.isNotBlank() }
                                        ?: c2.getString(2)?.takeIf { it.isNotBlank() }
                                        ?: "LINE"
                                } else "LINE"
                            }
                        }.getOrDefault("LINE")
                    }
                    msgs.add(RecentLineMsg(senderName, body, time))
                }
            }
            msgs.reversed()
        }
    }.getOrDefault(emptyList())
}

val HideLineNotificationSuggestedReplies = patch(
    name = "Hide LINE notification smart replies",
    description = "Hides Android system suggested replies on LINE notifications while keeping manual inline reply.",
    use = false
) {
    runCatching {
        val notifyMethod = NotificationManager::class.java.getDeclaredMethod(
            "notify",
            String::class.java,
            Int::class.javaPrimitiveType,
            Notification::class.java
        )
        XposedBridge.hookMethod(notifyMethod, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val tag = param.args.getOrNull(0) as? String
                val notification = param.args.getOrNull(2) as? Notification ?: return
                if (!isRegularLineMessage(tag, notification)) return
                val context = AndroidAppHelper.currentApplication() ?: return
                val existing = notification.actions ?: return
                val keptActions = ArrayList<Notification.Action>(existing.size)
                var changed = false
                for (action in existing) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && action.isContextual) {
                        changed = true
                        continue
                    }
                    val rebuilt = Notification.Action.Builder(action)
                        .setAllowGeneratedReplies(false)
                        .build()
                    keptActions.add(rebuilt)
                    changed = true
                }
                if (changed) {
                    val builder = Notification.Builder.recoverBuilder(context, notification)
                    builder.setActions(*keptActions.toTypedArray())
                    param.args[2] = builder.build()
                    Logger.printDebug { "LINE NoReply: Stripped generated/contextual replies" }
                }
            }
        })
    }
}

val ExpandLineChatNotifications = patch(
    name = "Expand LINE chat notifications (MessagingStyle)",
    description = "Shows recent local unread messages and sender names inside LINE notifications via MessagingStyle.",
    use = false
) {
    runCatching {
        val notifyMethod = NotificationManager::class.java.getDeclaredMethod(
            "notify",
            String::class.java,
            Int::class.javaPrimitiveType,
            Notification::class.java
        )
        XposedBridge.hookMethod(notifyMethod, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val tag = param.args.getOrNull(0) as? String
                val notification = param.args.getOrNull(2) as? Notification ?: return
                if (tag != MESSAGE_TAG) return
                if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
                if (notification.visibility == Notification.VISIBILITY_SECRET) return
                val extras = notification.extras ?: return
                val chatId = extras.getString(CHAT_ID_EXTRA) ?: return
                if (chatId.isEmpty() || extras.getBoolean(SQUARE_EXTRA, false)) return

                val context = AndroidAppHelper.currentApplication() ?: return
                val messages = queryRecentMessages(context, chatId)
                if (messages.size <= 1) return

                val selfPerson = Person.Builder().setName("Me").build()
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                val style = Notification.MessagingStyle(selfPerson).apply {
                    if (!title.isNullOrBlank()) conversationTitle = title
                    isGroupConversation = title != null && messages.map { it.sender }.distinct().size > 1
                    for (m in messages) {
                        val sender = Person.Builder().setName(m.sender).build()
                        addMessage(m.text, m.timestamp, sender)
                    }
                }
                val builder = Notification.Builder.recoverBuilder(context, notification)
                builder.style = style
                param.args[2] = builder.build()
                Logger.printDebug { "LINE ExpandNotifications: Expanded ${messages.size} messages for $chatId" }
            }
        })
    }
}
