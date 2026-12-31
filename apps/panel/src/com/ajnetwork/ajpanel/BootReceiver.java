package com.ajnetwork.ajpanel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts AJ Panel after boot and after an update – nothing else. Commands over adb go to {@link CommandReceiver} (0.24.0). */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i == null ? null : i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) PanelService.start(c);
    }
}
