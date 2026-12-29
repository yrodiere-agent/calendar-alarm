package io.github.yrodiere.eventalarm;

import android.content.*;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        SyncJob.enable(context);
    }
}
