package com.tubify.lite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Carries the notification's previous / play-pause / next taps to the page. */
public class MediaActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        MediaNotif.Ctl c = MediaNotif.ctl;
        String a = intent == null ? null : intent.getAction();
        if (c == null || a == null) return;
        if (a.endsWith("TOGGLE")) {
            if (MediaNotif.playing) c.pause(); else c.play();
        } else if (a.endsWith("NEXT")) {
            c.next();
        } else if (a.endsWith("PREV")) {
            c.prev();
        }
    }
}
