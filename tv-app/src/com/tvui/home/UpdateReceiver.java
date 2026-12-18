package com.tvui.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Android's installer reports here: show its "Install?" screen, or remember why it failed. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(confirm);
            }
            Updater.mark(c, "", null);
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            Updater.mark(c, "", null);
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            Updater.mark(c, "", null); // "Cancel" on Android's screen: offer it again
        } else {
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Updater.mark(c, "failed", "The TV didn't install the update" + (msg == null ? "" : ": " + msg));
        }
    }
}
