package com.sara.assistant

import android.app.Notification
import android.app.RemoteInput
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class SaraNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile private var inst: SaraNotificationListener? = null

        /** Abhi ki WhatsApp/SMS notifications (sirf jab user ne poochha ho; kuch save nahi hota). */
        fun snapshot(): String {
            if (Privacy.locked()) return "Privacy Lock ON hai, notifications nahi padhungi."
            if (!Store.b("msgread", false)) return "Message Reading band hai (Settings > Phone & Messaging mein ON karo)."
            val l = inst ?: return "Notification access ON nahi hai"
            val list = try { l.activeNotifications } catch (e: Exception) { null } ?: return "notifications nahi mil sakin"
            val out = ArrayList<String>()
            for (sbn in list) {
                val pkg = sbn.packageName
                val ok = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b" || pkg.contains("messaging") || pkg.contains("mms") || pkg.contains("sms")
                if (!ok || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                val e = sbn.notification.extras
                val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                if (title.isNotBlank() && text.isNotBlank() && title != "WhatsApp" && !text.lowercase().contains("new messages")) out.add("$title: $text")
            }
            Privacy.log("notifications", "${out.size} padhin")
            return if (out.isEmpty()) "abhi koi message notification nahi hai" else out.joinToString("\n")
        }
    }

    override fun onCreate() { super.onCreate(); Store.init(this) }
    override fun onListenerConnected() { inst = this }
    override fun onListenerDisconnected() { if (inst === this) inst = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { handle(sbn) } catch (e: Throwable) { Brain.logd("listener error: ${e.message}") }
    }

    private fun handle(sbn: StatusBarNotification) {
        if (Privacy.locked()) return
        val pkg = sbn.packageName
        val isWa = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"
        val read = Store.b("msgread", false)
        val waMode = isWa && Store.s("waauto", "Off") != "Off"
        val helper = Store.b("wahelper", false)
        if (!waMode && !helper) return
        val allowed = isWa || pkg.contains("messaging") || pkg.contains("mms") || pkg.contains("sms")
        if (!allowed) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val e = sbn.notification.extras
        val sender = e.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val conversation = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sender.isBlank() || text.isBlank()) return
        if (isWa) {
            val low = text.lowercase()
            if (sender == "WhatsApp" || low.startsWith("checking for new") || low.contains("new messages") ||
                low.contains("missed voice call") || low.contains("missed video call") || low.startsWith("ongoing")) return
        }
        val group = e.getBoolean("android.isGroupConversation", false) ||
            (conversation.isNotBlank() && !conversation.equals(sender, true))
        val line = if (group) "[GROUP: ${conversation.ifBlank { sender }} | SENDER: $sender] $text" else "$sender: $text"
        if (waMode) {
            var act: Notification.Action? = null
            var ri: RemoteInput? = null
            val acts = sbn.notification.actions
            if (acts != null) for (a in acts) {
                val r = a.remoteInputs
                if (r != null && r.isNotEmpty()) { act = a; ri = r[0]; break }
            }
            WaAuto.onMessage(applicationContext, conversation.ifBlank { sender }, text, group, act, ri, sender)
        } else if (helper) {
            Brain.incoming(line)
        }
    }
}
