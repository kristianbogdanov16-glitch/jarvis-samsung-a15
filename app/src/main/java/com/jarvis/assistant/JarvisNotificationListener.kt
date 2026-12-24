package com.jarvis.assistant

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class JarvisNotificationListener : NotificationListenerService() {
    companion object {
        var latestCount: Int = 0
            private set
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        latestCount = activeNotifications?.size ?: 0
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        latestCount = activeNotifications?.size ?: 0
    }
}
