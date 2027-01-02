package io.github.mqmqgo.flymemod.privacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Disabled by default. No settings, component or AppOps changes at boot. */
public final class HostsBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        PendingResult pending = goAsync();
        ((PrivacyApp) context.getApplicationContext()).boot(pending::finish);
    }
}
