package com.femi.uniqlo;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the screensaver as soon as the tablet finishes booting. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Intent s = new Intent(c, MainActivity.class);
        s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(s);
    }
}
