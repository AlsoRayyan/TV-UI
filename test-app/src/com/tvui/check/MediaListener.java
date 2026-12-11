package com.tvui.check;

import android.service.notification.NotificationListenerService;

/**
 * Empty listener. Android only lets an app read other apps' media sessions
 * (title, artist, playing or paused) when the user has given it notification
 * access, and that access is granted to a listener service like this one.
 */
public class MediaListener extends NotificationListenerService {
}
